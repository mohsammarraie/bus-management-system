import 'dart:convert';
import 'dart:io';

import 'tracking/driver_location.dart';

typedef Assignment = ({int id, String route, String bus, DateTime serviceDate});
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
  AssignmentsApi(this.origin);

  final Uri origin;
  static const _assignments = '/api/v1/driver/assignments';
  static const _trips = '/api/v1/driver/trips';

  Future<AssignmentPage> list(String token, int page) async {
    final payload = await _request(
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
    final payload = await _request(token, 'GET', '$_assignments/$id');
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
      _trip(await _request(token, 'POST', '$_assignments/$id/trips'));

  Future<Trip> trip(String token, int id) async =>
      _trip(await _request(token, 'GET', '$_trips/$id'));

  Future<Trip> complete(String token, int id) async =>
      _trip(await _request(token, 'POST', '$_trips/$id/complete'));

  Future<void> publishLocation(
    String token,
    int tripId,
    DriverLocation location,
  ) async {
    await _request(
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
  );

  Trip _trip(Map<String, dynamic> row) =>
      (id: row['id'] as int, status: TripStatus.parse(row['status'] as String));

  Future<Map<String, dynamic>> _request(
    String token,
    String method,
    String path, {
    Map<String, String>? query,
    Map<String, Object>? body,
  }) async {
    final uri = origin.replace(path: path, queryParameters: query);
    final client = HttpClient()
      ..connectionTimeout = const Duration(seconds: 10);
    try {
      final request = await client.openUrl(method, uri);
      request.followRedirects = false;
      request.headers.set(HttpHeaders.authorizationHeader, 'Bearer $token');
      if (body != null) {
        request.headers.contentType = ContentType.json;
        request.write(jsonEncode(body));
      }
      final response = await request.close().timeout(
        const Duration(seconds: 15),
      );
      final responseBody = await response
          .transform(utf8.decoder)
          .join()
          .timeout(const Duration(seconds: 15));
      if (response.statusCode != HttpStatus.ok) {
        String? code;
        try {
          final problem = jsonDecode(responseBody);
          if (problem is Map<String, dynamic> && problem['code'] is String) {
            code = problem['code'] as String;
          }
        } on FormatException {
          // A gateway can return an error without a JSON body.
        }
        throw AssignmentRequestFailed(response.statusCode, code: code);
      }
      return jsonDecode(responseBody) as Map<String, dynamic>;
    } finally {
      client.close(force: true);
    }
  }
}

class AssignmentRequestFailed implements Exception {
  const AssignmentRequestFailed(this.status, {this.code});
  final int status;
  final String? code;
}
