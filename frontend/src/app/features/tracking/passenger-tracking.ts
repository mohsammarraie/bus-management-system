import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  Injector,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed, toObservable, toSignal } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { TranslocoDirective } from '@jsverse/transloco';
import {
  catchError,
  distinctUntilChanged,
  EMPTY,
  expand,
  map,
  of,
  startWith,
  Subject,
  switchMap,
  timer,
} from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { LanguageService } from '../../core/i18n/language.service';
import { LoadingOverlay } from '../../shared/loading-overlay';
import { localizedName } from '../routing/routing.models';
import { Page, SERVICE_ZONE } from '../scheduling/scheduling.models';
import { ActiveTrip, TrackingApi, trackingErrorCode, TripLocation } from './tracking.api';
import { TrackingBrowser } from './tracking-browser';
import { TrackingMap } from './tracking-map';
import { TRACKING_TRANSLATIONS } from './tracking-translations';

interface PollResult {
  location: TripLocation | null;
  failures: number;
  unavailable: boolean;
}
const POLL_INTERVAL = 5000;

@Component({
  selector: 'app-passenger-tracking',
  templateUrl: './passenger-tracking.html',
  styleUrl: './passenger-tracking.scss',
  imports: [LoadingOverlay, MatButtonModule, RouterLink, TrackingMap, TranslocoDirective],
  providers: [TRACKING_TRANSLATIONS],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PassengerTracking {
  private readonly route = inject(ActivatedRoute);
  private readonly api = inject(TrackingApi);
  private readonly auth = inject(AuthService);
  private readonly language = inject(LanguageService);
  private readonly injector = inject(Injector);
  private readonly mapHeading = viewChild<ElementRef<HTMLElement>>('mapHeading');
  private readonly listHeading = viewChild<ElementRef<HTMLElement>>('listHeading');
  private readonly reloadList = new Subject<void>();
  private readonly pollRetry = signal(0);
  protected readonly browser = inject(TrackingBrowser);
  protected readonly page = signal(0);
  protected readonly list = signal<Page<ActiveTrip> | null>(null);
  protected readonly loading = signal(true);
  protected readonly listFailed = signal(false);
  protected readonly selected = signal<number | null>(null);
  protected readonly location = signal<TripLocation | null>(null);
  protected readonly failed = signal(false);
  protected readonly unavailable = signal(false);
  private readonly now = toSignal(timer(0, 1000).pipe(map(() => Date.now())), {
    initialValue: Date.now(),
  });
  protected readonly selectedTrip = computed(() =>
    this.list()?.content.find(({ id }) => id === this.selected()),
  );
  protected readonly positionState = computed(() => {
    const location = this.location();
    if (
      location?.locationState === 'FRESH' &&
      location.position &&
      this.now() - Date.parse(location.position.capturedAt) >= 30000
    )
      return 'STALE';
    return location?.locationState ?? 'loading';
  });
  protected readonly stale = computed(
    () =>
      this.positionState() === 'STALE' ||
      this.failed() ||
      !this.browser.online() ||
      !this.browser.visible(),
  );
  private readonly polling = computed(() => ({
    id:
      this.auth.hasAnyRole('PASSENGER') &&
      !this.auth.loggingOut() &&
      this.browser.online() &&
      this.browser.visible()
        ? this.selected()
        : null,
    retry: this.pollRetry(),
  }));

  constructor() {
    this.route.queryParamMap
      .pipe(
        map((params) => {
          const page = params.get('page');
          const trip = params.get('trip');
          const id = trip && /^\d+$/.test(trip) ? Number(trip) : 0;
          return {
            page: page && /^\d{1,5}$/.test(page) ? Math.min(Number(page), 10000) : 0,
            id: id > 0 && Number.isSafeInteger(id) ? id : null,
          };
        }),
        takeUntilDestroyed(),
      )
      .subscribe(({ page, id }) => {
        this.page.set(page);
        if (this.selected() === id) return;
        const returningToList = id === null;
        this.location.set(null);
        this.failed.set(false);
        this.unavailable.set(false);
        this.selected.set(id);
        afterNextRender(
          () => {
            const heading = returningToList ? this.listHeading() : this.mapHeading();
            heading?.nativeElement.focus();
          },
          { injector: this.injector },
        );
      });

    toObservable(
      computed(() => (this.browser.online() && !this.auth.loggingOut() ? this.page() : null)),
    )
      .pipe(
        switchMap((page) =>
          page === null
            ? of(null)
            : this.reloadList.pipe(
                startWith(undefined),
                switchMap(() => {
                  this.loading.set(true);
                  this.listFailed.set(false);
                  return this.api.activeTrips(page).pipe(catchError(() => of(null)));
                }),
              ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe((list) => {
        if (list) this.list.set(list);
        this.listFailed.set(!list);
        this.loading.set(false);
      });

    toObservable(this.polling)
      .pipe(
        distinctUntilChanged((a, b) => a.id === b.id && a.retry === b.retry),
        switchMap(({ id }) =>
          id === null
            ? EMPTY
            : this.poll(id, 0).pipe(
                expand((result) => {
                  if (result.unavailable || result.location?.locationState === 'TRIP_ENDED')
                    return EMPTY;
                  const delay = POLL_INTERVAL * 2 ** Math.min(result.failures, 2);
                  return timer(delay).pipe(switchMap(() => this.poll(id, result.failures)));
                }),
              ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe((result) => {
        this.failed.set(result.failures > 0);
        this.unavailable.set(result.unavailable);
        if (result.location || result.unavailable) this.location.set(result.location);
        if (result.location?.locationState === 'TRIP_ENDED') this.refreshList();
      });
  }

  private poll(id: number, failures: number) {
    return this.api.latest(id).pipe(
      map((location): PollResult => ({ location, failures: 0, unavailable: false })),
      catchError((error: unknown) =>
        of({
          location: null,
          failures: failures + 1,
          unavailable: trackingErrorCode(error) === 'TRIP_NOT_FOUND',
        }),
      ),
    );
  }

  protected retry(): void {
    this.pollRetry.update((value) => value + 1);
  }

  protected refreshList(): void {
    this.reloadList.next();
  }

  protected destination(trip: ActiveTrip): string {
    return localizedName(trip.destination, this.language.language());
  }

  protected formatTime(value: string): string {
    return new Intl.DateTimeFormat(this.language.locale(), {
      dateStyle: 'medium',
      timeStyle: 'medium',
      timeZone: SERVICE_ZONE,
    }).format(new Date(value));
  }

  protected accuracy(value: number): string {
    return this.language.formatNumber(Math.round(value));
  }
}
