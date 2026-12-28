import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  forwardRef,
  inject,
  input,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  ControlValueAccessor,
  FormControl,
  NG_VALIDATORS,
  NG_VALUE_ACCESSOR,
  ReactiveFormsModule,
  Validator,
} from '@angular/forms';
import { DateAdapter, MAT_DATE_FORMATS } from '@angular/material/core';
import { MatDatepickerIntl, MatDatepickerModule } from '@angular/material/datepicker';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { TranslocoPipe } from '@jsverse/transloco';
import { DayFirstDateAdapter, DAY_FIRST_DATE_FORMATS } from './day-first-date-adapter';
import { LocalizedDatepicker } from './localized-datepicker';

@Component({
  selector: 'app-service-date-picker',
  templateUrl: './service-date-picker.html',
  styleUrl: './service-date-picker.scss',
  imports: [
    MatDatepickerModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    TranslocoPipe,
  ],
  providers: [
    DayFirstDateAdapter,
    { provide: DateAdapter, useExisting: DayFirstDateAdapter },
    { provide: MAT_DATE_FORMATS, useValue: DAY_FIRST_DATE_FORMATS },
    { provide: MatDatepickerIntl, useClass: LocalizedDatepicker },
    { provide: NG_VALUE_ACCESSOR, useExisting: forwardRef(() => ServiceDatePicker), multi: true },
    { provide: NG_VALIDATORS, useExisting: forwardRef(() => ServiceDatePicker), multi: true },
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ServiceDatePicker implements ControlValueAccessor, Validator {
  private readonly adapter = inject(DayFirstDateAdapter);
  private readonly field = viewChild<ElementRef<HTMLInputElement>>('field');
  readonly label = input.required<string>();
  readonly describedBy = input('');
  readonly required = input(false);
  protected readonly date = new FormControl<Date | null>(null);
  protected readonly min = this.adapter.fromIsoDate('2000-01-01');
  protected readonly max = this.adapter.fromIsoDate('9999-12-31');
  private onChange?: (value: string) => void;
  private onValidatorChange?: () => void;
  protected onTouched?: () => void;

  constructor() {
    this.date.valueChanges.pipe(takeUntilDestroyed()).subscribe((date) => {
      this.onChange?.(date ? this.adapter.toIso8601(date) : '');
    });
    this.date.statusChanges.pipe(takeUntilDestroyed()).subscribe(() => this.onValidatorChange?.());
  }

  writeValue(value: string | null): void {
    this.date.reset(value ? this.adapter.fromIsoDate(value) : null, { emitEvent: false });
    // Material can retain rejected text when resetting a null calendar value to null.
    const element = this.field()?.nativeElement;
    if (!value && element) element.value = '';
  }

  registerOnChange(fn: (value: string) => void): void {
    this.onChange = fn;
  }

  registerOnTouched(fn: () => void): void {
    this.onTouched = fn;
  }

  registerOnValidatorChange(fn: () => void): void {
    this.onValidatorChange = fn;
  }

  setDisabledState(disabled: boolean): void {
    if (disabled) this.date.disable({ emitEvent: false });
    else this.date.enable({ emitEvent: false });
  }

  validate() {
    return this.date.errors ? { serviceDate: true } : null;
  }
}
