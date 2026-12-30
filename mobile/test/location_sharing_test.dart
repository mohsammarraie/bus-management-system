import 'package:mobile/api/mobile_api.dart';

import 'dart:async';
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mobile/driver/assignment_detail_screen.dart';
import 'package:mobile/driver/assignments_api.dart';
import 'package:mobile/driver/tracking/driver_location.dart';
import 'package:mobile/driver/tracking/location_sharing.dart';
import 'package:mobile/driver/tracking/location_source.dart';
import 'package:mobile/l10n/app_localizations.dart';

final _now = DateTime.utc(2027, 1, 15, 8, 30);

DriverLocation _fix({DateTime? time, double accuracy = 12}) => DriverLocation(
  latitude: 52.52,
  longitude: 13.405,
  accuracyMeters: accuracy,
  capturedAt: time ?? _now,
);

void main() {
  test(
    'validates GPS freshness and accuracy and serializes the API payload',
    () {
      expect(_fix().isUsable(_now), isTrue);
      expect(_fix(accuracy: double.nan).isUsable(_now), isFalse);
      expect(_fix(accuracy: 101).isUsable(_now), isFalse);
      expect(
        _fix(time: _now.subtract(const Duration(seconds: 20))).isUsable(_now),
        isFalse,
      );
      expect(
        _fix(time: _now.add(const Duration(seconds: 6))).isUsable(_now),
        isFalse,
      );
      expect(_fix().toJson(), {
        'latitude': 52.52,
        'longitude': 13.405,
        'accuracyMeters': 12.0,
        'capturedAt': '2027-01-15T08:30:00.000Z',
      });
    },
  );

  test('denial and disabled location never subscribe to GPS', () async {
    for (final (access, status) in [
      (LocationAccess.denied, SharingStatus.denied),
      (LocationAccess.deniedForever, SharingStatus.deniedForever),
      (LocationAccess.serviceOff, SharingStatus.serviceOff),
    ]) {
      final source = _Source(Future.value(access));
      final sharing = LocationSharing(
        source: source,
        publish: (_) async => fail('Unexpected upload'),
        onSessionExpired: () => fail('Unexpected session expiration'),
      );
      await sharing.start();
      expect(sharing.status, status);
      expect(sharing.enabled, isFalse);
      expect(source.fixes.hasListener, isFalse);
      sharing.dispose();
      await source.fixes.close();
    }
  });

  test(
    'a permission result arriving after the driver stops is discarded',
    () async {
      final permission = Completer<LocationAccess>();
      final source = _Source(permission.future);
      final sharing = LocationSharing(
        source: source,
        publish: (_) async => fail('Unexpected upload'),
        onSessionExpired: () => fail('Unexpected session expiration'),
      );
      final starting = sharing.start();
      sharing.stop(SharingStatus.paused);
      permission.complete(LocationAccess.granted);
      await starting;
      expect(sharing.status, SharingStatus.paused);
      expect(source.fixes.hasListener, isFalse);
      sharing.dispose();
      await source.fixes.close();
    },
  );

  test(
    'publishes one fix at a time and ignores a late result after stop',
    () async {
      final source = _Source(Future.value(LocationAccess.granted));
      final response = Completer<void>();
      final updates = <DriverLocation>[];
      final sharing = LocationSharing(
        source: source,
        publish: (fix) {
          updates.add(fix);
          return response.future;
        },
        onSessionExpired: () => fail('Unexpected session expiration'),
        now: () => _now,
      );
      await sharing.start();
      source.fixes.add(_fix(accuracy: 300));
      source.fixes.add(_fix());
      source.fixes.add(_fix(time: _now.add(const Duration(milliseconds: 1))));
      expect(updates, hasLength(1));
      expect(sharing.status, SharingStatus.awaitingFix);
      sharing.stop();
      response.completeError(const ApiRequestFailed(401));
      await Future<void>.delayed(Duration.zero);
      expect(sharing.status, SharingStatus.off);
      expect(source.fixes.hasListener, isFalse);
      sharing.dispose();
      await source.fixes.close();
    },
  );

  test('handles offline, expired sessions and ended trips', () async {
    for (final (error, status, expires) in [
      (const SocketException('Offline'), SharingStatus.offline, false),
      (const ApiRequestFailed(401), SharingStatus.off, true),
      (
        const ApiRequestFailed(409, code: 'LOCATION_TRIP_ENDED'),
        SharingStatus.tripUnavailable,
        false,
      ),
    ]) {
      final source = _Source(Future.value(LocationAccess.granted));
      var sessionExpired = false;
      final sharing = LocationSharing(
        source: source,
        publish: (_) async => throw error,
        onSessionExpired: () => sessionExpired = true,
        now: () => _now,
      );
      await sharing.start();
      source.fixes.add(_fix());
      await Future<void>.delayed(Duration.zero);
      expect(sharing.status, status);
      expect(sessionExpired, expires);
      expect(source.fixes.hasListener, status == SharingStatus.offline);
      sharing.dispose();
      await source.fixes.close();
    }
  });

  testWidgets(
    'backgrounding stops sharing and completion cancels a restarted share',
    (tester) async {
      final source = _Source(Future.value(LocationAccess.granted));
      addTearDown(source.fixes.close);
      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
      await tester.pumpWidget(
        MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          home: AssignmentDetailScreen(
            loadDetails: () async => (
              assignment: (
                id: 1,
                route: 'R1',
                bus: 'DEMO',
                serviceDate: _now,
                status: null,
              ),
              trip: (id: 2, status: TripStatus.inProgress),
              timeZone: 'Europe/Berlin',
              stops: <ScheduledStop>[],
            ),
            startTrip: () async => fail('Already started'),
            readTrip: (id) async => (id: id, status: TripStatus.inProgress),
            completeTrip: (id) async => (id: id, status: TripStatus.completed),
            publishLocation: (_, _) async {},
            locationSource: source,
            onSessionExpired: () => fail('Unexpected session expiration'),
          ),
        ),
      );
      await tester.pumpAndSettle();
      expect(find.text('Share location'), findsNothing);
      await tester.tap(find.text('Resume trip'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Share location'));
      await tester.pumpAndSettle();
      expect(source.fixes.hasListener, isTrue);
      expect(find.textContaining('Last position sent'), findsNothing);
      source.fixes.add(_fix(time: DateTime.now()));
      await tester.pumpAndSettle();
      expect(find.text('Sharing location with passengers.'), findsOneWidget);
      expect(find.textContaining('Last position sent'), findsOneWidget);

      await tester.binding.defaultBinaryMessenger.handlePlatformMessage(
        SystemChannels.lifecycle.name,
        const StringCodec().encodeMessage('AppLifecycleState.paused'),
        (_) {},
      );
      expect(source.fixes.hasListener, isFalse);
      await tester.binding.defaultBinaryMessenger.handlePlatformMessage(
        SystemChannels.lifecycle.name,
        const StringCodec().encodeMessage('AppLifecycleState.resumed'),
        (_) {},
      );
      await tester.pumpAndSettle();
      expect(find.textContaining('Sharing paused'), findsOneWidget);
      expect(find.textContaining('Last position sent'), findsNothing);
      expect(source.fixes.hasListener, isFalse);

      await tester.tap(find.text('Share location'));
      await tester.pumpAndSettle();
      expect(source.fixes.hasListener, isTrue);
      await tester.tap(find.text('Complete trip'));
      await tester.pumpAndSettle();
      expect(source.fixes.hasListener, isFalse);
      expect(find.text('Completed'), findsOneWidget);
      expect(find.text('Share location'), findsNothing);
    },
  );
}

class _Source extends LocationSource {
  _Source(this.permission);

  final Future<LocationAccess> permission;
  final fixes = StreamController<DriverLocation>.broadcast(sync: true);

  @override
  Future<LocationAccess> requestAccess() => permission;

  @override
  Stream<DriverLocation> positions() => fixes.stream;
}
