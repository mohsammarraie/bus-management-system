import { BreakpointObserver } from '@angular/cdk/layout';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  inject,
  OnDestroy,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatMenuModule, MatMenuTrigger } from '@angular/material/menu';
import { MatPaginatorIntl, MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatSnackBar } from '@angular/material/snack-bar';
import { MatTableModule } from '@angular/material/table';
import { MatTooltipModule } from '@angular/material/tooltip';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { TranslocoDirective, TranslocoService } from '@jsverse/transloco';
import { catchError, map, of, Subject, switchMap } from 'rxjs';
import { LanguageService } from '../../core/i18n/language.service';
import { LAYOUT_QUERIES } from '../../core/layout/layout-queries';
import { Icon } from '../../shared/icon';
import { LoadingOverlay } from '../../shared/loading-overlay';
import { LocalizedPaginator, PAGINATOR_SIZE_LABEL } from '../../shared/localized-paginator';
import { RecordPicker } from './record-picker';
import { SchedulingApi } from './scheduling.api';
import { SchedulingDialog, SchedulingDialogData } from './scheduling-dialog';
import {
  Assignment,
  Choice,
  ListQuery,
  readQuery,
  Resource,
  Schedule,
  schedulingError,
  SchedulingError,
  SchedulingRecord,
  serviceDateValid,
  SERVICE_ZONE,
} from './scheduling.models';

