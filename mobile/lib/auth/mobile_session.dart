import 'package:flutter/foundation.dart';
import 'package:flutter_appauth/flutter_appauth.dart';

const _clientId = 'bus-management-mobile';
const _redirect =
    'io.github.mohsammarraie.busmanagement.mobile:/oauth2redirect';

Uri appOrigin() {
  const configured = String.fromEnvironment(
    'BMS_ORIGIN',
    defaultValue: 'http://localhost:8082',
  );
  final uri = Uri.parse(configured);
  final allowedHttp =
      kDebugMode && uri.scheme == 'http' && uri.host == 'localhost';
  if (!(uri.scheme == 'https' || allowedHttp) ||
      uri.host.isEmpty ||
      uri.authority.contains('@') ||
      (uri.path.isNotEmpty && uri.path != '/') ||
      uri.hasQuery ||
      uri.hasFragment) {
    throw ArgumentError(
      'BMS_ORIGIN must be an HTTPS origin or debug localhost.',
    );
  }
  return Uri.parse(uri.origin);
}

class MobileSession {
  MobileSession(this.origin, {this._appAuth = const FlutterAppAuth()});

  final Uri origin;
  final FlutterAppAuth _appAuth;

  Future<String> signIn(String language) async {
    final result = await _appAuth.authorizeAndExchangeCode(
      AuthorizationTokenRequest(
        _clientId,
        _redirect,
        issuer: '$origin/identity/realms/bus-management',
        scopes: const ['openid', 'profile'],
        promptValues: const ['login'],
        additionalParameters: {'ui_locales': language},
        allowInsecureConnections: kDebugMode && origin.scheme == 'http',
      ),
    );
    final accessToken = result.accessToken;
    if (accessToken == null || accessToken.isEmpty) {
      throw const FormatException(
        'The identity provider returned no access token.',
      );
    }
    return accessToken;
  }
}
