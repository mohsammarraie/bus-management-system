import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatPaginatorIntl, MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { TranslocoDirective } from '@jsverse/transloco';
import {
  catchError,
  distinctUntilChanged,
  finalize,
  forkJoin,
  map,
  of,
  Subject,
  switchMap,
} from 'rxjs';
import { LanguageService } from '../../core/i18n/language.service';
import { LoadingOverlay } from '../../shared/loading-overlay';
import { LocalizedPaginator, PAGINATOR_SIZE_LABEL } from '../../shared/localized-paginator';
import {
  Assignment,
  ListQuery,
  Page,
  readQuery,
  SERVICE_ZONE,
  serviceDateValid,
} from '../scheduling/scheduling.models';
import { TripApi } from './trip.api';
import { Trip } from './trip.models';

@Component({
  selector: 'app-driver-page',
  templateUrl: './driver-page.html',
  styleUrl: './driver-page.scss',
  imports: [
    LoadingOverlay,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatPaginatorModule,
    ReactiveFormsModule,
    RouterLink,
    TranslocoDirective,
  ],
  providers: [
    { provide: MatPaginatorIntl, useClass: LocalizedPaginator },
    { provide: PAGINATOR_SIZE_LABEL, useValue: 'routing.itemsPerPage' },
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DriverPage {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly api = inject(TripApi);
  private readonly destroyRef = inject(DestroyRef);
  private readonly requests = new Subject<ListQuery>();
  protected readonly language = inject(LanguageService);
  protected readonly zone = SERVICE_ZONE;
  protected readonly query = signal(
    readQuery(this.route.snapshot.queryParamMap, 'schedule-assignments'),
  );
  protected readonly date = new FormControl(this.query().serviceDate, { nonNullable: true });
  protected readonly invalidDate = signal(false);
  protected readonly bookings = signal<Page<Assignment> | null>(null);
  protected readonly active = signal<Trip | null>(null);
  protected readonly loading = signal(true);
  protected readonly booksFailed = signal(false);
  protected readonly activeFailed = signal(false);
  protected readonly registering = signal(false);
  protected readonly registration = signal<'saved' | 'failed' | null>(null);

  constructor() {
    this.requests
      .pipe(
        switchMap(({ serviceDate, page, size }) => {
          this.loading.set(true);
          return forkJoin({
            bookings: this.api
              .assignments(serviceDate, page, size)
              .pipe(catchError(() => of(null))),
            active: this.api.activeTrips().pipe(catchError(() => of(null))),
          });
        }),
        takeUntilDestroyed(),
      )
      .subscribe(({ bookings, active }) => {
        this.bookings.set(bookings);
        this.active.set(active?.content[0] ?? null);
        this.booksFailed.set(bookings === null);
        this.activeFailed.set(active === null);
        this.loading.set(false);
        const { page, size, serviceDate } = this.query();
        const lastPage = Math.max(0, (bookings?.totalPages ?? 1) - 1);
        if (bookings && page > lastPage) this.navigate(lastPage, size, serviceDate, true);
      });

    this.route.queryParamMap
      .pipe(
        map((params) => readQuery(params, 'schedule-assignments')),
        distinctUntilChanged(
          (a, b) => a.page === b.page && a.size === b.size && a.serviceDate === b.serviceDate,
        ),
        takeUntilDestroyed(),
      )
      .subscribe((query) => {
        this.query.set(query);
        this.date.reset(query.serviceDate);
        this.invalidDate.set(false);
        this.refresh();
      });
  }

  protected refresh(): void {
    this.requests.next(this.query());
  }

  protected filter(serviceDate: string): void {
    if (serviceDate && !serviceDateValid(serviceDate)) {
      this.invalidDate.set(true);
      return;
    }
    this.invalidDate.set(false);
    this.date.reset(serviceDate);
    if (serviceDate === this.query().serviceDate && this.query().page === 0) this.refresh();
    else this.navigate(0, this.query().size, serviceDate);
  }

  protected paginate({ pageIndex, pageSize }: PageEvent): void {
    this.navigate(pageIndex, pageSize, this.query().serviceDate);
  }

  protected register(): void {
    if (this.registering()) return;
    this.registering.set(true);
    this.registration.set(null);
    this.api
      .register()
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.registering.set(false)),
      )
      .subscribe({
        next: () => {
          this.registration.set('saved');
          this.refresh();
        },
        error: () => this.registration.set('failed'),
      });
  }

  protected formatInstant(value: string): string {
    return new Intl.DateTimeFormat(this.language.locale(), {
      dateStyle: 'medium',
      timeStyle: 'short',
      timeZone: this.zone,
    }).format(new Date(value));
  }

  private navigate(page: number, size: number, serviceDate: string, replaceUrl = false): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      replaceUrl,
      queryParams: {
        page: page || null,
        size: size === 20 ? null : size,
        serviceDate: serviceDate || null,
      },
    });
  }
}
