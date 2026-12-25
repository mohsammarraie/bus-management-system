# Routes and stops API

ADMIN-only resources at `/api/v1/routes` and `/api/v1/stops`. Use the existing application session and CSRF header, as for [buses](buses-api.md). All endpoints appear in [Swagger UI](../README.md#api-documentation--swagger--openapi).

| Method | Path (for either resource) | Success |
|---|---|---|
| GET | collection | 200, paginated list |
| POST | collection | 201, record and relative `Location` |
| GET | `/{id}` | 200, record |
| PUT | `/{id}` | 200, full replacement of editable fields |
| DELETE | `/{id}?version={version}` | 204 |

## Payloads

Create a stop:

```json
{ "name": { "en": "Central Station", "de": "Hauptbahnhof", "ar": null }, "active": true }
```

Create a route, using existing stop IDs in travel order:

```json
{
  "code": "R1",
  "source": { "en": "Central Station", "de": "Hauptbahnhof", "ar": null },
  "destination": { "en": "City Centre", "de": "Stadtzentrum", "ar": null },
  "active": true,
  "stopIds": [1, 2]
}
```

Responses add generated `id` and server-managed `version`. PUT requires every editable field plus the latest `version`; DELETE requires that version in the query. Reads never increment versions; identical PUTs may leave them unchanged. Unknown fields and incorrect JSON scalar types are rejected, including numbers supplied as names.

- Localized text requires `en`; `de`/`ar` may be absent or null. Present names are 1–512 characters, without surrounding Unicode whitespace or control characters. Missing translations remain null; clients use English as fallback. No automatic translation or language-specific character restrictions.
- Route codes are unique, 1–32 uppercase ASCII letters/digits/hyphens, beginning with a letter/digit. Names need not be unique. Source/destination labels remain independent of stops, preserving the legacy route model.
- `stopIds` is required: 0–100 distinct positive existing IDs. Array order becomes contiguous zero-based database positions. Empty routes support preparation before stops are added; scheduling eligibility will be defined in the scheduling feature. Inactive master data remains editable/referenceable by admins.
- PUT replaces the complete ordering atomically. Reordering alone increments the route version. Concurrent/stale writes return 409 and require a fresh read before retrying.
- Deleting a route removes its owned ordering, retaining reusable stops. Referenced stops cannot be deleted; deactivate them instead. Future schedule/trip foreign keys will protect referenced routes. Stops have independent versions; renaming a stop does not increment route versions.

## Lists and errors

Both lists use `{ content, page, size, totalElements, totalPages }`, matching buses. Defaults: `page=0`, `size=20`, `direction=asc`; bounds: page 0–10000, size 1–100. Optional `active=true|false` filters status.

| Resource | `sort` values (default first) | `q` searches |
|---|---|---|
| Stops | `name`, `id`, `active` | Names in en/de/ar |
| Routes | `code`, `id`, `active` | Code and source/destination in en/de/ar |

Search is a case-insensitive substring, max 100 characters; `%`, `_` and backslash are literal. Stop name sorting uses English. All non-ID sorts add an ascending ID tie-breaker. Route list entries include ordered stop IDs, loaded in batches within the service transaction.

Errors use the existing `application/problem+json` contract. Validation supplies field codes, including nested keys such as `name.en`.

| Status | Codes |
|---|---|
| 400 | `INVALID_REQUEST`, `VALIDATION_FAILED`, `ROUTE_STOPS_INVALID` (duplicate/missing references) |
| 401 / 403 | `AUTHENTICATION_REQUIRED` / `ACCESS_DENIED` |
| 404 | `STOP_NOT_FOUND`, `ROUTE_NOT_FOUND` |
| 409 | `STOP_VERSION_CONFLICT`, `ROUTE_VERSION_CONFLICT`, `ROUTE_CODE_CONFLICT`, `STOP_IN_USE`, `ROUTE_IN_USE` |

## Persistence and scope

`routing/api` owns HTTP DTOs/controllers, `application` authorization/transactions, `domain` entities/value rules, and `persistence` JPA queries. No generic CRUD superclass. Flyway V2 adds `stops`, `routes` and `route_stops`; V1 and existing buses remain unchanged. Database foreign keys, code uniqueness, bounded positions and a deferred route/stop uniqueness constraint protect integrity. Deferring the last constraint permits atomic position swaps.

Run `./gradlew clean test bootJar` from `backend/`. Tests use disposable PostgreSQL containers and cover V1→V2 upgrade, constraints, security/CSRF, CRUD, search, ordering, rollback and concurrency.

## Angular management

ADMIN screens at `/routes` and `/stops` use the same paginated Material table and editing dialog. Search applies on submit. The URL preserves search, filter, sort, page and the selected editor. Reloading an editor fetches saved values; drafts stay in the form. List reads cancel when the query changes. Writes refresh the list on success, and version conflicts require an explicit reload.

Create reusable stops in **Stops**, then select and reorder them in the **Routes** editor. The stop picker searches all three languages and supports paging. Selected stops keep their positions while the picker query changes. Display names use the active language with English fallback. The page and dialogs use local signals and RxJS with the existing session and CSRF integration.

With the local Compose database running and V2 applied, run `sh scripts/seed-demo-routing.sh` from the repository root to load three synthetic Riverton routes and eight stops. Reruns reuse exact English stop names and existing route codes. Renaming a sample stop allows the original name to be seeded again.
