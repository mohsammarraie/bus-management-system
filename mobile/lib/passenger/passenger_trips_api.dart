import '../api/mobile_api.dart';

typedef PassengerTrip = ({
  int id,
  String route,
  String bus,
  Map<String, String?> destination,
});
typedef PassengerTripPage = ({List<PassengerTrip> rows, bool hasMore});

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
}
