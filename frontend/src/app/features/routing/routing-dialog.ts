import { LiveAnnouncer } from '@angular/cdk/a11y';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';
import { MatTooltipModule } from '@angular/material/tooltip';
import { TranslocoDirective, TranslocoService } from '@jsverse/transloco';
import {
  catchError,
  finalize,
  from,
  map,
  mergeMap,
  Observable,
  of,
  Subject,
  switchMap,
  toArray,
} from 'rxjs';
import { HttpErrorResponse } from '@angular/common/http';
import { LanguageService } from '../../core/i18n/language.service';
import { Icon } from '../../shared/icon';
import { LoadingOverlay } from '../../shared/loading-overlay';
import { RoutingApi } from './routing.api';
import {
  LocalizedName,
  localizedName,
  recordLabel,
  Resource,
  routingError,
  RoutingError,
  RoutingPage,
  RoutingRecord,
  Stop,
} from './routing.models';

export interface RoutingDialogData {
  mode: 'create' | 'edit' | 'delete';
  resource: Resource;
  id?: number;
  row?: RoutingRecord;
}

const namePattern = /^[^\s\p{Cc}](?:[^\p{Cc}]*[^\s\p{Cc}])?$/u;
const stopLimit = 100;
const lookupSize = 10;
const asName = (value: { en: string; de: string; ar: string }): LocalizedName => ({
  en: value.en,
  de: value.de || null,
  ar: value.ar || null,
});
const asFields = (name: LocalizedName) => ({ en: name.en, de: name.de ?? '', ar: name.ar ?? '' });

