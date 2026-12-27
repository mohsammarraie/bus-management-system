# Live tracking API

The application session authenticates all requests. Driver writes also require the `X-XSRF-TOKEN` header. Successful tracking responses use `Cache-Control: no-store`.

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
- **401/403** Missing session, role, or CSRF header
- **404** `TRIP_NOT_FOUND` for an unknown trip or a driver upload to someone else's trip
- **409** `LOCATION_TRIP_ENDED`, `LOCATION_OUT_OF_ORDER`, `LOCATION_SAMPLE_CONFLICT`
- **429** `LOCATION_RATE_LIMITED`, with `Retry-After: 5`

## Angular demo

Start a [seeded trip](scheduling-api.md#start-a-demo-trip), open **Trip details** as `demo-driver`, and select **Share location**. Allow location access in the browser. Use localhost or HTTPS. The app waits for a fix accurate to 100 metres and sends at most one update every 5.2 seconds. It pauses in background tabs or offline, and stops on denial, sign-out, explicit stop, or trip closure. After a reload, choose **Share location** again.

Sign in as `demo-passenger` in a separate browser profile, open **Trips**, and select **View position**. The selected trip survives a reload. The view polls every five seconds, slows down on errors, and stops polling when closed or when the trip ends. After sharing stops, the passenger sees the last position until it becomes stale.

Leaflet uses attributed OpenStreetMap tiles for low-volume demos. The browser requests tiles for the viewed map area. Automated checks substitute local tiles and synthetic positions. [Tile usage policy](https://operations.osmfoundation.org/policies/tiles/)
