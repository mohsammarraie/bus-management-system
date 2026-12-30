import 'package:mobile/api/mobile_api.dart';

import 'dart:async';

import 'package:flutter_appauth/flutter_appauth.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/app.dart';
import 'package:mobile/auth/mobile_session.dart';
import 'package:mobile/driver/assignments_api.dart';
import 'package:mobile/passenger/passenger_trips_api.dart';
import 'package:mobile/preferences/app_preferences.dart';

void main() {
  testWidgets('a missing access token permits sign-in retry', (tester) async {
    final session = MobileSession(
      Uri.parse('http://localhost:8082'),
      appAuth: _RetryAppAuth(),
    );
    final requests = <String>[];
    await tester.pumpWidget(
      _testApp(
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

  testWidgets(
    'sign-in is disabled while the browser is open and can be retried after cancellation',
    (tester) async {
      final pending = Completer<String>();
      await tester.pumpWidget(
        _testApp(
          signIn: (_) => pending.future,
          listAssignments: (_, _) async =>
              throw StateError('The driver never signed in.'),
        ),
      );
      await tester.tap(find.text('Sign in'));
      await tester.pump();
      expect(find.byType(LinearProgressIndicator), findsOneWidget);
      expect(
        tester.widget<FilledButton>(find.byType(FilledButton)).onPressed,
        isNull,
      );
      pending.completeError(
        FlutterAppAuthUserCancelledException(
          code: 'cancelled',
          platformErrorDetails: FlutterAppAuthPlatformErrorDetails.fromMap({}),
        ),
      );
      await tester.pumpAndSettle();
      expect(find.byType(LinearProgressIndicator), findsNothing);
      expect(find.text('Could not sign in. Try again.'), findsNothing);
      expect(
        tester.widget<FilledButton>(find.byType(FilledButton)).onPressed,
        isNotNull,
      );
    },
  );

  testWidgets(
    'opens the selected booking, starts, resumes, and completes its trip',
    (tester) async {
      Trip? trip;
      var startCalls = 0;
      var resumeCalls = 0;
      final assignment = _assignment();
      await tester.pumpWidget(
        _testApp(
          signIn: (_) async => 'test-only',
          listAssignments: (_, _) async => (rows: [assignment], hasMore: false),
          assignmentDetails: (token, id) async {
            expect((token, id), ('test-only', assignment.id));
            return _details(assignment, trip: trip);
          },
          startTrip: (token, id) async {
            expect((token, id), ('test-only', assignment.id));
            startCalls++;
            return trip = (id: 42, status: TripStatus.inProgress);
          },
          readTrip: (token, id) async {
            expect((token, id), ('test-only', 42));
            resumeCalls++;
            return trip!;
          },
          completeTrip: (token, id) async {
            expect((token, id), ('test-only', 42));
            return trip = (id: 42, status: TripStatus.completed);
          },
        ),
      );
      await tester.tap(find.text('Sign in'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('R1'));
      await tester.pumpAndSettle();
      expect(find.text('Airport'), findsOneWidget);
      expect(find.text('00:15 (next day)'), findsOneWidget);
      await tester.tap(find.text('Start trip'));
      await tester.pumpAndSettle();
      expect(find.text('In progress'), findsOneWidget);
      await tester.pageBack();
      await tester.pumpAndSettle();
      await tester.tap(find.text('R1'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Resume trip'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Complete trip'));
      await tester.pumpAndSettle();
      expect(find.text('Completed'), findsOneWidget);
      expect(find.text('Start trip'), findsNothing);
      expect(find.text('Complete trip'), findsNothing);
      expect((startCalls, resumeCalls), (1, 1));
    },
  );

  testWidgets(
    'active card resumes through a fresh read and refreshes after completion',
    (tester) async {
      Trip trip = (id: 42, status: TripStatus.inProgress);
      var listReads = 0;
      await tester.pumpWidget(
        _testApp(
          signIn: (_) async => 'test-only',
          listAssignments: (_, page) async {
            expect(page, 0);
            listReads++;
            return (
              rows: [
                _assignment(
                  status: trip.status == TripStatus.inProgress
                      ? AssignmentStatus.inProgress
                      : AssignmentStatus.completed,
                ),
              ],
              hasMore: false,
            );
          },
          assignmentDetails: (_, _) async =>
              _details(_assignment(), trip: trip),
          completeTrip: (_, id) async =>
              trip = (id: id, status: TripStatus.completed),
        ),
      );
      await tester.tap(find.text('Sign in'));
      await tester.pumpAndSettle();
      expect(find.text('In progress'), findsOneWidget);
      expect(find.byIcon(Icons.play_circle_outline), findsOneWidget);
      await tester.tap(find.text('Resume trip'));
      await tester.pumpAndSettle();
      expect(find.text('Share location'), findsOneWidget);
      await tester.tap(find.text('Complete trip'));
      await tester.pumpAndSettle();
      await tester.pageBack();
      await tester.pumpAndSettle();
      expect(listReads, 2);
      expect(find.text('Completed'), findsOneWidget);
      expect(find.byIcon(Icons.check_circle_outline), findsOneWidget);
      expect(find.text('Resume trip'), findsNothing);
    },
  );

  testWidgets('an expired session in trip details removes the detail route', (
    tester,
  ) async {
    await tester.pumpWidget(
      _testApp(
        signIn: (_) async => 'test-only',
        listAssignments: (_, _) async =>
            (rows: [_assignment()], hasMore: false),
        assignmentDetails: (_, _) async => throw const ApiRequestFailed(401),
      ),
    );
    await tester.tap(find.text('Sign in'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('R1'));
    await tester.pumpAndSettle();
    expect(find.text('Sign in'), findsOneWidget);
    expect(find.text('Trip details'), findsNothing);
  });

  testWidgets('an uncertain start reloads state without repeating the write', (
    tester,
  ) async {
    var startCalls = 0;
    final assignment = _assignment();
    await tester.pumpWidget(
      _testApp(
        preferences: const AppPreferences(appearance: ThemeMode.dark),
        signIn: (_) async => 'test-only',
        listAssignments: (_, _) async => (rows: [assignment], hasMore: false),
        assignmentDetails: (_, _) async => _details(
          assignment,
          trip: startCalls == 0
              ? null
              : (id: 42, status: TripStatus.inProgress),
        ),
        startTrip: (_, _) async {
          startCalls++;
          throw const ApiRequestFailed(503);
        },
      ),
    );
    await tester.tap(find.text('Sign in'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('R1'));
    await tester.pumpAndSettle();
    final status = find.text('Not started');
    expect(status, findsOneWidget);
    expect(Theme.of(tester.element(status)).brightness, Brightness.dark);
    await tester.tap(find.text('Start trip'));
    await tester.pumpAndSettle();
    expect(find.text('Start trip'), findsNothing);
    final error = find.text('Couldn’t update the trip');
    expect(error, findsOneWidget);
    final errorColor = Theme.of(tester.element(error))
        .colorScheme
        .errorContainer;
    expect(
      tester
          .widget<Card>(find.ancestor(of: error, matching: find.byType(Card)))
          .color,
      errorColor,
    );
    await tester.tap(find.text('Reload trip'));
    await tester.pumpAndSettle();
    expect(find.text('Resume trip'), findsOneWidget);
    expect(startCalls, 1);
  });

  testWidgets('a signed-in driver can page through their assignments', (
    tester,
  ) async {
    final calls = <int>[];
    await tester.pumpWidget(
      _testApp(
        signIn: (_) async => 'test-only',
        listAssignments: (token, page) async {
          expect(token, 'test-only');
          calls.add(page);
          return (
            rows: [
              (
                id: page + 1,
                route: 'R${page + 1}',
                bus: 'DEMO-BUS',
                serviceDate: DateTime(2027, 1, 15),
                status: null,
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

  testWidgets('refresh replaces the loaded pages and restarts pagination', (
    tester,
  ) async {
    final calls = <int>[];
    var refreshed = false;
    await tester.pumpWidget(
      _testApp(
        signIn: (_) async => 'test-only',
        listAssignments: (_, page) async {
          calls.add(page);
          return (
            rows: [
              (
                id: page + 1,
                route: '${refreshed ? 'New' : 'Old'} ${page + 1}',
                bus: 'DEMO-BUS',
                serviceDate: DateTime(2027, 1, 15),
                status: null,
              ),
            ],
            hasMore: page == 0,
          );
        },
      ),
    );
    await tester.tap(find.text('Sign in'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Load more'));
    await tester.pumpAndSettle();
    expect(find.text('Old 2'), findsOneWidget);

    refreshed = true;
    await tester.tap(find.byTooltip('Refresh assigned trips'));
    await tester.pumpAndSettle();
    expect(find.text('Old 1'), findsNothing);
    expect(find.text('Old 2'), findsNothing);
    expect(find.text('New 1'), findsOneWidget);

    await tester.tap(find.text('Load more'));
    await tester.pumpAndSettle();
    expect(find.text('New 2'), findsOneWidget);
    expect(calls, [0, 1, 0, 1]);
  });

  testWidgets(
    'pull-to-refresh works on an empty list and retry reuses page one',
    (tester) async {
      var requests = 0;
      await tester.pumpWidget(
        _testApp(
          signIn: (_) async => 'test-only',
          listAssignments: (_, page) async {
            expect(page, 0);
            requests++;
            if (requests == 2) throw const ApiRequestFailed(503);
            return (
              rows: requests == 1 ? <Assignment>[] : [_assignment()],
              hasMore: false,
            );
          },
        ),
      );
      await tester.tap(find.text('Sign in'));
      await tester.pumpAndSettle();
      expect(find.text('No trips are assigned to you.'), findsOneWidget);

      await tester.drag(
        find.text('No trips are assigned to you.'),
        const Offset(0, 350),
      );
      await tester.pumpAndSettle();
      expect(find.text('Could not load assigned trips.'), findsOneWidget);
      expect(requests, 2);

      await tester.tap(find.text('Try again'));
      await tester.pumpAndSettle();
      expect(find.text('R1'), findsOneWidget);
      expect(requests, 3);
    },
  );

  testWidgets('an expired session clears assignments and restarts paging', (
    tester,
  ) async {
    var signIns = 0;
    final requests = <(String, int)>[];
    await tester.pumpWidget(
      _testApp(
        signIn: (_) async => 'session-${++signIns}',
        listAssignments: (token, page) async {
          requests.add((token, page));
          if (page == 1) throw const ApiRequestFailed(401);
          return (
            rows: [
              (
                id: 5,
                route: 'Route for $token',
                bus: 'DEMO-BUS',
                serviceDate: DateTime(2027, 1, 15),
                status: null,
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

  testWidgets('driver list shows a forbidden response', (tester) async {
    await tester.pumpWidget(
      _testApp(
        signIn: (_) async => 'test-only',
        listAssignments: (_, _) async => throw const ApiRequestFailed(403),
      ),
    );
    await tester.tap(find.text('Sign in'));
    await tester.pumpAndSettle();
    expect(
      find.text('This account cannot view driver assignments.'),
      findsOneWidget,
    );
  });

  testWidgets('passenger sign-in opens the localized active-trip list', (
    tester,
  ) async {
    final calls = <int>[];
    final tripReads = <int>[];
    await tester.pumpWidget(
      _testApp(
        preferences: const AppPreferences(language: AppLanguage.ar),
        signIn: (language) async {
          expect(language, 'ar');
          return 'passenger';
        },
        readMobileRoles: (token) async {
          expect(token, 'passenger');
          return ['PASSENGER'];
        },
        listAssignments: (_, _) async =>
            throw StateError('Passenger entered driver list'),
        readPassengerLocation: (token, id) async {
          expect(token, 'passenger');
          tripReads.add(id);
          return (
            state: PassengerLocationState.awaitingPosition,
            position: null,
          );
        },
        listPassengerTrips: (token, page) async {
          expect(token, 'passenger');
          calls.add(page);
          return (
            rows: [
              (
                id: page + 1,
                route: 'R${page + 1}',
                bus: 'DEMO',
                destination: {
                  'en': 'Airport',
                  'ar': page == 0 ? 'المطار' : null,
                },
              ),
            ],
            hasMore: page == 0,
          );
        },
      ),
    );
    await tester.tap(find.text('تسجيل الدخول'));
    await tester.pumpAndSettle();
    final title = find.text('الرحلات النشطة');
    expect(Directionality.of(tester.element(title)), TextDirection.rtl);
    expect(find.text('المطار'), findsOneWidget);
    expect(find.text('الرحلات المعيّنة'), findsNothing);
    await tester.tap(find.text('عرض موقع الحافلة'));
    await tester.pumpAndSettle();
    expect(find.text('في انتظار مشاركة السائق للموقع.'), findsOneWidget);
    expect(tripReads, [1]);
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    await tester.pump(const Duration(seconds: 6));
    expect(tripReads, [1]);
    await tester.tap(find.text('عرض المزيد'));
    await tester.pumpAndSettle();
    expect(find.text('Airport'), findsOneWidget);
    await tester.tap(find.byTooltip('تحديث الرحلات النشطة'));
    await tester.pumpAndSettle();
    expect(find.text('Airport'), findsNothing);
    expect(calls, [0, 1, 0]);
  });

  testWidgets('a passenger 401 returns to sign-in', (tester) async {
    await tester.pumpWidget(
      _testApp(
        signIn: (_) async => 'passenger',
        readMobileRoles: (_) async => ['PASSENGER'],
        listAssignments: (_, _) async =>
            throw StateError('Passenger entered driver list'),
        listPassengerTrips: (_, _) async => throw const ApiRequestFailed(401),
      ),
    );
    await tester.tap(find.text('Sign in'));
    await tester.pumpAndSettle();
    expect(find.text('Sign in'), findsOneWidget);
    expect(find.text('Active trips'), findsNothing);
  });

  testWidgets('driver takes precedence for dual-role accounts', (tester) async {
    await tester.pumpWidget(
      _testApp(
        signIn: (_) async => 'both',
        readMobileRoles: (_) async => ['PASSENGER', 'DRIVER'],
        listAssignments: (_, _) async => (rows: <Assignment>[], hasMore: false),
      ),
    );
    await tester.tap(find.text('Sign in'));
    await tester.pumpAndSettle();
    expect(find.text('Assigned trips'), findsOneWidget);
  });

  testWidgets('an unsupported account stays signed out', (tester) async {
    await tester.pumpWidget(
      _testApp(
        signIn: (_) async => 'unsupported',
        readMobileRoles: (_) async => [],
        listAssignments: (_, _) async =>
            throw StateError('Unexpected driver list'),
      ),
    );
    await tester.tap(find.text('Sign in'));
    await tester.pumpAndSettle();
    expect(
      find.text(
        'Use a driver or passenger account to sign in to the mobile app.',
      ),
      findsOneWidget,
    );
    expect(find.text('Sign in'), findsOneWidget);
  });

  testWidgets('trip details support Arabic RTL on a narrow phone', (
    tester,
  ) async {
    tester.view.physicalSize = const Size(320, 640);
    tester.view.devicePixelRatio = 1;
    tester.binding.platformDispatcher.localesTestValue = const [Locale('ar')];
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    addTearDown(tester.binding.platformDispatcher.clearLocalesTestValue);
    tester.platformDispatcher.textScaleFactorTestValue = 1.5;
    addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
    final assignment = _assignment();
    await tester.pumpWidget(
      _testApp(
        signIn: (_) async => 'test-only',
        listAssignments: (_, _) async => (rows: [assignment], hasMore: false),
        assignmentDetails: (_, _) async => _details(assignment),
      ),
    );
    await tester.tap(find.text('تسجيل الدخول'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('R1'));
    await tester.pumpAndSettle();

    final title = find.text('تفاصيل الرحلة');
    expect(title, findsOneWidget);
    expect(Directionality.of(tester.element(title)), TextDirection.rtl);
    expect(find.text('بدء الرحلة'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets('German follows the device locale', (tester) async {
    tester.binding.platformDispatcher.localesTestValue = const [
      Locale('de', 'DE'),
    ];
    addTearDown(tester.binding.platformDispatcher.clearLocalesTestValue);
    await tester.pumpWidget(
      _testApp(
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

Assignment _assignment({AssignmentStatus? status}) => (
  id: 7,
  route: 'R1',
  bus: 'DEMO-BUS',
  serviceDate: DateTime(2027, 1, 15),
  status: status,
);

AssignmentDetails _details(Assignment assignment, {Trip? trip}) => (
  assignment: assignment,
  trip: trip,
  timeZone: 'Europe/Berlin',
  stops: [
    (names: {'en': 'Airport'}, time: '00:15', dayOffset: 1),
  ],
);

BusManagementApp _testApp({
  AppPreferences preferences = const AppPreferences(),
  Future<List<String>> Function(String)? readMobileRoles,
  Future<PassengerTripPage> Function(String, int)? listPassengerTrips,
  Future<PassengerLocation> Function(String, int)? readPassengerLocation,
  required Future<String> Function(String) signIn,
  required Future<AssignmentPage> Function(String, int) listAssignments,
  Future<AssignmentDetails> Function(String, int)? assignmentDetails,
  Future<Trip> Function(String, int)? startTrip,
  Future<Trip> Function(String, int)? readTrip,
  Future<Trip> Function(String, int)? completeTrip,
}) => BusManagementApp(
  initialPreferences: preferences,
  savePreferences: (_) async {},
  readMobileRoles: readMobileRoles ?? (_) async => ['DRIVER'],
  listPassengerTrips:
      listPassengerTrips ??
      (_, _) async => throw StateError('Unexpected passenger list'),
  readPassengerLocation:
      readPassengerLocation ??
      (_, _) async => throw StateError('Unexpected passenger location'),
  signIn: signIn,
  publishLocation: (_, _, _) async =>
      throw StateError('Unexpected location upload'),
  listAssignments: listAssignments,
  assignmentDetails:
      assignmentDetails ??
      (_, _) async => throw StateError('Unexpected details'),
  startTrip: startTrip ?? (_, _) async => throw StateError('Unexpected start'),
  readTrip: readTrip ?? (_, _) async => throw StateError('Unexpected resume'),
  completeTrip:
      completeTrip ?? (_, _) async => throw StateError('Unexpected completion'),
);
