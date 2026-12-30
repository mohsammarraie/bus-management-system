import '../api/mobile_api.dart';

import 'tracking/driver_location.dart';

typedef Assignment = ({
  int id,
  String route,
  String bus,
  DateTime serviceDate,
  AssignmentStatus? status,
});

enum AssignmentStatus {
  inProgress,
  readyToStart,
  upcoming,
  completed,
  missed,
  cancelled;

  static AssignmentStatus? parse(Object? value) => switch (value) {
    'IN_PROGRESS' => inProgress,
    'READY_TO_START' => readyToStart,
    'UPCOMING' => upcoming,
    'COMPLETED' => completed,
    'MISSED' => missed,
    'CANCELLED' => cancelled,
    null => null,
    _ => throw const FormatException('Unknown assignment status.'),
  };
}

typedef AssignmentPage = ({List<Assignment> rows, bool hasMore});

enum TripStatus {
  inProgress,
  completed,
  cancelled;

  static TripStatus parse(String value) => switch (value) {
    'IN_PROGRESS' => inProgress,
    'COMPLETED' => completed,
    'CANCELLED' => cancelled,
    _ => throw const FormatException('Unknown trip status.'),
  };
}

typedef Trip = ({int id, TripStatus status});
typedef ScheduledStop = ({
  Map<String, dynamic> names,
  String time,
  int dayOffset,
});
typedef AssignmentDetails = ({
  Assignment assignment,
  Trip? trip,
  String timeZone,
  List<ScheduledStop> stops,
});

class AssignmentsApi {
  AssignmentsApi(this._api);

  final MobileApi _api;
  static const _assignments = '/api/v1/driver/assignments';
  static const _trips = '/api/v1/driver/trips';

  Future<AssignmentPage> list(String token, int page) async {
    final payload = await _api.request(
      token,
      'GET',
      _assignments,
      query: {'page': '$page', 'size': '20'},
    );
    final rows = (payload['content'] as List<dynamic>)
        .map((entry) => _assignment(entry as Map<String, dynamic>))
        .toList();
    return (rows: rows, hasMore: page + 1 < (payload['totalPages'] as int));
  }

  Future<AssignmentDetails> details(String token, int id) async {
    final payload = await _api.request(token, 'GET', '$_assignments/$id');
    final assignment = payload['assignment'] as Map<String, dynamic>;
    final tripId = assignment['tripId'] as int?;
    final stops = (payload['stopTimes'] as List<dynamic>).map((entry) {
      final stop = entry as Map<String, dynamic>;
      return (
        names: stop['name'] as Map<String, dynamic>,
        time: stop['time'] as String,
        dayOffset: stop['dayOffset'] as int,
      );
    }).toList();
    return (
      assignment: _assignment(assignment),
      trip: tripId == null
          ? null
          : (
              id: tripId,
              status: TripStatus.parse(assignment['tripStatus'] as String),
            ),
      timeZone: assignment['timeZone'] as String,
      stops: stops,
    );
  }

  Future<Trip> start(String token, int id) async =>
      _trip(await _api.request(token, 'POST', '$_assignments/$id/trips'));

  Future<Trip> trip(String token, int id) async =>
      _trip(await _api.request(token, 'GET', '$_trips/$id'));

  Future<Trip> complete(String token, int id) async =>
      _trip(await _api.request(token, 'POST', '$_trips/$id/complete'));

  Future<void> publishLocation(
    String token,
    int tripId,
    DriverLocation location,
  ) async {
    await _api.request(
      token,
      'POST',
      '$_trips/$tripId/locations',
      body: location.toJson(),
    );
  }

  Assignment _assignment(Map<String, dynamic> row) => (
    id: row['id'] as int,
    route: row['routeCode'] as String,
    bus: row['registrationNumber'] as String,
    serviceDate: DateTime.parse(row['serviceDate'] as String),
    status: AssignmentStatus.parse(
      row['assignmentStatus'] ?? row['tripStatus'],
    ),
  );

  Trip _trip(Map<String, dynamic> row) =>
      (id: row['id'] as int, status: TripStatus.parse(row['status'] as String));
}
