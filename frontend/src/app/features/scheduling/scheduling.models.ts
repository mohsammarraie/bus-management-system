import { HttpErrorResponse } from '@angular/common/http';
import { ParamMap } from '@angular/router';
import { LocalizedName } from '../routing/routing.models';
import type { TripStatus } from '../trips/trip.models';

export type Resource = 'schedules' | 'schedule-assignments';
export interface Page<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}
export interface StopTime {
  stopId: number;
  time: string;
  dayOffset: number;
}
export interface ScheduledStop extends StopTime {
  name: LocalizedName;
}
export interface Schedule {
  id: number;
  version: number;
  routeId: number;
  routeCode: string;
  active: boolean;
  timeZone: string;
  stopTimes: ScheduledStop[];
}
export interface Assignment {
  id: number;
  version: number;
  scheduleId: number;
  routeId: number;
  routeCode: string;
  busId: number;
  registrationNumber: string;
  serviceDate: string;
  startsAt: string;
  endsAt: string;
  timeZone: string;
  driverId: number | null;
  driverUsername: string | null;
  tripId: number | null;
  tripStatus: TripStatus | null;
}
export type SchedulingRecord = Schedule | Assignment;
export interface ListQuery {
  page: number;
  size: number;
  filterId: number | null;
  serviceDate: string;
}
export interface Choice {
  id: number;
  label: string;
}
export type PickerKind = 'routes' | 'buses' | 'schedules' | 'drivers';
export const SERVICE_ZONE = 'Europe/Berlin';
export const clockPattern = /^(?:[01][0-9]|2[0-3]):[0-5][0-9]$/;

export function serviceDateValid(value: string): boolean {
  if (!/^[2-9][0-9]{3}-[0-9]{2}-[0-9]{2}$/.test(value)) return false;
  const parsed = new Date(value + 'T00:00:00Z');
  return Number.isFinite(parsed.valueOf()) && parsed.toISOString().slice(0, 10) === value;
}

function readInt(value: string | null, min: number, max: number): number | null {
  if (value === null || !/^\d+$/.test(value)) return null;
  const number = Number(value);
  return Number.isSafeInteger(number) && number >= min && number <= max ? number : null;
}

export function readQuery(params: ParamMap, resource: Resource): ListQuery {
  const single = (key: string) => (params.getAll(key).length === 1 ? params.get(key) : null);
  const date = single('serviceDate') ?? '';
  return {
    page: readInt(single('page'), 0, 10000) ?? 0,
    size: readInt(single('size'), 1, 100) ?? 20,
    filterId: readInt(
      single(resource === 'schedules' ? 'routeId' : 'busId'),
      1,
      Number.MAX_SAFE_INTEGER,
    ),
    serviceDate: resource === 'schedule-assignments' && serviceDateValid(date) ? date : '',
  };
}

const errors = [
  'INVALID_REQUEST',
  'VALIDATION_FAILED',
  'AUTHENTICATION_REQUIRED',
  'ACCESS_DENIED',
  'SCHEDULE_STOPS_INVALID',
  'SCHEDULE_TIMES_INVALID',
  'SERVICE_DATE_INVALID',
  'SCHEDULE_NOT_FOUND',
  'ASSIGNMENT_NOT_FOUND',
  'ROUTE_NOT_FOUND',
  'BUS_NOT_FOUND',
  'SCHEDULE_VERSION_CONFLICT',
  'ASSIGNMENT_VERSION_CONFLICT',
  'SCHEDULE_IN_USE',
  'SCHEDULE_DATE_CONFLICT',
  'BUS_ASSIGNMENT_CONFLICT',
  'SCHEDULE_INACTIVE',
  'ROUTE_INACTIVE',
  'BUS_INACTIVE',
  'DRIVER_NOT_FOUND',
  'ASSIGNMENT_IN_USE',
  'TRIP_NOT_FOUND',
  'TRIP_OUTSIDE_START_WINDOW',
  'ACTIVE_TRIP_CONFLICT',
  'TRIP_STATE_CONFLICT',
] as const;
export type SchedulingError = (typeof errors)[number] | 'UNAVAILABLE';
export function schedulingError(error: unknown): SchedulingError {
  const code: unknown = error instanceof HttpErrorResponse ? error.error?.code : undefined;
  return errors.find((name) => name === code) ?? 'UNAVAILABLE';
}

export function timesValid(stops: StopTime[]): boolean {
  if (
    stops.length < 2 ||
    stops[0].dayOffset !== 0 ||
    stops.some((stop) => !clockPattern.test(stop.time) || ![0, 1].includes(stop.dayOffset))
  )
    return false;
  const minutes = stops.map(
    ({ time, dayOffset }) =>
      dayOffset * 1440 + Number(time.slice(0, 2)) * 60 + Number(time.slice(3)),
  );
  return (
    minutes.every((minute, index) => index === 0 || minute > minutes[index - 1]) &&
    minutes[minutes.length - 1] - minutes[0] < 1440
  );
}