@Component({
  selector: 'app-scheduling-page',
  templateUrl: './scheduling-page.html',
  styleUrl: './scheduling-page.scss',
  imports: [
    ReactiveFormsModule,
    RouterLink,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatMenuModule,
    MatPaginatorModule,
    MatTableModule,
    MatTooltipModule,
    TranslocoDirective,
    Icon,
    LoadingOverlay,
    RecordPicker,
  ],
  providers: [
    { provide: MatPaginatorIntl, useClass: LocalizedPaginator },
    { provide: PAGINATOR_SIZE_LABEL, useValue: 'routing.itemsPerPage' },
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SchedulingPage implements OnDestroy {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly api = inject(SchedulingApi);
  private readonly dialogs = inject(MatDialog);
  private readonly snackBar = inject(MatSnackBar);
  private readonly destroyRef = inject(DestroyRef);
  private readonly translations = inject(TranslocoService);
  private readonly requests = new Subject<ListQuery>();
  private readonly labelRequests = new Subject<number | null>();
  private readonly add = viewChild('add', { read: ElementRef<HTMLButtonElement> });
  private dialog?: MatDialogRef<SchedulingDialog, boolean>;
  private toast?: ReturnType<MatSnackBar['open']>;
  protected readonly resource = this.route.snapshot.data['resource'] as Resource;
  protected readonly scheduleMode = this.resource === 'schedules';
  protected readonly title = this.scheduleMode ? 'nav.schedules' : 'nav.scheduleAssignments';
  protected readonly filter = this.scheduleMode ? 'routes' : 'buses';
  protected readonly filterParam = this.scheduleMode ? 'routeId' : 'busId';
  protected readonly columns = ['route', 'window', 'actions'];
  protected readonly query = signal(readQuery(this.route.snapshot.queryParamMap, this.resource));
  protected readonly rows = signal<SchedulingRecord[]>([]);
  protected readonly total = signal(0);
  protected readonly loading = signal(true);
  protected readonly error = signal<SchedulingError | null>(null);
  protected readonly invalidDate = signal(false);
  protected readonly filterChoice = signal<Choice | null>(null);
  protected readonly date = new FormControl('', { nonNullable: true });
  protected readonly language = inject(LanguageService);
  protected readonly serviceZone = SERVICE_ZONE;
  protected readonly compact = toSignal(
    inject(BreakpointObserver)
      .observe(inject(LAYOUT_QUERIES).compact)
      .pipe(map((state) => state.matches)),
    { initialValue: false },
  );

  constructor() {
    this.requests
      .pipe(
        switchMap((query) => {
          this.loading.set(true);
          this.error.set(null);
          return this.api.list(this.resource, query).pipe(
            map((page) => ({ page, error: null })),
            catchError((error: unknown) => of({ page: null, error: schedulingError(error) })),
          );
        }),
        takeUntilDestroyed(),
      )
      .subscribe(({ page, error }) => {
        const current = this.query();
        const last = Math.max(0, (page?.totalPages ?? 1) - 1);
        if (page && current.page > last) {
          this.navigate({ ...current, page: last }, true);
          return;
        }
        this.rows.set(page?.content ?? []);
        this.total.set(page?.totalElements ?? 0);
        this.error.set(error);
        this.loading.set(false);
      });

    this.labelRequests
      .pipe(
        switchMap((id) => {
          if (id === null || this.filterChoice()?.id === id) return of(this.filterChoice());
          return this.api.choice(this.filter, id).pipe(catchError(() => of(null)));
        }),
        takeUntilDestroyed(),
      )
      .subscribe((choice) => this.filterChoice.set(choice));

    let applied: string | undefined;
    let lastFilterId: number | null | undefined;
    this.route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((params) => {
      const query = readQuery(params, this.resource);
      const key = JSON.stringify(query);
      if (key === applied) return;
      applied = key;
      this.query.set(query);
      this.date.reset(query.serviceDate);
      this.invalidDate.set(false);
      if (query.filterId !== lastFilterId) {
        lastFilterId = query.filterId;
        if (query.filterId === null) this.filterChoice.set(null);
        this.labelRequests.next(query.filterId);
      }
      this.refresh();
    });
  }

  protected getSchedule(row: SchedulingRecord): Schedule | null {
    return 'stopTimes' in row ? row : null;
  }

  protected getAssignment(row: SchedulingRecord): Assignment | null {
    return 'registrationNumber' in row ? row : null;
  }

  protected formatDate(date: string): string {
    return new Intl.DateTimeFormat(this.language.locale(), {
      dateStyle: 'medium',
      timeZone: 'UTC',
    }).format(new Date(date + 'T00:00:00Z'));
  }

  protected formatInstant(instant: string, zone: string): string {
    return new Intl.DateTimeFormat(this.language.locale(), {
      dateStyle: 'medium',
      timeStyle: 'short',
      timeZone: zone,
    }).format(new Date(instant));
  }

  protected formatClock(time: string): string {
    return new Intl.DateTimeFormat(this.language.locale(), {
      hour: '2-digit',
      minute: '2-digit',
      timeZone: 'UTC',
    }).format(new Date('2000-01-01T' + time + ':00Z'));
  }

  protected label(row: SchedulingRecord): string {
    return `${row.routeCode} · #${this.language.formatNumber(row.id)}`;
  }

  protected choose(choice: Choice): void {
    this.labelRequests.next(null);
    this.filterChoice.set(choice);
  }

  protected apply(): void {
    const serviceDate = this.scheduleMode ? '' : this.date.value;
    if (serviceDate && !serviceDateValid(serviceDate)) {
      this.invalidDate.set(true);
      return;
    }
    this.invalidDate.set(false);
    this.navigate({
      ...this.query(),
      page: 0,
      filterId: this.filterChoice()?.id ?? null,
      serviceDate,
    });
  }

  protected reset(): void {
    this.labelRequests.next(null);
    this.filterChoice.set(null);
    this.date.reset('');
    this.apply();
  }

  protected refresh(): void {
    this.requests.next(this.query());
  }

  protected paginate(page: PageEvent): void {
    this.navigate({ ...this.query(), page: page.pageIndex, size: page.pageSize });
  }

  private navigate(query: ListQuery, replaceUrl = false): void {
    if (JSON.stringify(this.query()) === JSON.stringify(query)) {
      this.refresh();
      return;
    }
    void this.router.navigate([], {
      relativeTo: this.route,
      replaceUrl,
      queryParamsHandling: 'merge',
      preserveFragment: true,
      queryParams: {
        [this.filterParam]: query.filterId,
        serviceDate: query.serviceDate || null,
        page: query.page || null,
        size: query.size === 20 ? null : query.size,
      },
    });
  }

  protected open(
    mode: SchedulingDialogData['mode'],
    event: Event,
    row?: SchedulingRecord,
    menu?: MatMenuTrigger,
  ): void {
    if (this.dialog) return;
    const opener = event.currentTarget;
    menu?.closeMenu();
    this.toast?.dismiss();
    this.dialog = this.dialogs.open<SchedulingDialog, SchedulingDialogData, boolean>(
      SchedulingDialog,
      {
        data: { mode, row, resource: this.resource },
        width: '680px',
        maxWidth: 'calc(100vw - 24px)',
        maxHeight: '90dvh',
        ariaLabelledBy: 'scheduling-title',
        direction: this.language.direction(),
        restoreFocus: false,
        autoFocus: mode === 'delete' ? '#scheduling-cancel' : 'first-heading',
      },
    );
    this.dialog
      .afterClosed()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((saved) => {
        this.dialog = undefined;
        if (saved) {
          this.refresh();
          this.toast = this.snackBar.open(
            this.translations.translate(
              mode === 'driver'
                ? 'trips.driverSaved'
                : 'scheduling.' + this.resource + '.saved.' + mode,
            ),
            undefined,
            { duration: 6000, politeness: 'polite', direction: this.language.direction() },
          );
        }
        if (!saved && menu && this.compact()) menu.focus('program', { preventScroll: true });
        else if (!saved && opener instanceof HTMLElement && opener.isConnected)
          opener.focus({ preventScroll: true });
        else this.add()?.nativeElement.focus({ preventScroll: true });
      });
  }

  ngOnDestroy(): void {
    this.toast?.dismiss();
    this.dialog?.close();
  }
}
