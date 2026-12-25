import { effect, inject, Injectable, InjectionToken } from '@angular/core';
import { MatPaginatorIntl } from '@angular/material/paginator';
import { TranslocoService } from '@jsverse/transloco';
import { LanguageService } from '../core/i18n/language.service';

export const PAGINATOR_SIZE_LABEL = new InjectionToken<string>('Paginator size label', {
  factory: () => 'buses.paging.size',
});

@Injectable()
export class LocalizedPaginator extends MatPaginatorIntl {
  private readonly language = inject(LanguageService);
  private readonly translations = inject(TranslocoService);

  private readonly sizeLabel = inject(PAGINATOR_SIZE_LABEL);

  constructor() {
    super();
    effect(() => {
      this.language.language();
      this.itemsPerPageLabel = this.translations.translate(this.sizeLabel);
      this.nextPageLabel = this.translations.translate('buses.paging.next');
      this.previousPageLabel = this.translations.translate('buses.paging.previous');
      this.firstPageLabel = this.translations.translate('buses.paging.first');
      this.lastPageLabel = this.translations.translate('buses.paging.last');
      this.changes.next();
    });
  }

  override getRangeLabel = (page: number, size: number, total: number): string => {
    const start = total === 0 ? 0 : page * size + 1;
    return this.translations.translate('buses.paging.range', {
      start: this.language.formatNumber(start),
      end: this.language.formatNumber(Math.min((page + 1) * size, total)),
      total: this.language.formatNumber(total),
    });
  };
}
