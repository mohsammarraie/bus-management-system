import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { map, mergeMap, from, toArray, timeout } from 'rxjs';
import { Bus, BusPage } from '../buses/buses.models';
import { RoutingApi } from '../routing/routing.api';
import { BusRoute } from '../routing/routing.models';
import { TripApi } from '../trips/trip.api';
import {
  Assignment,
  Choice,
  ListQuery,
  Page,
  PickerKind,
  Resource,
  Schedule,
  ScheduledStop,
  SchedulingRecord,
  StopTime,
} from './scheduling.models';

type ScheduleDraft = Pick<Schedule, 'active'> & { stopTimes: StopTime[]; routeId?: number };
type AssignmentDraft = Pick<Assignment, 'serviceDate' | 'busId'> & { scheduleId?: number };

@Injectable({ providedIn: 'root' })
export class SchedulingApi {
  private readonly http = inject(HttpClient);
  private readonly routing = inject(RoutingApi);
  private readonly trips = inject(TripApi);

  list<T extends SchedulingRecord = SchedulingRecord>(resource: Resource, query: ListQuery) {
    let params = new HttpParams().set('page', query.page).set('size', query.size);
    if (query.filterId)
      params = params.set(resource === 'schedules' ? 'routeId' : 'busId', query.filterId);
    if (resource === 'schedule-assignments' && query.serviceDate)
      params = params.set('serviceDate', query.serviceDate);
    return this.http.get<Page<T>>('/api/v1/' + resource, { params }).pipe(timeout(10000));
  }

  get(resource: Resource, id: number) {
    return this.http.get<SchedulingRecord>(`/api/v1/${resource}/${id}`).pipe(timeout(10000));
  }

  save(
    resource: Resource,
    draft: ScheduleDraft | AssignmentDraft,
    record: SchedulingRecord | null,
  ) {
    const url = '/api/v1/' + resource;
    return (
      record
        ? this.http.put<SchedulingRecord>(`${url}/${record.id}`, {
            ...draft,
            version: record.version,
          })
        : this.http.post<SchedulingRecord>(url, draft)
    ).pipe(timeout(10000));
  }

  delete(resource: Resource, record: SchedulingRecord) {
    return this.http
      .delete<void>(`/api/v1/${resource}/${record.id}`, {
        params: { version: record.version },
      })
      .pipe(timeout(10000));
  }

  choices(kind: PickerKind, page: number, q: string, activeOnly: boolean) {
    const size = 10;
    const active = activeOnly ? 'true' : 'all';
    if (kind === 'drivers')
      return this.trips.drivers(page, size).pipe(
        map((result) => ({
          ...result,
          content: result.content.map((driver) => ({ id: driver.id, label: driver.username })),
        })),
      );
    if (kind === 'routes')
      return this.routing
        .list<BusRoute>('routes', { page, size, sort: 'code', direction: 'asc', q, active })
        .pipe(
          map((result) => ({
            ...result,
            content: result.content.map((route) => ({ id: route.id, label: route.code })),
          })),
        );
    if (kind === 'buses') {
      let params = new HttpParams().set('page', page).set('size', size);
      if (q) params = params.set('q', q);
      if (activeOnly) params = params.set('active', 'true');
      return this.http.get<BusPage>('/api/v1/buses', { params }).pipe(
        timeout(10000),
        map((result) => ({
          ...result,
          content: result.content.map((bus) => ({ id: bus.id, label: bus.registrationNumber })),
        })),
      );
    }
    // The timetable API is paged and has no status filter. The editor checks eligibility on selection.
    return this.list<Schedule>('schedules', { page, size, filterId: null, serviceDate: '' }).pipe(
      map((result) => ({
        ...result,
        content: result.content.map((schedule) => ({
          id: schedule.id,
          label: scheduleLabel(schedule),
        })),
      })),
    );
  }

  choice(kind: Exclude<PickerKind, 'drivers'>, id: number) {
    if (kind === 'schedules')
      return this.http.get<Schedule>('/api/v1/schedules/' + id).pipe(
        timeout(10000),
        map((schedule) => ({ id, label: scheduleLabel(schedule) })),
      );
    if (kind === 'routes')
      return this.routing
        .get('routes', id)
        .pipe(map((record) => ({ id, label: (record as BusRoute).code })));
    return this.http.get<Bus>('/api/v1/buses/' + id).pipe(
      timeout(10000),
      map((bus) => ({ id, label: bus.registrationNumber })),
    );
  }

  routeDetails(id: number) {
    return this.routing.get('routes', id).pipe(map((record) => record as BusRoute));
  }

  routeStops(route: BusRoute) {
    return from(route.stopIds.map((id, position) => ({ id, position }))).pipe(
      mergeMap(
        ({ id, position }) => this.routing.getStop(id).pipe(map((stop) => ({ stop, position }))),
        6,
      ),
      toArray(),
      map((rows): ScheduledStop[] =>
        rows
          .sort((a, b) => a.position - b.position)
          .map(({ stop }) => ({
            stopId: stop.id,
            name: stop.name,
            time: '',
            dayOffset: 0,
          })),
      ),
    );
  }
}

function scheduleLabel(schedule: Schedule): Choice['label'] {
  return `${schedule.routeCode} · ${schedule.stopTimes[0]?.time ?? '—'} · #${schedule.id}`;
}
