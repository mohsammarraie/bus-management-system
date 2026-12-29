import 'package:flutter_appauth/flutter_appauth.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/auth/mobile_session.dart';

void main() {
  test(
    'requests the mobile client with the selected language and HTTPS issuer',
    () async {
      final auth = _AppAuth('access-token');
      final session = MobileSession(
        Uri.parse('https://example.test'),
        appAuth: auth,
      );

      expect(await session.signIn('de'), 'access-token');
      expect(auth.request.clientId, 'bus-management-mobile');
      expect(
        auth.request.issuer,
        'https://example.test/identity/realms/bus-management',
      );
      expect(auth.request.additionalParameters, {'ui_locales': 'de'});
      expect(auth.request.allowInsecureConnections, isFalse);
    },
  );

  for (final token in [null, '']) {
    test('rejects unusable access token ($token)', () async {
      final session = MobileSession(
        Uri.parse('http://localhost:8082'),
        appAuth: _AppAuth(token),
      );

      await expectLater(session.signIn('en'), throwsFormatException);
    });
  }
}

class _AppAuth extends FlutterAppAuth {
  _AppAuth(this.accessToken);

  final String? accessToken;
  late AuthorizationTokenRequest request;

  @override
  Future<AuthorizationTokenResponse> authorizeAndExchangeCode(
    AuthorizationTokenRequest request,
  ) async {
    this.request = request;
    return AuthorizationTokenResponse(
      accessToken,
      null,
      null,
      null,
      null,
      null,
      null,
      null,
    );
  }
}
