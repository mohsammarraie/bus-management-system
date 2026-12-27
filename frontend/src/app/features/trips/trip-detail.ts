import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  ElementRef,
  inject,
  Injector,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { TranslocoDirective } from '@jsverse/transloco';
import {
  catchError,
  distinctUntilChanged,
  finalize,
  map,
  of,
  startWith,
  Subject,
  switchMap,
  takeUntil,
  timer,
} from 'rxjs';
import { LanguageService } from '../../core/i18n/language.service';
import { LoadingOverlay } from '../../shared/loading-overlay';
import { localizedName } from '../routing/routing.models';
import { schedulingError, SchedulingError, SERVICE_ZONE } from '../scheduling/scheduling.models';
import { DriverLocation } from '../tracking/driver-location';
import { DriverSharing } from '../tracking/driver-sharing.service';
import { TripApi } from './trip.api';
import { DriverAssignment, Trip, TripAction, withinStartWindow } from './trip.models';

type Detail = { booking: DriverAssignment; trip: null } | { booking: null; trip: Trip };

@Component({
  selector: 'app-trip-detail',
  templateUrl: './trip-detail.html',
  styleUrl: './trip-detail.scss',
  imports: [DriverLocation, LoadingOverlay, MatButtonModule, RouterLink, TranslocoDirective],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TripDetail {
  private readonly route = inject(ActivatedRoute);
  private readonly api = inject(TripApi);
  private readonly sharing = inject(DriverSharing);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly requests = new Subject<void>();
  private readonly changes = new Subject<void>();
  private readonly titleElement = viewChild.required<ElementRef<HTMLElement>>('heading');
  private readonly confirmHeading = viewChild<ElementRef<HTMLElement>>('confirmHeading');
  private readonly bookingMode = this.route.snapshot.data['kind'] === 'booking';
  protected readonly title = this.bookingMode ? 'trips.booking' : 'trips.trip';
  protected readonly language = inject(LanguageService);
  protected readonly zone = SERVICE_ZONE;
  protected readonly stopName = localizedName;
  protected readonly detail = signal<Detail | null>(null);
  protected readonly loading = signal(true);
  protected readonly saving = signal(false);
  protected readonly loadFailure = signal<SchedulingError | null>(null);
  protected readonly writeFailure = signal<SchedulingError | null>(null);
  protected readonly pending = signal<Exclude<TripAction, 'start'> | null>(null);
  protected readonly saved = signal<TripAction | null>(null);
  private readonly now = toSignal(timer(0, 1000).pipe(map(() => Date.now())), {
    initialValue: Date.now(),
  });
  protected readonly canStart = computed(() => {
    const booking = this.detail()?.booking;
    return !!booking && !booking.assignment.tripId && withinStartWindow(booking, this.now());
  });

  constructor() {
    this.route.paramMap
      .pipe(
        map((params) => params.get('id')),
        distinctUntilChanged(),
        switchMap((value) => {
          this.changes.next();
          this.detail.set(null);
          this.saved.set(null);
          const id = Number(value);
          return this.requests.pipe(
            startWith(undefined),
            switchMap(() => {
              this.loading.set(true);
              this.pending.set(null);
              this.saved.set(null);
              this.writeFailure.set(null);
              this.loadFailure.set(null);
              if (!value || !/^\d+$/.test(value) || !Number.isSafeInteger(id) || id < 1) {
                return of({
                  detail: null,
                  error: this.bookingMode ? 'ASSIGNMENT_NOT_FOUND' : 'TRIP_NOT_FOUND',
                } as const);
              }
              const request = this.bookingMode
                ? this.api.assignment(id).pipe(map((booking): Detail => ({ booking, trip: null })))
                : this.api.trip(id).pipe(map((trip): Detail => ({ booking: null, trip })));
              return request.pipe(
                map((detail) => ({ detail, error: null })),
                catchError((error: unknown) => of({ detail: null, error: schedulingError(error) })),
              );
            }),
          );
        }),
        takeUntilDestroyed(),
      )
      .subscribe(({ detail, error }) => {
        if (detail?.trip && detail.trip.status !== 'IN_PROGRESS')
          this.sharing.tripEnded(detail.trip.id);
        this.detail.set(detail);
        this.loadFailure.set(error);
        this.loading.set(false);
      });
  }

  protected reload(): void {
    if (!this.loading() && !this.saving()) this.requests.next();
  }

  protected confirm(action: 'complete' | 'cancel'): void {
    this.pending.set(action);
    afterNextRender(() => this.confirmHeading()?.nativeElement.focus(), {
      injector: this.injector,
    });
  }

  protected keepTrip(): void {
    this.pending.set(null);
    this.titleElement().nativeElement.focus({ preventScroll: true });
  }

  protected transition(action: TripAction): void {
    if (this.loading() || this.saving() || this.writeFailure()) return;
    const state = this.detail();
    const trip = state?.trip;
    const id = action === 'start' ? state?.booking?.assignment.id : trip?.id;
    if (id === undefined) return;
    if (
      action === 'start'
        ? !this.canStart()
        : trip?.status !== 'IN_PROGRESS' || this.pending() !== action
    )
      return;
    this.saving.set(true);
    this.pending.set(null);
    this.saved.set(null);
    this.titleElement().nativeElement.focus({ preventScroll: true });
    this.api
      .transition(id, action)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        takeUntil(this.changes),
        finalize(() => this.saving.set(false)),
      )
      .subscribe({
        next: (trip) => {
          if (trip.status !== 'IN_PROGRESS') this.sharing.tripEnded(trip.id);
          if (state?.booking) {
            this.detail.set({
              booking: {
                ...state.booking,
                assignment: {
                  ...state.booking.assignment,
                  tripId: trip.id,
                  tripStatus: trip.status,
                },
              },
              trip: null,
            });
          } else {
            this.detail.set({ booking: null, trip });
          }
          this.saved.set(action);
        },
        error: (error: unknown) => this.writeFailure.set(schedulingError(error)),
      });
  }

  protected formatInstant(value: string): string {
    return new Intl.DateTimeFormat(this.language.locale(), {
      dateStyle: 'medium',
      timeStyle: 'short',
      timeZone: this.zone,
    }).format(new Date(value));
  }

  protected formatClock(value: string): string {
    return new Intl.DateTimeFormat(this.language.locale(), {
      timeStyle: 'short',
      timeZone: 'UTC',
    }).format(new Date('2000-01-01T' + value + ':00Z'));
  }
}
