# Trip reporting API

`GET /api/v1/reports/trips` lists recorded trip executions for an ADMIN session. The response is available in [Swagger UI](../README.md#api-documentation--swagger--openapi).

| Parameter | Meaning |
|---|---|
| `from`, `to` | Optional inclusive Berlin service dates in `YYYY-MM-DD` format. Either bound can be omitted. |
| `routeId`, `busId`, `driverId` | Optional positive IDs |
| `status` | Optional `IN_PROGRESS`, `COMPLETED` or `CANCELLED` |
| `page`, `size` | Zero-based page (0–10000) and page size (1–100). Defaults are 0 and 20. |

Filters combine with AND. Results sort by service date, actual start, then trip ID, all descending. The response uses the standard `content`, `page`, `size`, `totalElements`, and `totalPages` fields. A page beyond the results has empty content and retains the total count.

Each row includes the trip ID, service date, route, bus, driver, status, planned start/end, actual start/end and punctuality. The recorded route code and bus registration remain visible after master data is renamed. The driver name comes from the current profile. Times are UTC instants for display in `Europe/Berlin`. An overnight trip belongs to the booking's service date. In-progress trips have a null actual end.

Punctuality compares actual start to planned start. A start within ten minutes in either direction, including the boundary, is `ON_TIME`. Outside that range, it is `EARLY` or `LATE`.

To try the report locally, start and complete a [demo trip](scheduling-api.md#start-a-demo-trip), then sign in as `demo-admin` and open **Trip history** (`/reports`). Search applies the filters and saves them in the URL together with pagination.
