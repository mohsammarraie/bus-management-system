import { effect, inject, Injectable } from '@angular/core';
import { MatDatepickerIntl } from '@angular/material/datepicker';
import { TranslocoService } from '@jsverse/transloco';
import { LanguageService } from '../../core/i18n/language.service';

@Injectable()
export class LocalizedDatepicker extends MatDatepickerIntl {
  constructor() {
    super();
    const language = inject(LanguageService);
    const translations = inject(TranslocoService);

    effect(() => {
      language.language();
      const labels = translations.translateObject<Record<string, string>>('datePicker');
      this.calendarLabel = labels['calendar'];
      this.openCalendarLabel = labels['open'];
      this.closeCalendarLabel = labels['close'];
      this.prevMonthLabel = labels['previousMonth'];
      this.nextMonthLabel = labels['nextMonth'];
      this.prevYearLabel = labels['previousYear'];
      this.nextYearLabel = labels['nextYear'];
      this.prevMultiYearLabel = labels['previousYearRange'];
      this.nextMultiYearLabel = labels['nextYearRange'];
      this.switchToMonthViewLabel = labels['chooseDate'];
      this.switchToMultiYearViewLabel = labels['chooseMonthAndYear'];
      this.changes.next();
    });
  }
}
