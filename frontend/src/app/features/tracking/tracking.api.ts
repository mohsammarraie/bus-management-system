import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { timeout } from 'rxjs';
import type { LocalizedName } from '../routing/routing.models';
import type { Page } from '../scheduling/scheduling.models';
import type { TripStatus } from '../trips/trip.models';

export interface LocationSample {
  latitude: number;
  longitude: number;
  accuracyMeters: number;
  capturedAt: string;
}

export interface Position extends LocationSample {
  receivedAt: string;
}

export interface ActiveTrip {
  id: number;
  routeCode: string;
  registrationNumber: string;
  destination: LocalizedName;
  plannedStart: string;
  plannedEnd: string;
  lastCapturedAt: string | null;
}

export interface TripLocation {
  tripId: number;
  tripStatus: TripStatus;
  locationState: 'AWAITING_POSITION' | 'FRESH' | 'STALE' | 'TRIP_ENDED';
  position: Position | null;
}

export function trackingErrorCode(error: unknown): string | undefined {
  return error instanceof HttpErrorResponse && typeof error.error?.code === 'string'
    ? error.error.code
    : undefined;
}

@Injectable({ providedIn: 'root' })
export class TrackingApi {
  private readonly http = inject(HttpClient);

  activeTrips(page: number) {
    return this.http
      .get<Page<ActiveTrip>>('/api/v1/passenger/trips', { params: { page, size: 20 } })
      .pipe(timeout(8000));
  }

  latest(id: number) {
    return this.http
      .get<TripLocation>(`/api/v1/passenger/trips/${id}/locations/latest`)
      .pipe(timeout(8000));
  }

  publish(id: number, sample: LocationSample) {
    return this.http
      .post<Position>(`/api/v1/driver/trips/${id}/locations`, sample)
      .pipe(timeout(8000));
  }
}
