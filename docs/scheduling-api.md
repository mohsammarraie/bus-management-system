# Schedules and assignments API

Admins manage reusable timetables at `/api/v1/schedules` and dated bus bookings at `/api/v1/schedule-assignments`. Use the existing application session and CSRF header. Both resources are available in [Swagger UI](../README.md#api-documentation--swagger--openapi).

| Operation | Request | Result |
|---|---|---|
| List timetables | `GET /api/v1/schedules?routeId=12` | Timetables and ordered stop times |
| List bookings | `GET /api/v1/schedule-assignments?serviceDate=2027-01-15&busId=7` | Schedule overview with route code, bus registration and reservation window |
| Read | `GET /{id}` on either resource | Record and current version |
| Create | `POST` to either collection | 201, record and relative `Location` |
| Replace | `PUT /{id}` with the latest version | Updated record |
| Delete | `DELETE /{id}?version=0` | 204 |

List filters are optional. Both lists accept zero-based `page` (0–10000) and `size` (1–100, default 20), returning `content`, `page`, `size`, `totalElements` and `totalPages`. Assignments sort by service date, start instant and ID. A service-date filter selects bookings that begin on that local date.

## Timetables

Create a timetable using the route's complete stop order.

```json
{
  "routeId": 12,
  "active": true,
  "stopTimes": [
    { "stopId": 51, "time": "23:40", "dayOffset": 0 },
    { "stopId": 52, "time": "00:20", "dayOffset": 1 }
  ]
}
```

- A timetable needs at least two stops. Times are strictly increasing in `HH:mm` format with day offsets 0 or 1. The first stop starts on day 0 and the full interval is less than 24 hours.
- Saving captures the route code, stop order and localized names. A replacement of stop times uses the current route order. A status-only edit preserves the snapshot.
- PUT accepts `active`, `stopTimes` and `version`. The route ID is fixed. With assignments present, only status can change. Create a separate timetable for a changed service. Existing assignments remain visible and continue reserving their bus until released.
- A timetable with assignments cannot be deleted. Its route and stops also remain protected by foreign keys.

## Bus bookings

Create a booking with `{"scheduleId": 4, "busId": 7, "serviceDate": "2027-01-15"}`. PUT accepts `busId`, `serviceDate` and `version`. The timetable ID is fixed. A timetable can have one bus per service date. Each date is booked explicitly.

Service dates and timetable entries use `Europe/Berlin` (CET in winter, CEST in summer). The API returns `startsAt` and `endsAt` as UTC instants. Ambiguous or nonexistent local times are rejected. Service dates are limited to years 2000–9999.

On backend startup, Flyway V5 keeps the saved service date and timetable clock times, rebuilds planned booking instants, and increments the version of changed bookings. Actual trip start and end timestamps are preserved. If an existing booking has a daylight-saving ambiguity, a missing time, or a resulting bus reservation conflict, Flyway stops and reports the booking ID. Resolve it with the previous app version before retrying. To see Berlin times in a DBeaver SQL session, run `SET TIME ZONE 'Europe/Berlin'`.

A bus cannot be booked into overlapping or touching intervals, including across midnight. For example, a Jan 15 service that ends at 00:20 on Jan 16 blocks a Jan 16 booking that starts at 00:20. Create and reassignment require an active timetable, route and target bus. Existing bookings can be released even when these records have been deactivated.

## Driver assignment and trip lifecycle

| Role | Request | Result |
|---|---|---|
| DRIVER | `PUT /api/v1/driver/profile` | Registers the signed-in account using its Keycloak subject. Repeat to refresh the display username. |
| ADMIN | `GET /api/v1/drivers` | Paged directory of registered drivers |
| ADMIN | `PUT /api/v1/schedule-assignments/{id}/driver` | Assign or clear using `{"driverId": 2, "version": 0}`. Send an explicit `null` driver ID to clear. |
| DRIVER | `GET /api/v1/driver/assignments` and `GET .../{id}` | Own bookings, with an optional `serviceDate` filter and `assignmentStatus` on list rows. Detail adds earliest start and ordered timetable stops. |
| DRIVER | `POST /api/v1/driver/assignments/{id}/trips` | Start or retrieve the booking's existing trip |
| DRIVER | `GET /api/v1/driver/trips` and `GET .../{id}` | Own trips. Use `?status=IN_PROGRESS` to resume an ongoing trip across service dates. |
| DRIVER | `POST /api/v1/driver/trips/{id}/complete` or `POST /api/v1/driver/trips/{id}/cancel` | End the active trip and return its final state |

Driver bookings are ranked before pagination: in progress, ready to start, upcoming, completed or missed, then cancelled. Ready and upcoming use earliest departure first. Past bookings use latest scheduled departure first. An unstarted booking is ready from 30 minutes before departure until the scheduled end, when it becomes missed. Starting still checks driver ownership, service availability, and conflicts. The admin booking list keeps its chronological order.

Starts open 30 minutes before departure and close at planned arrival, using the dated booking's UTC instants. The schedule, route and bus must be active at start. Each booking has one trip. Each bus and driver can have one trip in progress at a time. Once a trip exists, its booking and driver are fixed. Repeating the same action returns the existing result. A conflicting end action returns `TRIP_STATE_CONFLICT`.

Driver endpoints return 404 for another driver's records. Browser mutations require the application session and CSRF header. The [mobile client](../mobile/README.md#api-boundary) uses a stateless bearer token for its supported trip endpoints. Flyway V4 preserves existing bookings with no driver assigned. Keycloak subjects are scoped to this application's configured realm.

## Optional demo data

With the local stack running and V3 applied, run these from the repository root.

```sh
sh scripts/seed-demo-data.sh
sh scripts/seed-demo-routing.sh
sh scripts/seed-demo-scheduling.sh
```

The scheduling seed uses the active Riverton routes and demo buses to create morning, evening and overnight timetables, with bookings on January 15 and 16, 2027. It skips any matching timetable on rerun and skips bookings that conflict with an existing reservation. Sign in as an admin and open **Schedules** or **Bus assignments**. Set the service date to January 15 or 16, 2027 to see that day's bookings.

### Start a demo trip

With the current local app running and the routing examples loaded, run:

```sh
python3 scripts/seed-demo-trip.py
```

Enter the local `DEMO_USER_PASSWORD` when prompted. For host development, pass `--url http://localhost:4200`. The seed registers `demo-driver` through Keycloak and books `DEMO-TRIP-BUS` on `DEMO-R1` for the current time. It prints the booking ID and the end of the start window. A rerun reuses an eligible unstarted booking and preserves existing trip history.

Sign in as `demo-driver`, open **Driver workspace**, select the booking and choose **Start trip**.

## Angular management

Open **Schedules** (`/schedules`) in the admin navigation. The timetable editor takes the stop order from the selected route. Choose **Next day** for stops after midnight. An existing timetable opens with its saved stop snapshot. For an unassigned timetable, **Use current route stops** brings in the route's latest stop order.

Open **Bus assignments** (`/schedule-assignments`) to reserve, reassign or release a bus. The overview shows the service date and both ends of the booking window in `Europe/Berlin`. Select **Search** to apply route, bus or service-date filters. The applied filters and pagination persist in the URL. Booking conflicts preserve the draft. Reloading after a stale edit replaces the draft with the latest saved values.

Use **Assign driver** on a booking to select a registered driver or clear the current assignment. Drivers can register their profile in **Driver workspace** (`/driver`), open their bookings and view timetable stops. **Resume trip** restores the active trip independently of the booking date filter. Complete and cancel require confirmation. If a write result is uncertain, reload the latest state before retrying.

## Errors and persistence

- **400** `INVALID_REQUEST`, `VALIDATION_FAILED`, `SCHEDULE_STOPS_INVALID`, `SCHEDULE_TIMES_INVALID`, `SERVICE_DATE_INVALID`.
- **404** `SCHEDULE_NOT_FOUND`, `ASSIGNMENT_NOT_FOUND`, `ROUTE_NOT_FOUND`, `BUS_NOT_FOUND`, `DRIVER_NOT_FOUND`, `TRIP_NOT_FOUND`.
- **409** `SCHEDULE_VERSION_CONFLICT`, `ASSIGNMENT_VERSION_CONFLICT`, `SCHEDULE_IN_USE`, `SCHEDULE_DATE_CONFLICT`, `BUS_ASSIGNMENT_CONFLICT`, `SCHEDULE_INACTIVE`, `ROUTE_INACTIVE`, `BUS_INACTIVE`, `ASSIGNMENT_IN_USE`, `TRIP_OUTSIDE_START_WINDOW`, `ACTIVE_TRIP_CONFLICT`, `TRIP_STATE_CONFLICT`.

Flyway V3 adds three tables. The service uses Spring JDBC for explicit row locks and booking-window queries. Writes lock the timetable first and lock affected buses in ascending ID order, then check conflicts under READ COMMITTED. Keeping these operations in one transaction means the next writer sees the committed booking before it can reserve the bus. The database enforces foreign keys and uniqueness per timetable and date. The overlap rule is enforced through the service, so booking writes should use the API.
