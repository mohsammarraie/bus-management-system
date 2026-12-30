# Live tracking API

Browser requests use the application session. Browser driver writes also require the `X-XSRF-TOKEN` header. The Flutter app sends `Authorization: Bearer <access-token>` on driver uploads and passenger reads. Spring checks the DRIVER role and trip ownership for either client. Successful tracking responses use `Cache-Control: no-store`.

| Role | Request | Result |
|---|---|---|
| DRIVER | `POST /api/v1/driver/trips/{id}/locations` | Saves a position for the caller's active trip and returns it with server receipt time |
| PASSENGER | `GET /api/v1/passenger/trips?page=0&size=20` | Active trips, newest first, with route code, bus registration, localized destination, planned instants and latest capture time |
| PASSENGER | `GET /api/v1/passenger/trips/{id}/locations/latest` | Trip status, location state and the latest position, when available |

```json
{
  "latitude": 52.52,
  "longitude": 13.405,
  "accuracyMeters": 12,
  "capturedAt": "2027-01-15T08:30:00Z"
}
```

Coordinates must be within ±90° latitude and ±180° longitude. Accuracy must be between 0 and 10,000 metres. Capture time may be up to 30 seconds old, up to 5 seconds ahead of server time and no more than 30 seconds before trip start, which permits the initial fix captured during startup. The API returns timestamps as UTC instants. Display planned times in `Europe/Berlin`.

A trip can accept a new position at most every five seconds. An identical retry of the latest sample returns its original receipt timestamp. The capture instant orders samples and identifies retries. Older valid samples and different data for the latest capture instant return 409.

| Location state | Position |
|---|---|
| `AWAITING_POSITION` | `null` while the trip has no fix |
| `FRESH` | Latest fix captured less than 30 seconds ago |
| `STALE` | Latest fix captured at least 30 seconds ago. Label it as stale in the map. |
| `TRIP_ENDED` | `null`. The current viewer can see `COMPLETED` or `CANCELLED`. |

Flyway V6 adds one position slot per trip. Upload and trip closure share a row lock. Completing or cancelling a trip removes its stored position in the same transaction and removes the trip from the active list. Replay and location history are outside this slice.

- **400** `VALIDATION_FAILED`, `INVALID_REQUEST`, `LOCATION_TIMESTAMP_INVALID`
- **401** Invalid or expired mobile bearer token, or an unauthenticated browser request that passes the CSRF check
- **403** Missing role or missing or invalid CSRF token for a browser write
- **404** `TRIP_NOT_FOUND` for an unknown trip or a driver upload to someone else's trip
- **409** `LOCATION_TRIP_ENDED`, `LOCATION_OUT_OF_ORDER`, `LOCATION_SAMPLE_CONFLICT`
- **429** `LOCATION_RATE_LIMITED`, with `Retry-After: 5`

## Angular driver

Start a [seeded trip](scheduling-api.md#start-a-demo-trip), open **Trip details** as `demo-driver`, and select **Share location**. Allow location access in the browser. Use localhost or HTTPS. The app waits for a fix accurate to 100 metres and sends at most one update every 5.2 seconds. It pauses in background tabs or offline, and stops on denial, sign-out, explicit stop, or trip closure. After a reload, choose **Share location** again.

## Passenger web map

Sign in as `demo-passenger` in a separate browser profile, open **Trips**, and select **View position**. The selected trip survives a reload. The view polls every five seconds, slows down on errors, and stops polling when closed or when the trip ends. After sharing stops, the map marks the last position stale once its capture time reaches 30 seconds. When the trip ends, the position is removed.

Leaflet uses attributed OpenStreetMap tiles for low-volume demos. The browser requests tiles for the viewed map area. Automated checks substitute local tiles and synthetic positions. [Tile usage policy](https://operations.osmfoundation.org/policies/tiles/)

## Flutter passenger

Open an active trip from the passenger list. The map uses the same latest-position endpoint and states as the browser. It polls five seconds after each successful read, retries at 10, 20 and then 30 seconds after connection failures, and stops when the map closes, the app leaves the foreground, or the trip ends. On return to the foreground it checks the current state before marking a position live again.

Map tiles load directly from OpenStreetMap with a visible attribution link and the native `flutter_map` tile cache. The tile service receives requests for the viewed area. Application tokens and passenger GPS stay out of tile requests. The public tile service is used for the demo. Review its usage policy and choose a suitable tile service before expanding usage. [OpenStreetMap tile policy](https://operations.osmfoundation.org/policies/tiles/)

## Flutter driver

Start or resume an active trip, choose **Share location**, and allow precise location while using the app. Updates require a recent fix accurate to 100 metres and are spaced at least 5.2 seconds apart. The app shows the last successful upload time. If the connection drops, it waits for a new fix and does not queue a location history. The same [passenger web map](#passenger-web-map) receives positions from either driver client. [Android setup and demo](../mobile/README.md#local-android-demo)

Sharing is scoped to the visible trip screen. Locking the phone, switching apps, leaving the screen, completing the trip or losing the session stops sharing. The driver can reopen or resume an active trip and choose **Share location** again.

### Screen-off sharing

The first version uses foreground-only capture so the driver controls sharing from the active trip screen. Screen-off tracking would be a separate feature using a driver-started Android location foreground service with an ongoing notification and a **Stop sharing** action. It could reuse the current upload API and passenger map. It would also need to handle token expiry, connectivity loss, battery use and cleanup when the trip ends, with testing on physical phones. [Android location foreground services](https://developer.android.com/develop/background-work/services/fgs/service-types#location)
