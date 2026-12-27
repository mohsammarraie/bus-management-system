import type { ParamMap } from '@angular/router';
import { serviceDateValid } from '../scheduling/scheduling.models';
import type { TripStatus } from '../trips/trip.models';

export const reportStatuses = ['IN_PROGRESS', 'COMPLETED', 'CANCELLED'] as const;
export const filterRecords = [
  { param: 'routeId', kind: 'routes' },
  { param: 'busId', kind: 'buses' },
  { param: 'driverId', kind: 'drivers' },
] as const;
export type RecordFilter = (typeof filterRecords)[number]['param'];

export interface ReportQuery {
  from: string;
  to: string;
  routeId: number | null;
  busId: number | null;
  driverId: number | null;
  status: TripStatus | '';
  page: number;
  size: number;
}

export interface TripReport {
  id: number;
  serviceDate: string;
  routeId: number;
  routeCode: string;
  busId: number;
  registrationNumber: string;
  driverId: number;
  driverUsername: string;
  status: TripStatus;
  plannedStart: string;
  plannedEnd: string;
  startedAt: string;
  endedAt: string | null;
  punctuality: 'EARLY' | 'ON_TIME' | 'LATE';
}

export function readReportQuery(params: ParamMap): ReportQuery {
  const single = (key: string) => (params.getAll(key).length === 1 ? params.get(key) : null);
  const integer = (key: string, min: number, max = Number.MAX_SAFE_INTEGER) => {
    const raw = single(key);
    if (raw === null || !/^\d+$/.test(raw)) return null;
    const value = Number(raw);
    return Number.isSafeInteger(value) && value >= min && value <= max ? value : null;
  };
  const rawFrom = single('from') ?? '';
  const rawTo = single('to') ?? '';
  const from = serviceDateValid(rawFrom) ? rawFrom : '';
  const to = serviceDateValid(rawTo) ? rawTo : '';
  const rangeValid = !from || !to || from <= to;
  const status = single('status');
  return {
    from: rangeValid ? from : '',
    to: rangeValid ? to : '',
    routeId: integer('routeId', 1),
    busId: integer('busId', 1),
    driverId: integer('driverId', 1),
    status: reportStatuses.find((candidate) => candidate === status) ?? '',
    page: integer('page', 0, 10000) ?? 0,
    size: integer('size', 1, 100) ?? 20,
  };
}
