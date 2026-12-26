import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { timeout } from 'rxjs';
import type { Assignment, Page } from '../scheduling/scheduling.models';
import type { Driver, DriverAssignment, Trip, TripAction } from './trip.models';

const DRIVER = '/api/v1/driver';

@Injectable({ providedIn: 'root' })
export class TripApi {
  private readonly http = inject(HttpClient);

  drivers(page: number, size: number) {
    return this.http
      .get<Page<Driver>>('/api/v1/drivers', { params: { page, size } })
      .pipe(timeout(10000));
  }

  assignDriver(booking: Assignment, driverId: number | null) {
    return this.http
      .put<Assignment>(`/api/v1/schedule-assignments/${booking.id}/driver`, {
        driverId,
        version: booking.version,
      })
      .pipe(timeout(10000));
  }

  register() {
    return this.http.put<Driver>(`${DRIVER}/profile`, null).pipe(timeout(10000));
  }

  assignments(serviceDate: string, page: number, size: number) {
    let params = new HttpParams().set('page', page).set('size', size);
    if (serviceDate) params = params.set('serviceDate', serviceDate);
    return this.http
      .get<Page<Assignment>>(`${DRIVER}/assignments`, { params })
      .pipe(timeout(10000));
  }

  assignment(id: number) {
    return this.http.get<DriverAssignment>(`${DRIVER}/assignments/${id}`).pipe(timeout(10000));
  }

  activeTrips() {
    return this.http
      .get<Page<Trip>>(`${DRIVER}/trips`, { params: { status: 'IN_PROGRESS', size: 1 } })
      .pipe(timeout(10000));
  }

  trip(id: number) {
    return this.http.get<Trip>(`${DRIVER}/trips/${id}`).pipe(timeout(10000));
  }

  transition(id: number, action: TripAction) {
    const path = action === 'start' ? `assignments/${id}/trips` : `trips/${id}/${action}`;
    return this.http.post<Trip>(`${DRIVER}/${path}`, null).pipe(timeout(10000));
  }
}
