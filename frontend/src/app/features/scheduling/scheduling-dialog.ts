import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  FormArray,
  FormBuilder,
  FormControl,
  FormGroup,
  ReactiveFormsModule,
  Validators,
} from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';
import { TranslocoDirective } from '@jsverse/transloco';
import { finalize, map, Observable, switchMap } from 'rxjs';
import { LanguageService } from '../../core/i18n/language.service';
import { LoadingOverlay } from '../../shared/loading-overlay';
import { localizedName } from '../routing/routing.models';
import { TripApi } from '../trips/trip.api';
import { RecordPicker } from './record-picker';
import { SchedulingApi } from './scheduling.api';
import {
  Choice,
  clockPattern,
  Resource,
  Schedule,
  ScheduledStop,
  schedulingError,
  SchedulingError,
  SchedulingRecord,
  serviceDateValid,
  SERVICE_ZONE,
  timesValid,
} from './scheduling.models';

export interface SchedulingDialogData {
  resource: Resource;
  mode: 'create' | 'edit' | 'delete' | 'driver';
  row?: SchedulingRecord;
}

type TimeForm = FormGroup<{
  stopId: FormControl<number>;
  time: FormControl<string>;
  dayOffset: FormControl<number>;
}>;

@Component({
  selector: 'app-scheduling-dialog',
  templateUrl: './scheduling-dialog.html',
  styleUrl: './scheduling-dialog.scss',
  imports: [
    ReactiveFormsModule,
    MatDialogModule,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    MatSlideToggleModule,
    RecordPicker,
    TranslocoDirective,
    LoadingOverlay,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SchedulingDialog {
  private readonly ref = inject<MatDialogRef<SchedulingDialog, boolean>>(MatDialogRef);
  private readonly api = inject(SchedulingApi);
  private readonly trips = inject(TripApi);
  private readonly destroyRef = inject(DestroyRef);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly data = inject<SchedulingDialogData>(MAT_DIALOG_DATA);
  protected readonly language = inject(LanguageService);
  protected readonly zone = SERVICE_ZONE;
  protected readonly scheduleMode = this.data.resource === 'schedules';
  protected readonly editing = this.data.mode === 'edit';
  protected readonly deleting = this.data.mode === 'delete';
  protected readonly assigningDriver = this.data.mode === 'driver';
  protected readonly title = this.assigningDriver
    ? 'trips.assignDriver'
    : 'scheduling.' + this.data.resource + '.' + this.data.mode;
  protected readonly record = signal(this.data.row ?? null);
  protected readonly route = signal<Choice | null>(null);
  protected readonly bus = signal<Choice | null>(null);
  protected readonly driver = signal<Choice | null>(null);
  protected readonly timetable = signal<Choice | null>(null);
  protected readonly schedule = signal<Schedule | null>(null);
  protected readonly stops = signal<ScheduledStop[]>([]);
  protected readonly busy = signal(false);
  protected readonly saving = signal(false);
  protected readonly loadError = signal<SchedulingError | null>(null);
  protected readonly error = signal<SchedulingError | null>(null);
  protected readonly inputError = signal<string | null>(null);
  protected readonly conflict = computed(
    () => this.error()?.endsWith('_VERSION_CONFLICT') ?? false,
  );
  protected readonly blocked = computed(
    () =>
      this.busy() ||
      !!this.loadError() ||
      (this.assigningDriver && (!this.record() || !!this.assignment()?.tripId)) ||
      this.conflict() ||
      [
        'UNAVAILABLE',
        'SCHEDULE_NOT_FOUND',
        'ASSIGNMENT_NOT_FOUND',
        'ASSIGNMENT_IN_USE',
        'AUTHENTICATION_REQUIRED',
        'ACCESS_DENIED',
      ].includes(this.error() ?? ''),
  );
  protected readonly name = localizedName;
  protected readonly timetableForm = this.fb.group({
    active: [true],
    stopTimes: new FormArray<TimeForm>([]),
  });
  protected readonly date = this.fb.control('', [
    Validators.required,
    (control) => (serviceDateValid(control.value) ? null : { invalidDate: true }),
  ]);

  constructor() {
    if (this.editing || this.assigningDriver) this.reload();
  }

  protected readonly assignment = computed(() => {
    const record = this.record();
    return record && 'registrationNumber' in record ? record : null;
  });

  protected reload(): void {
    const id = this.record()?.id;
    if (id === undefined || this.busy()) return;
    this.error.set(null);
    this.inputError.set(null);
    this.load(this.api.get(this.data.resource, id), (record) => {
      this.record.set(record);
      if (this.deleting) return;
      if (this.assigningDriver && 'registrationNumber' in record) {
        this.driver.set(
          record.driverId !== null
            ? { id: record.driverId, label: record.driverUsername ?? '' }
            : null,
        );
        return;
      }
      if ('stopTimes' in record) {
        this.route.set({ id: record.routeId, label: record.routeCode });
        this.timetableForm.controls.active.reset(record.active);
        this.setStops(record.stopTimes);
      } else {
        this.bus.set({ id: record.busId, label: record.registrationNumber });
        this.date.reset(record.serviceDate);
        this.selectTimetable({ id: record.scheduleId, label: record.routeCode });
      }
    });
  }

  protected selectRoute(choice: Choice): void {
    this.route.set(choice);
    this.error.set(null);
    this.inputError.set(null);
    const previous = this.timetableForm.controls.stopTimes.getRawValue();
    this.load(
      this.api
        .routeDetails(choice.id)
        .pipe(
          switchMap((route) => this.api.routeStops(route).pipe(map((stops) => ({ route, stops })))),
        ),
      ({ route, stops }) => {
        this.route.set({ id: route.id, label: route.code });
        if (!this.editing) this.timetableForm.controls.active.reset(route.active);
        const oldTimes = new Map(previous.map((stop) => [stop.stopId, stop]));
        this.setStops(
          stops.map((stop) => ({
            ...stop,
            time: oldTimes.get(stop.stopId)?.time ?? '',
            dayOffset: oldTimes.get(stop.stopId)?.dayOffset ?? 0,
          })),
        );
      },
    );
  }

  protected selectTimetable(choice: Choice): void {
    this.timetable.set(choice);
    this.schedule.set(null);
    this.error.set(null);
    this.inputError.set(null);
    this.load(this.api.get('schedules', choice.id), (record) => {
      if ('stopTimes' in record) this.schedule.set(record);
    });
  }

  protected retryLoad(): void {
    const route = this.route();
    const timetable = this.timetable();
    if (this.editing || this.deleting || this.assigningDriver) this.reload();
    else if (this.scheduleMode && route) this.selectRoute(route);
    else if (timetable) this.selectTimetable(timetable);
  }

  private setStops(stops: ScheduledStop[]): void {
    this.stops.set(stops);
    this.timetableForm.setControl(
      'stopTimes',
      new FormArray(
        stops.map((stop) =>
          this.fb.group({
            stopId: [stop.stopId],
            time: [stop.time, [Validators.required, Validators.pattern(clockPattern)]],
            dayOffset: [stop.dayOffset],
          }),
        ),
      ),
    );
  }

  private load<T>(request: Observable<T>, accept: (result: T) => void): void {
    this.busy.set(true);
    this.loadError.set(null);
    request.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (result) => {
        this.busy.set(false);
        accept(result);
      },
      error: (error: unknown) => {
        this.loadError.set(schedulingError(error));
        this.busy.set(false);
      },
    });
  }

  protected submit(): void {
    if (this.blocked()) return;
    this.inputError.set(null);
    const record = this.record();
    const assignment = this.assignment();
    if (this.assigningDriver && assignment) {
      this.write(this.trips.assignDriver(assignment, this.driver()?.id ?? null));
      return;
    }
    if (this.deleting && record) {
      this.write(this.api.delete(this.data.resource, record));
      return;
    }
    if (this.scheduleMode) {
      const route = this.route();
      const { active, stopTimes } = this.timetableForm.getRawValue();
      this.timetableForm.markAllAsTouched();
      if (!route || this.timetableForm.invalid || !timesValid(stopTimes)) {
        this.inputError.set(!route ? 'chooseRoute' : 'invalidTimes');
        return;
      }
      this.write(
        this.api.save(
          'schedules',
          { active, stopTimes, ...(record ? {} : { routeId: route.id }) },
          record,
        ),
      );
      return;
    }
    const schedule = this.schedule();
    const bus = this.bus();
    this.date.markAsTouched();
    if (!schedule || !schedule.active || !bus || this.date.invalid) {
      this.inputError.set(
        !schedule || !schedule.active ? 'chooseSchedule' : !bus ? 'chooseBus' : 'invalidDate',
      );
      return;
    }
    this.write(
      this.api.save(
        'schedule-assignments',
        {
          busId: bus.id,
          serviceDate: this.date.value,
          ...(record ? {} : { scheduleId: schedule.id }),
        },
        record,
      ),
    );
  }

  private write(request: Observable<unknown>): void {
    this.error.set(null);
    this.busy.set(true);
    this.saving.set(true);
    this.ref.disableClose = true;
    request
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => {
          this.busy.set(false);
          this.saving.set(false);
          this.ref.disableClose = false;
        }),
      )
      .subscribe({
        next: () => this.ref.close(true),
        error: (error: unknown) => this.error.set(schedulingError(error)),
      });
  }
}
