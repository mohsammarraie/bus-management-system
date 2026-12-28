import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatPaginatorIntl, MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatSelectModule } from '@angular/material/select';
import { MatTableModule } from '@angular/material/table';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { provideTranslocoScope, TranslocoDirective } from '@jsverse/transloco';
import { catchError, distinctUntilChanged, map, of, startWith, Subject, switchMap } from 'rxjs';
import { LanguageService } from '../../core/i18n/language.service';
import { ServiceDatePicker } from '../../shared/date-picker/service-date-picker';
import { LoadingOverlay } from '../../shared/loading-overlay';
import { LocalizedPaginator, PAGINATOR_SIZE_LABEL } from '../../shared/localized-paginator';
import { RecordPicker } from '../scheduling/record-picker';
import { Choice, Page, SERVICE_ZONE } from '../scheduling/scheduling.models';
import { ReportingApi } from './reporting.api';
import {
  filterRecords,
  readReportQuery,
  reportStatuses,
  type RecordFilter,
  type ReportQuery,
  type TripReport,
} from './reporting.models';

const EMPTY_QUERY = readReportQuery(convertToParamMap({}));

@Component({
  selector: 'app-reporting-page',
  templateUrl: './reporting-page.html',
  styleUrl: './reporting-page.scss',
  imports: [
    LoadingOverlay,
    MatButtonModule,
    MatFormFieldModule,
    ServiceDatePicker,
    MatPaginatorModule,
    MatSelectModule,
    MatTableModule,
    ReactiveFormsModule,
    RecordPicker,
    TranslocoDirective,
  ],
  providers: [
    { provide: MatPaginatorIntl, useClass: LocalizedPaginator },
    { provide: PAGINATOR_SIZE_LABEL, useValue: 'routing.itemsPerPage' },
    provideTranslocoScope({
      scope: 'reporting',
      loader: {
        en: () => import('./messages/en.json').then((module) => module.default),
        de: () => import('./messages/de.json').then((module) => module.default),
        ar: () => import('./messages/ar.json').then((module) => module.default),
      },
    }),
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReportingPage {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly api = inject(ReportingApi);
  private readonly language = inject(LanguageService);
  private readonly requests = new Subject<void>();
  private readonly labels = new Map<RecordFilter, Map<number, string>>(
    filterRecords.map(({ param }) => [param, new Map()]),
  );
  protected readonly filters = filterRecords;
  protected readonly statuses = reportStatuses;
  protected readonly zone = SERVICE_ZONE;
  protected readonly columns = ['trip', 'times', 'outcome'];
  protected readonly query = signal(readReportQuery(this.route.snapshot.queryParamMap));
  protected readonly choices = signal<Partial<Record<RecordFilter, Choice>>>({});
  protected readonly result = signal<Page<TripReport> | null>(null);
  protected readonly loading = signal(true);
  protected readonly failed = signal(false);
  protected readonly rangeError = signal<string | null>(null);
  protected readonly dates = inject(FormBuilder).nonNullable.group({
    from: this.query().from,
    to: this.query().to,
    status: this.query().status,
  });
  private readonly dateFormat = computed(
    () =>
      new Intl.DateTimeFormat(this.language.locale(), {
        dateStyle: 'medium',
        timeZone: 'UTC',
      }),
  );
  private readonly instantFormat = computed(
    () =>
      new Intl.DateTimeFormat(this.language.locale(), {
        dateStyle: 'short',
        timeStyle: 'short',
        timeZone: SERVICE_ZONE,
      }),
  );

  constructor() {
    this.route.queryParamMap
      .pipe(
        map(readReportQuery),
        distinctUntilChanged((a, b) => JSON.stringify(a) === JSON.stringify(b)),
        switchMap((query) => {
          this.query.set(query);
          this.syncDraft(query);
          return this.requests.pipe(
            startWith(undefined),
            switchMap(() => {
              this.loading.set(true);
              this.failed.set(false);
              return this.api.list(query).pipe(catchError(() => of(null)));
            }),
          );
        }),
        takeUntilDestroyed(),
      )
      .subscribe((result) => {
        if (result && this.query().page > Math.max(0, result.totalPages - 1)) {
          this.navigate({ ...this.query(), page: Math.max(0, result.totalPages - 1) }, true);
          return;
        }
        this.result.set(result);
        if (result) this.rememberLabels(result.content);
        this.failed.set(result === null);
        this.loading.set(false);
      });
  }

  protected choose(key: RecordFilter, choice: Choice | null): void {
    if (choice) this.labels.get(key)?.set(choice.id, choice.label);
    this.choices.update((values) => ({ ...values, [key]: choice ?? undefined }));
  }

  protected apply(): void {
    const { from, to, status } = this.dates.getRawValue();
    const invalid = this.dates.controls.from.invalid || this.dates.controls.to.invalid;
    if (invalid || (from && to && from > to)) {
      this.rangeError.set(invalid ? 'scheduling.validation.invalidDate' : 'reporting.invalidRange');
      return;
    }
    this.rangeError.set(null);
    const choices = this.choices();
    this.navigate({
      ...this.query(),
      from,
      to,
      status,
      page: 0,
      routeId: choices.routeId?.id ?? null,
      busId: choices.busId?.id ?? null,
      driverId: choices.driverId?.id ?? null,
    });
  }

  protected reset(): void {
    const query = { ...EMPTY_QUERY, size: this.query().size };
    this.syncDraft(query);
    this.navigate(query);
  }

  protected refresh(): void {
    this.requests.next();
  }

  protected paginate({ pageIndex, pageSize }: PageEvent): void {
    this.navigate({ ...this.query(), page: pageIndex, size: pageSize });
  }

  protected formatDate(date: string): string {
    return this.dateFormat().format(new Date(date + 'T00:00:00Z'));
  }

  protected formatInstant(instant: string): string {
    return this.instantFormat().format(new Date(instant));
  }

  private navigate(query: ReportQuery, replaceUrl = false): void {
    if (JSON.stringify(this.query()) === JSON.stringify(query)) {
      this.refresh();
      return;
    }
    void this.router.navigate([], {
      relativeTo: this.route,
      replaceUrl,
      queryParams: {
        from: query.from || null,
        to: query.to || null,
        status: query.status || null,
        routeId: query.routeId,
        busId: query.busId,
        driverId: query.driverId,
        page: query.page || null,
        size: query.size === 20 ? null : query.size,
      },
    });
  }

  private syncDraft(query: ReportQuery): void {
    this.dates.reset({ from: query.from, to: query.to, status: query.status });
    this.rangeError.set(null);
    const choices: Partial<Record<RecordFilter, Choice>> = {};
    for (const { param } of filterRecords) {
      const id = query[param];
      if (id !== null) choices[param] = { id, label: this.labels.get(param)?.get(id) ?? `#${id}` };
    }
    this.choices.set(choices);
  }

  private rememberLabels(rows: TripReport[]): void {
    for (const row of rows) {
      this.labels.get('routeId')?.set(row.routeId, row.routeCode);
      this.labels.get('busId')?.set(row.busId, row.registrationNumber);
      this.labels.get('driverId')?.set(row.driverId, row.driverUsername);
    }
    this.choices.update((choices) => {
      const next = { ...choices };
      for (const { param } of filterRecords) {
        const choice = choices[param];
        if (!choice || choice.label !== `#${choice.id}`) continue;
        const label = this.labels.get(param)?.get(choice.id);
        if (label) next[param] = { ...choice, label };
      }
      return next;
    });
  }
}
