import { HttpErrorResponse } from '@angular/common/http';
import { ParamMap } from '@angular/router';
import { Language } from '../../core/i18n/translations';

export type Resource = 'routes' | 'stops';
export interface LocalizedName {
  en: string;
  de: string | null;
  ar: string | null;
}
export interface StopDraft {
  name: LocalizedName;
  active: boolean;
}
export interface RouteDraft {
  code: string;
  source: LocalizedName;
  destination: LocalizedName;
  active: boolean;
  stopIds: number[];
}
export interface VersionedRecord {
  id: number;
  active: boolean;
  version: number;
}
export type Stop = StopDraft & VersionedRecord;
export type BusRoute = RouteDraft & VersionedRecord;
export type RoutingRecord = Stop | BusRoute;
export interface RoutingPage<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}
export interface RoutingQuery {
  q: string;
  active: 'all' | 'true' | 'false';
  page: number;
  size: number;
  sort: string;
  direction: 'asc' | 'desc';
}
export const defaultSort = (resource: Resource) => (resource === 'routes' ? 'code' : 'name');
export const localizedName = (name: LocalizedName, lang: Language) => name[lang] || name.en;
export const recordLabel = (record: RoutingRecord, lang: Language) =>
  'code' in record ? record.code : localizedName(record.name, lang);

function single(params: ParamMap, key: string): string | null {
  return params.getAll(key).length === 1 ? params.get(key) : null;
}

function integer(value: string | null, min: number, max: number, fallback: number): number {
  const number = value !== null && /^\d+$/.test(value) ? Number(value) : NaN;
  return Number.isSafeInteger(number) && number >= min && number <= max ? number : fallback;
}

export function editIdFromParams(params: ParamMap): number | null {
  return integer(single(params, 'edit'), 1, Number.MAX_SAFE_INTEGER, 0) || null;
}

export function queryFromParams(params: ParamMap, resource: Resource): RoutingQuery {
  const q = single(params, 'q')?.trim() ?? '';
  const active = single(params, 'active');
  const sort = single(params, 'sort');
  return {
    q: q.length <= 100 ? q : '',
    active: active === 'true' || active === 'false' ? active : 'all',
    page: integer(single(params, 'page'), 0, 10000, 0),
    size: integer(single(params, 'size'), 1, 100, 20),
    sort: sort === 'id' || sort === 'active' ? sort : defaultSort(resource),
    direction: single(params, 'direction') === 'desc' ? 'desc' : 'asc',
  };
}

export function queryParams(query: RoutingQuery, resource: Resource) {
  return {
    q: query.q || null,
    active: query.active === 'all' ? null : query.active,
    page: query.page || null,
    size: query.size === 20 ? null : query.size,
    sort: query.sort === defaultSort(resource) ? null : query.sort,
    direction: query.direction === 'asc' ? null : query.direction,
  };
}

const errorCodes = [
  'INVALID_REQUEST',
  'VALIDATION_FAILED',
  'AUTHENTICATION_REQUIRED',
  'ACCESS_DENIED',
  'STOP_NOT_FOUND',
  'ROUTE_NOT_FOUND',
  'STOP_VERSION_CONFLICT',
  'ROUTE_VERSION_CONFLICT',
  'ROUTE_CODE_CONFLICT',
  'STOP_IN_USE',
  'ROUTE_IN_USE',
  'ROUTE_STOPS_INVALID',
] as const;
export type RoutingError = (typeof errorCodes)[number] | 'UNAVAILABLE';
export function routingError(error: unknown): RoutingError {
  const code: unknown = error instanceof HttpErrorResponse ? error.error?.code : undefined;
  return errorCodes.find((allowed) => allowed === code) ?? 'UNAVAILABLE';
}
