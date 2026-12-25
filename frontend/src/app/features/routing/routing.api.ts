import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { timeout } from 'rxjs';
import {
  Resource,
  RouteDraft,
  RoutingPage,
  RoutingQuery,
  RoutingRecord,
  Stop,
  StopDraft,
  VersionedRecord,
} from './routing.models';

@Injectable({ providedIn: 'root' })
export class RoutingApi {
  private readonly http = inject(HttpClient);

  list<T extends RoutingRecord = RoutingRecord>(resource: Resource, query: RoutingQuery) {
    let params = new HttpParams()
      .set('page', query.page)
      .set('size', query.size)
      .set('sort', query.sort)
      .set('direction', query.direction);
    if (query.q) params = params.set('q', query.q);
    if (query.active !== 'all') params = params.set('active', query.active);
    return this.http.get<RoutingPage<T>>('/api/v1/' + resource, { params }).pipe(timeout(10000));
  }

  get(resource: Resource, id: number) {
    return this.http.get<RoutingRecord>(`/api/v1/${resource}/${id}`).pipe(timeout(10000));
  }

  getStop(id: number) {
    return this.http.get<Stop>(`/api/v1/stops/${id}`).pipe(timeout(10000));
  }

  save(resource: Resource, draft: StopDraft | RouteDraft, record: VersionedRecord | null) {
    const url = '/api/v1/' + resource;
    return (
      record
        ? this.http.put<RoutingRecord>(`${url}/${record.id}`, { ...draft, version: record.version })
        : this.http.post<RoutingRecord>(url, draft)
    ).pipe(timeout(10000));
  }

  delete(resource: Resource, record: VersionedRecord) {
    return this.http
      .delete<void>(`/api/v1/${resource}/${record.id}`, {
        params: { version: record.version },
      })
      .pipe(timeout(10000));
  }
}
