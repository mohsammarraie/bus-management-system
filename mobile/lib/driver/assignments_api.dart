import 'dart:convert';
import 'dart:io';

typedef Assignment = ({String route, String bus, DateTime serviceDate});
typedef AssignmentPage = ({List<Assignment> rows, bool hasMore});

class AssignmentsApi {
  AssignmentsApi(this.origin);

  final Uri origin;

  Future<AssignmentPage> list(String token, int page) async {
    final uri = origin.replace(
      path: '/api/v1/driver/assignments',
      queryParameters: {'page': '$page', 'size': '20'},
    );
    final client = HttpClient()
      ..connectionTimeout = const Duration(seconds: 10);
    try {
      final request = await client.getUrl(uri);
      request.followRedirects = false;
      request.headers.set(HttpHeaders.authorizationHeader, 'Bearer $token');
      final response = await request.close().timeout(
        const Duration(seconds: 15),
      );
      if (response.statusCode != HttpStatus.ok) {
        throw AssignmentRequestFailed(response.statusCode);
      }
      final body = await response
          .transform(utf8.decoder)
          .join()
          .timeout(const Duration(seconds: 15));
      final payload = jsonDecode(body) as Map<String, dynamic>;
      final rows = (payload['content'] as List<dynamic>).map((entry) {
        final row = entry as Map<String, dynamic>;
        return (
          route: row['routeCode'] as String,
          bus: row['registrationNumber'] as String,
          serviceDate: DateTime.parse(row['serviceDate'] as String),
        );
      }).toList();
      return (rows: rows, hasMore: page + 1 < (payload['totalPages'] as int));
    } finally {
      client.close(force: true);
    }
  }
}

class AssignmentRequestFailed implements Exception {
  const AssignmentRequestFailed(this.status);
  final int status;
}
