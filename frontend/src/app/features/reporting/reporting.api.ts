import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { timeout } from 'rxjs';
import type { Page } from '../scheduling/scheduling.models';
import type { ReportQuery, TripReport } from './reporting.models';

@Injectable({ providedIn: 'root' })
export class ReportingApi {
  private readonly http = inject(HttpClient);

  list(query: ReportQuery) {
    let params = new HttpParams().set('page', query.page).set('size', query.size);
    for (const [key, value] of Object.entries(query)) {
      if (key !== 'page' && key !== 'size' && value !== null && value !== '') {
        params = params.set(key, value);
      }
    }
    return this.http
      .get<Page<TripReport>>('/api/v1/reports/trips', { params })
      .pipe(timeout(10000));
  }
}
