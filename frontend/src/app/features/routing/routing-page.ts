import { DOCUMENT } from '@angular/common';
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
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatMenuModule, MatMenuTrigger } from '@angular/material/menu';
import { MatPaginatorIntl, MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatSelectModule } from '@angular/material/select';
import { MatSnackBar } from '@angular/material/snack-bar';
import { MatSortModule, Sort } from '@angular/material/sort';
import { LiveAnnouncer } from '@angular/cdk/a11y';
import { MatTableModule } from '@angular/material/table';
import { MatTooltipModule } from '@angular/material/tooltip';
import { ActivatedRoute, Router } from '@angular/router';
import { TranslocoDirective, TranslocoService } from '@jsverse/transloco';
import { catchError, map, of, Subject, switchMap } from 'rxjs';
import { LAYOUT_QUERIES } from '../../core/layout/layout-queries';
import { LanguageService } from '../../core/i18n/language.service';
import { LocalizedPaginator, PAGINATOR_SIZE_LABEL } from '../../shared/localized-paginator';
import { Icon } from '../../shared/icon';
import { LoadingOverlay } from '../../shared/loading-overlay';
import { RoutingApi } from './routing.api';
import { RoutingDialog, RoutingDialogData } from './routing-dialog';
import {
  defaultSort,
  editIdFromParams,
  localizedName,
  queryFromParams,
  queryParams,
  recordLabel,
  Resource,
  routingError,
  RoutingError,
  RoutingQuery,
  RoutingRecord,
} from './routing.models';