@Component({
  selector: 'app-routing-dialog',
  imports: [
    MatDialogModule,
    ReactiveFormsModule,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatSlideToggleModule,
    MatTooltipModule,
    TranslocoDirective,
    Icon,
    LoadingOverlay,
  ],
  templateUrl: './routing-dialog.html',
  styleUrl: './routing-dialog.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RoutingDialog {
  protected readonly data = inject<RoutingDialogData>(MAT_DIALOG_DATA);
  protected readonly ref = inject<MatDialogRef<RoutingDialog, boolean>>(MatDialogRef);
  protected readonly language = inject(LanguageService);
  private readonly api = inject(RoutingApi);
  private readonly fb = inject(FormBuilder).nonNullable;
  private readonly destroyRef = inject(DestroyRef);
  private readonly announcer = inject(LiveAnnouncer);
  private readonly translations = inject(TranslocoService);
  private readonly lookupRequests = new Subject<{ q: string; page: number }>();
  private readonly selectedNames = signal(new Map<number, Stop>());
  protected readonly isRoute = this.data.resource === 'routes';
  protected readonly groups = this.isRoute
    ? (['source', 'destination'] as const)
    : (['name'] as const);
  protected readonly languages = ['en', 'de', 'ar'] as const;
  protected readonly title = 'routing.' + this.data.resource + '.' + this.data.mode;
  protected readonly record = signal(this.data.row ?? null);
  protected readonly readError = signal<RoutingError | null>(null);
  protected readonly writeError = signal<RoutingError | null>(null);
  protected readonly reading = signal(false);
  protected readonly saving = signal(false);
  protected readonly busy = computed(() => this.reading() || this.saving());
  protected readonly reloadRequired = computed(() => {
    const code = this.writeError();
    return !!code && (code.endsWith('_VERSION_CONFLICT') || code.endsWith('_NOT_FOUND'));
  });
  protected readonly blocked = computed(
    () =>
      this.busy() ||
      !!this.readError() ||
      this.reloadRequired() ||
      ['UNAVAILABLE', 'ACCESS_DENIED', 'AUTHENTICATION_REQUIRED'].includes(this.writeError() ?? ''),
  );
  protected readonly order = signal<number[]>([]);
  protected readonly atLimit = computed(() => this.order().length >= stopLimit);
  protected readonly lookup = signal<RoutingPage<Stop> | null>(null);
  protected readonly lookingUp = signal(false);
  protected readonly lookupError = signal<RoutingError | null>(null);
  protected readonly lookupSearch = this.fb.control('', Validators.maxLength(100));
  protected readonly lookupQuery = signal({ q: '', page: 0 });
  protected readonly label = recordLabel;
  protected readonly form = this.fb.group({
    code: [
      '',
      this.isRoute ? [Validators.required, Validators.pattern(/^[A-Z0-9][A-Z0-9-]{0,31}$/)] : [],
    ],
    name: this.nameGroup(!this.isRoute),
    source: this.nameGroup(this.isRoute),
    destination: this.nameGroup(this.isRoute),
    active: [true],
  });

  constructor() {
    this.lookupRequests
      .pipe(
        switchMap(({ q, page }) => {
          this.lookingUp.set(true);
          this.lookupError.set(null);
          return this.api
            .list<Stop>('stops', {
              q,
              page,
              size: lookupSize,
              sort: 'name',
              direction: 'asc',
              active: 'all',
            })
            .pipe(
              map((result) => ({ result, error: null })),
              catchError((error: unknown) => of({ result: null, error: routingError(error) })),
            );
        }),
        takeUntilDestroyed(),
      )
      .subscribe(({ result, error }) => {
        this.lookup.set(result);
        this.lookupError.set(error);
        this.lookingUp.set(false);
      });
    if (this.data.mode === 'edit') this.reload();
    if (this.isRoute && this.data.mode !== 'delete') this.findStops(0);
  }

  private nameGroup(required: boolean) {
    const rules = [Validators.maxLength(512), Validators.pattern(namePattern)];
    return this.fb.group({
      en: ['', required ? [...rules, Validators.required] : rules],
      de: ['', rules],
      ar: ['', rules],
    });
  }

  protected fieldError(group: 'name' | 'source' | 'destination', lang: 'en' | 'de' | 'ar'): string {
    const errors = this.form.controls[group].controls[lang].errors;
    return errors?.['required'] ? 'required' : errors?.['maxlength'] ? 'tooLong' : 'format';
  }

  protected reload(): void {
    const id = this.record()?.id ?? this.data.id;
    if (id === undefined || this.busy()) return;
    this.reading.set(true);
    this.readError.set(null);
    this.writeError.set(null);
    this.api
      .get(this.data.resource, id)
      .pipe(
        switchMap((record) => {
          const ids = 'stopIds' in record && this.data.mode !== 'delete' ? record.stopIds : [];
          return from(ids).pipe(
            mergeMap(
              (id) =>
                this.api.getStop(id).pipe(
                  catchError((error: unknown) => {
                    if (error instanceof HttpErrorResponse && error.status === 404) return of(null);
                    throw error;
                  }),
                ),
              6,
            ),
            toArray(),
            map((stops) => ({ record, stops, ids })),
          );
        }),
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.reading.set(false)),
      )
      .subscribe({
        next: ({ record, stops, ids }) => {
          this.record.set(record);
          this.order.set(ids);
          this.selectedNames.set(new Map(stops.flatMap((stop) => (stop ? [[stop.id, stop]] : []))));
          if ('code' in record) {
            this.form.patchValue({
              code: record.code,
              source: asFields(record.source),
              destination: asFields(record.destination),
              active: record.active,
            });
          } else this.form.patchValue({ name: asFields(record.name), active: record.active });
          this.form.markAsUntouched();
        },
        error: (error: unknown) => this.readError.set(routingError(error)),
      });
  }

  protected searchStops(event: Event): void {
    event.preventDefault();
    this.lookupSearch.markAsTouched();
    if (this.lookupSearch.valid) this.findStops(0, this.lookupSearch.value.trim());
  }

  protected findStops(page: number, q = this.lookupQuery().q): void {
    this.lookupQuery.set({ q, page });
    this.lookupRequests.next({ q, page });
  }

  protected stopLabel(stop: Stop): string {
    return localizedName(stop.name, this.language.language());
  }
  protected orderedLabel(id: number): string {
    const stop = this.selectedNames().get(id);
    return stop
      ? this.stopLabel(stop)
      : this.translations.translate('routing.missingStop', { id: this.language.formatNumber(id) });
  }

  protected addStop(stop: Stop): void {
    if (this.atLimit() || this.order().includes(stop.id)) return;
    this.selectedNames.update((names) => new Map(names).set(stop.id, stop));
    this.order.update((ids) => [...ids, stop.id]);
    this.announce('addedStop', stop.id);
  }

  protected removeStop(id: number): void {
    this.announce('removedStop', id);
    this.order.update((ids) => ids.filter((entry) => entry !== id));
    this.selectedNames.update((names) => {
      const remaining = new Map(names);
      remaining.delete(id);
      return remaining;
    });
  }

  protected move(index: number, step: number): void {
    const target = index + step;
    const ids = [...this.order()];
    if (target < 0 || target >= ids.length) return;
    const id = ids[index];
    [ids[index], ids[target]] = [ids[target], id];
    this.order.set(ids);
    this.announce('movedStop', id, target + 1);
  }

  private announce(key: string, id: number, position = this.order().length): void {
    void this.announcer.announce(
      this.translations.translate('routing.' + key, {
        name: this.orderedLabel(id),
        position: this.language.formatNumber(position),
      }),
    );
  }

  protected submit(): void {
    if (this.blocked()) return;
    const record = this.record();
    if (this.data.mode !== 'create' && !record) return;
    if (this.data.mode !== 'delete') {
      this.form.markAllAsTouched();
      if (this.form.invalid) return;
    }
    const fields = this.form.getRawValue();
    const draft = this.isRoute
      ? {
          code: fields.code,
          source: asName(fields.source),
          destination: asName(fields.destination),
          active: fields.active,
          stopIds: this.order(),
        }
      : { name: asName(fields.name), active: fields.active };
    const request: Observable<unknown> =
      this.data.mode === 'delete' && record
        ? this.api.delete(this.data.resource, record)
        : this.api.save(this.data.resource, draft, record);
    this.writeError.set(null);
    this.saving.set(true);
    this.ref.disableClose = true;
    request
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => {
          this.saving.set(false);
          this.ref.disableClose = false;
        }),
      )
      .subscribe({
        next: () => this.ref.close(true),
        error: (error: unknown) => this.writeError.set(routingError(error)),
      });
  }
}
