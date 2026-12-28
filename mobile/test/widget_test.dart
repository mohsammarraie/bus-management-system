import 'package:flutter_appauth/flutter_appauth.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/app.dart';
import 'package:mobile/auth/mobile_session.dart';
import 'package:mobile/driver/assignments_api.dart';

void main() {
  testWidgets('a missing access token permits sign-in retry', (tester) async {
    final session = MobileSession(
      Uri.parse('http://localhost:8082'),
      appAuth: _RetryAppAuth(),
    );
    final requests = <String>[];
    await tester.pumpWidget(
      BusManagementApp(
        signIn: session.signIn,
        listAssignments: (token, _) async {
          requests.add(token);
          return (rows: <Assignment>[], hasMore: false);
        },
      ),
    );
    await tester.tap(find.text('Sign in'));
    await tester.pump();
    expect(find.text('Could not sign in. Try again.'), findsOneWidget);
    expect(find.byType(LinearProgressIndicator), findsNothing);
    expect(requests, isEmpty);

    await tester.tap(find.text('Sign in'));
    await tester.pumpAndSettle();
    expect(requests, ['test-only']);
    expect(find.text('Assigned trips'), findsOneWidget);
  });

  testWidgets('a signed-in driver can page through their assignments', (
    tester,
  ) async {
    final calls = <int>[];
    await tester.pumpWidget(
      BusManagementApp(
        signIn: (_) async => 'test-only',
        listAssignments: (token, page) async {
          expect(token, 'test-only');
          calls.add(page);
          return (
            rows: [
              (
                route: 'R${page + 1}',
                bus: 'DEMO-BUS',
                serviceDate: DateTime(2027, 1, 15),
              ),
            ],
            hasMore: page == 0,
          );
        },
      ),
    );
    await tester.tap(find.text('Sign in'));
    await tester.pumpAndSettle();
    expect(find.text('R1'), findsOneWidget);
    await tester.tap(find.text('Load more'));
    await tester.pumpAndSettle();
    expect(find.text('R2'), findsOneWidget);
    expect(calls, [0, 1]);
    await tester.tap(find.byTooltip('Sign out'));
    await tester.pumpAndSettle();
    expect(find.text('Sign in'), findsOneWidget);
    expect(find.text('R1'), findsNothing);
  });

  testWidgets('an expired session clears assignments and restarts paging', (
    tester,
  ) async {
    var signIns = 0;
    final requests = <(String, int)>[];
    await tester.pumpWidget(
      BusManagementApp(
        signIn: (_) async => 'session-${++signIns}',
        listAssignments: (token, page) async {
          requests.add((token, page));
          if (page == 1) throw const AssignmentRequestFailed(401);
          return (
            rows: [
              (
                route: 'Route for $token',
                bus: 'DEMO-BUS',
                serviceDate: DateTime(2027, 1, 15),
              ),
            ],
            hasMore: true,
          );
        },
      ),
    );

    await tester.tap(find.text('Sign in'));
    await tester.pumpAndSettle();
    expect(find.text('Route for session-1'), findsOneWidget);
    await tester.tap(find.text('Load more'));
    await tester.pumpAndSettle();
    expect(find.text('Sign in'), findsOneWidget);
    expect(find.text('Route for session-1'), findsNothing);

    await tester.tap(find.text('Sign in'));
    await tester.pumpAndSettle();
    expect(find.text('Route for session-2'), findsOneWidget);
    expect(find.text('Route for session-1'), findsNothing);
    expect(requests, [('session-1', 0), ('session-1', 1), ('session-2', 0)]);
  });

  testWidgets('a passenger token cannot open the driver list', (tester) async {
    await tester.pumpWidget(
      BusManagementApp(
        signIn: (_) async => 'test-only',
        listAssignments: (_, _) async =>
            throw const AssignmentRequestFailed(403),
      ),
    );
    await tester.tap(find.text('Sign in'));
    await tester.pumpAndSettle();
    expect(
      find.text('This account cannot view driver assignments.'),
      findsOneWidget,
    );
  });

  testWidgets('German follows the device locale', (tester) async {
    tester.binding.platformDispatcher.localesTestValue = const [
      Locale('de', 'DE'),
    ];
    addTearDown(tester.binding.platformDispatcher.clearLocalesTestValue);
    await tester.pumpWidget(
      BusManagementApp(
        signIn: (_) async => 'test-only',
        listAssignments: (_, _) async => (rows: <Assignment>[], hasMore: false),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('Anmelden'), findsOneWidget);
  });
}

class _RetryAppAuth extends FlutterAppAuth {
  int attempts = 0;

  @override
  Future<AuthorizationTokenResponse> authorizeAndExchangeCode(
    AuthorizationTokenRequest request,
  ) async {
    attempts++;
    return AuthorizationTokenResponse(
      attempts == 1 ? null : 'test-only',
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
