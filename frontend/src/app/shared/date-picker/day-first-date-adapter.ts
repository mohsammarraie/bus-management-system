import { inject, Injectable } from '@angular/core';
import { MAT_NATIVE_DATE_FORMATS, NativeDateAdapter } from '@angular/material/core';
import { LanguageService } from '../../core/i18n/language.service';

const DAY_FIRST = {};

export const DAY_FIRST_DATE_FORMATS = {
  parse: { dateInput: DAY_FIRST },
  display: { ...MAT_NATIVE_DATE_FORMATS.display, dateInput: DAY_FIRST },
};

@Injectable()
export class DayFirstDateAdapter extends NativeDateAdapter {
  constructor() {
    super();
    this.setLocale(inject(LanguageService).locale());
  }

  override parse(value: unknown): Date | null {
    if (value === '') return null;
    const match = typeof value === 'string' && /^(\d{2})\.(\d{2})\.(\d{4})$/.exec(value);
    return match ? this.fromIsoDate(`${match[3]}-${match[2]}-${match[1]}`) : this.invalid();
  }

  fromIsoDate(value: string): Date {
    const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
    if (!match) return this.invalid();
    const [, year, month, day] = match;
    // Use local calendar fields for the picker. UTC conversion could shift the day.
    const date = new Date(2000, 0, 1);
    date.setFullYear(Number(year), Number(month) - 1, Number(day));
    return this.toIso8601(date) === value ? date : this.invalid();
  }

  override toIso8601(date: Date): string {
    return [
      String(this.getYear(date)).padStart(4, '0'),
      String(this.getMonth(date) + 1).padStart(2, '0'),
      String(this.getDate(date)).padStart(2, '0'),
    ].join('-');
  }

  override format(date: Date, displayFormat: object): string {
    if (displayFormat !== DAY_FIRST) return super.format(date, displayFormat);
    const [year, month, day] = this.toIso8601(date).split('-');
    return `${day}.${month}.${year}`;
  }
}
