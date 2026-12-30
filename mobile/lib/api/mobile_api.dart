import 'dart:convert';
import 'dart:io';

class MobileApi {
  MobileApi(this.origin);

  final Uri origin;

  Future<Map<String, dynamic>> request(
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
        throw ApiRequestFailed(response.statusCode, code: code);
      }
      final payload = jsonDecode(responseBody);
      if (payload is! Map<String, dynamic>) {
        throw const FormatException('Expected an API response object');
      }
      return payload;
    } finally {
      client.close(force: true);
    }
  }
}

class ApiRequestFailed implements Exception {
  const ApiRequestFailed(this.status, {this.code});
  final int status;
  final String? code;
}
