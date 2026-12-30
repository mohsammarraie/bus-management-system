import '../api/mobile_api.dart';

typedef PassengerTrip = ({
  int id,
  String route,
  String bus,
  Map<String, String?> destination,
});
typedef PassengerTripPage = ({List<PassengerTrip> rows, bool hasMore});

enum PassengerLocationState { awaitingPosition, fresh, stale, tripEnded }

typedef PassengerPosition = ({
  double latitude,
  double longitude,
  DateTime capturedAt,
});
typedef PassengerLocation = ({
  PassengerLocationState state,
  PassengerPosition? position,
});

class PassengerTripsApi {
  PassengerTripsApi(this._api);

  final MobileApi _api;

  Future<PassengerTripPage> list(String token, int page) async {
    final payload = await _api.request(
      token,
      'GET',
      '/api/v1/passenger/trips',
      query: {'page': '$page', 'size': '20'},
    );
    final rows = (payload['content'] as List<dynamic>).map((entry) {
      final row = entry as Map<String, dynamic>;
      return (
        id: row['id'] as int,
        route: row['routeCode'] as String,
        bus: row['registrationNumber'] as String,
        destination: Map<String, String?>.from(row['destination'] as Map),
      );
    }).toList();
    return (rows: rows, hasMore: page + 1 < (payload['totalPages'] as int));
  }

  Future<PassengerLocation> latestLocation(String token, int tripId) async {
    final payload = await _api.request(
      token,
      'GET',
      '/api/v1/passenger/trips/$tripId/locations/latest',
    );
    final state = switch (payload['locationState']) {
      'AWAITING_POSITION' => PassengerLocationState.awaitingPosition,
      'FRESH' => PassengerLocationState.fresh,
      'STALE' => PassengerLocationState.stale,
      'TRIP_ENDED' => PassengerLocationState.tripEnded,
      _ => throw const FormatException('Unknown passenger location state'),
    };
    if (payload['tripId'] != tripId) {
      throw const FormatException('Unexpected trip in location response');
    }
    if (state == PassengerLocationState.awaitingPosition ||
        state == PassengerLocationState.tripEnded) {
      return (state: state, position: null);
    }

    if (payload['position']
        case {
          'latitude': final num latitude,
          'longitude': final num longitude,
          'capturedAt': final String capturedAt,
        }
        when latitude >= -90 &&
            latitude <= 90 &&
            longitude >= -180 &&
            longitude <= 180) {
      return (
        state: state,
        position: (
          latitude: latitude.toDouble(),
          longitude: longitude.toDouble(),
          capturedAt: DateTime.parse(capturedAt).toUtc(),
        ),
      );
    }
    throw const FormatException('Invalid passenger position');
  }
}