@Component({
  selector: 'app-routing-page',
  imports: [
    ReactiveFormsModule,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatMenuModule,
    MatPaginatorModule,
    MatSelectModule,
    MatSortModule,
    MatTableModule,
    MatTooltipModule,
    TranslocoDirective,
    Icon,
    LoadingOverlay,
  ],
  providers: [
    { provide: MatPaginatorIntl, useClass: LocalizedPaginator },
    { provide: PAGINATOR_SIZE_LABEL, useValue: 'routing.itemsPerPage' },
  ],
  templateUrl: './routing-page.html',
  styleUrl: './routing-page.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RoutingPageComponent implements OnDestroy {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly api = inject(RoutingApi);
  private readonly document = inject(DOCUMENT);
  private readonly dialog = inject(MatDialog);
  private readonly snackBar = inject(MatSnackBar);
  private readonly translations = inject(TranslocoService);
  private readonly announcer = inject(LiveAnnouncer);
  private readonly destroyRef = inject(DestroyRef);
  private readonly requests = new Subject<RoutingQuery>();
  private readonly add = viewChild('add', { read: ElementRef<HTMLButtonElement> });
  private activeDialog?: MatDialogRef<RoutingDialog, boolean>;
  private toast?: ReturnType<MatSnackBar['open']>;
  private activeEdit: number | null = null;
  private desiredEdit: number | null = null;
  private opener?: Element | null;
  private menuOpener?: MatMenuTrigger;
  private closing = false;
  private destroyed = false;

  protected readonly resource = this.route.snapshot.data['resource'] as Resource;
  protected readonly primary = defaultSort(this.resource);
  protected readonly columns = [this.primary, 'active', 'actions'];
  protected readonly language = inject(LanguageService);
  protected readonly compact = toSignal(
    inject(BreakpointObserver)
      .observe(inject(LAYOUT_QUERIES).compact)
      .pipe(map((state) => state.matches)),
    { initialValue: false },
  );
  protected readonly query = signal(
    queryFromParams(this.route.snapshot.queryParamMap, this.resource),
  );
  protected readonly rows = signal<RoutingRecord[]>([]);
  protected readonly total = signal(0);
  protected readonly loading = signal(true);
  protected readonly error = signal<RoutingError | null>(null);
  protected readonly filters = inject(FormBuilder).nonNullable.group({
    q: ['', Validators.maxLength(100)],
    active: ['all' as RoutingQuery['active']],
  });
  protected readonly label = recordLabel;
  protected readonly localized = localizedName;

  constructor() {
    this.requests
      .pipe(
        switchMap((query) => {
          this.loading.set(true);
          this.error.set(null);
          return this.api.list(this.resource, query).pipe(
            map((page) => ({ page, error: null })),
            catchError((error: unknown) => of({ page: null, error: routingError(error) })),
          );
        }),
        takeUntilDestroyed(),
      )
      .subscribe(({ page, error }) => {
        if (page && this.query().page >= Math.max(1, page.totalPages)) {
          this.navigateQuery({ ...this.query(), page: Math.max(0, page.totalPages - 1) }, true);
          return;
        }
        this.rows.set(page?.content ?? []);
        this.total.set(page?.totalElements ?? 0);
        this.error.set(error);
        this.loading.set(false);
      });

    let previous: string | undefined;
    this.route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((params) => {
      const query = queryFromParams(params, this.resource);
      const key = JSON.stringify(query);
      if (key !== previous) {
        previous = key;
        this.query.set(query);
        this.filters.reset({ q: query.q, active: query.active });
        this.refresh();
      }
      this.desiredEdit = editIdFromParams(params);
      this.syncEdit();
    });
  }

  protected search(): void {
    this.filters.markAllAsTouched();
    if (this.filters.invalid) return;
    const values = this.filters.getRawValue();
    this.navigateQuery({ ...this.query(), ...values, q: values.q.trim(), page: 0 });
  }

  protected resetFilters(): void {
    this.filters.reset({ q: '', active: 'all' });
    this.search();
  }

  protected refresh(): void {
    this.requests.next(this.query());
  }

  protected sortChanged(sort: Sort): void {
    this.navigateQuery({
      ...this.query(),
      page: 0,
      sort: sort.active,
      direction: sort.direction || 'asc',
    });
    void this.announcer.announce(
      this.translations.translate('buses.sorted', {
        field: this.translations.translate(
          sort.active === 'active' ? 'buses.status' : 'routing.' + this.primary,
        ),
        direction: this.translations.translate('buses.' + (sort.direction || 'asc')),
      }),
    );
  }

  protected pageChanged(event: PageEvent): void {
    this.navigateQuery({ ...this.query(), page: event.pageIndex, size: event.pageSize });
  }

  private navigateQuery(query: RoutingQuery, replaceUrl = false): void {
    if (JSON.stringify(query) === JSON.stringify(this.query())) {
      this.filters.reset({ q: query.q, active: query.active });
      this.refresh();
      return;
    }
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: queryParams(query, this.resource),
      queryParamsHandling: 'merge',
      preserveFragment: true,
      replaceUrl,
    });
  }

  protected open(
    mode: RoutingDialogData['mode'],
    event: Event,
    row?: RoutingRecord,
    trigger?: MatMenuTrigger,
  ): void {
    if (this.activeDialog) return;
    const opener =
      event.currentTarget instanceof HTMLElement
        ? event.currentTarget
        : this.document.activeElement;
    this.menuOpener = trigger;
    trigger?.closeMenu();
    if (mode === 'edit' && row) {
      this.opener = opener;
      void this.navigateEdit(row.id);
    } else {
      this.showDialog({ mode, resource: this.resource, row }, opener);
    }
  }

  private navigateEdit(id: number | null) {
    return this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { edit: id },
      queryParamsHandling: 'merge',
      preserveFragment: true,
      replaceUrl: id === null,
    });
  }

  private syncEdit(): void {
    if (this.desiredEdit === this.activeEdit) return;
    if (this.activeDialog) {
      this.closing = true;
      this.activeDialog.close();
      return;
    }
    if (this.desiredEdit !== null) {
      this.activeEdit = this.desiredEdit;
      this.showDialog({ mode: 'edit', resource: this.resource, id: this.activeEdit }, this.opener);
      this.opener = undefined;
    }
  }

  private showDialog(data: RoutingDialogData, opener?: Element | null): void {
    this.toast?.dismiss();
    this.activeDialog = this.dialog.open<RoutingDialog, RoutingDialogData, boolean>(RoutingDialog, {
      data,
      width: '680px',
      maxWidth: 'calc(100vw - 24px)',
      maxHeight: '90dvh',
      ariaLabelledBy: 'routing-dialog-title',
      direction: this.language.direction(),
      autoFocus: data.mode === 'delete' ? '#routing-cancel' : 'first-heading',
      restoreFocus: false,
      closeOnNavigation: false,
    });
    this.activeDialog
      .afterClosed()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((saved) => {
        const edit = this.activeEdit;
        const closedByUrl = this.closing;
        const trigger = this.menuOpener;
        this.menuOpener = undefined;
        this.closing = false;
        this.activeDialog = undefined;
        this.activeEdit = null;
        if (this.destroyed) return;
        if (saved) {
          this.refresh();
          this.toast = this.snackBar.open(
            this.translations.translate('routing.' + this.resource + '.saved.' + data.mode),
            undefined,
            { duration: 6000, politeness: 'polite', direction: this.language.direction() },
          );
        }
        if (!closedByUrl && edit !== null && this.desiredEdit === edit)
          void this.navigateEdit(null);
        if (!saved && trigger && this.compact()) trigger.focus('program', { preventScroll: true });
        else if (!saved && opener instanceof HTMLElement && opener.isConnected)
          opener.focus({ preventScroll: true });
        else this.add()?.nativeElement.focus({ preventScroll: true });
        if (closedByUrl) this.syncEdit();
      });
  }

  ngOnDestroy(): void {
    this.destroyed = true;
    this.toast?.dismiss();
    this.activeDialog?.close();
  }
}
