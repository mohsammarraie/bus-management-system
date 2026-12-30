import 'dart:async';
import 'dart:convert';

import 'package:flutter/services.dart';
import 'package:flutter_map/flutter_map.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:latlong2/latlong.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mobile/api/mobile_api.dart';
import 'package:mobile/l10n/app_localizations.dart';
import 'package:mobile/passenger/passenger_live_map_screen.dart';
import 'package:mobile/passenger/passenger_trips_api.dart';

const _trip = (
  id: 7,
  route: 'R01',
  bus: 'DEMO-01',
  destination: {'en': 'Airport'},
);
const _awaiting = (
  state: PassengerLocationState.awaitingPosition,
  position: null,
);
const _ended = (state: PassengerLocationState.tripEnded, position: null);
final _fix = (
  latitude: 52.52,
  longitude: 13.405,
  capturedAt: DateTime.utc(2027, 1, 15, 8, 30),
);

void main() {
  test('latest location parses the passenger response and validates its trip and position', () async {
    final api = _Api();
    final trips = PassengerTripsApi(api);
    expect(await trips.latestLocation('passenger', 7), (
      state: PassengerLocationState.fresh,
      position: _fix,
    ));
    api.payload['tripId'] = 8;
    await expectLater(
      trips.latestLocation('passenger', 7),
      throwsFormatException,
    );
    api.payload['tripId'] = 7;
    api.payload['position'] = {
      'latitude': 120,
      'longitude': 13.405,
      'capturedAt': '2027-01-15T08:30:00Z',
    };
    await expectLater(
      trips.latestLocation('passenger', 7),
      throwsFormatException,
    );
    api.payload['locationState'] = 'TRIP_ENDED';
    api.payload['position'] = null;
    expect(await trips.latestLocation('passenger', 7), _ended);
  });

  testWidgets('waiting, live, stale and ended states follow the server', (
    tester,
  ) async {
    final replies = <PassengerLocation>[
      _awaiting,
      (state: PassengerLocationState.fresh, position: _fix),
      (state: PassengerLocationState.stale, position: _fix),
      _ended,
    ].iterator;
    var reads = 0;
    await _open(tester, () async {
      reads++;
      expect(replies.moveNext(), isTrue);
      return replies.current;
    });

    expect(
      find.text('Waiting for the driver to share a location.'),
      findsOneWidget,
    );
    expect(find.byType(FlutterMap), findsNothing);

    await tester.pump(const Duration(seconds: 5));
    await tester.pumpAndSettle();
    expect(find.text('Live bus location'), findsOneWidget);
    final map = tester.widget<FlutterMap>(find.byType(FlutterMap));
    final markerLayer = map.children.whereType<MarkerLayer>().single;
    expect(markerLayer.markers.single.point, const LatLng(52.52, 13.405));
    await tester.tap(find.text('Center on bus'));
    await tester.pumpAndSettle();
    expect(map.mapController!.camera.center, const LatLng(52.52, 13.405));

    await tester.pump(const Duration(seconds: 5));
    expect(
      find.text('Showing the last known location. Waiting for an update.'),
      findsOneWidget,
    );
    expect(find.byType(FlutterMap), findsOneWidget);

    await tester.pump(const Duration(seconds: 5));
    expect(find.text('This trip has ended.'), findsOneWidget);
    expect(find.byType(FlutterMap), findsNothing);
    await tester.pump(const Duration(seconds: 30));
    expect(reads, 4);
  });

  testWidgets('backgrounding suppresses late replies and reads resume once', (
    tester,
  ) async {
    final pending = Completer<PassengerLocation>();
    var reads = 0;
    await _open(
      tester,
      () async => ++reads == 1 ? pending.future : _awaiting,
      settle: false,
    );
    await tester.pump(const Duration(seconds: 10));
    expect(reads, 1);

    await _transition(tester, AppLifecycleState.paused);
    await tester.pump(const Duration(seconds: 20));
    await _transition(tester, AppLifecycleState.resumed);
    expect(reads, 1);
    pending.complete(_ended);
    await tester.pumpAndSettle();
    expect(reads, 2);
    expect(
      find.text('Waiting for the driver to share a location.'),
      findsOneWidget,
    );
    await tester.pump(const Duration(seconds: 5));
    expect(reads, 3);

    await tester.pageBack();
    await tester.pumpAndSettle();
    await tester.pump(const Duration(seconds: 20));
    expect(reads, 3);
  });

  testWidgets('offline retries back off and expiry stops reads', (
    tester,
  ) async {
    var reads = 0;
    var expirations = 0;
    await _open(tester, () async {
      reads++;
      if (reads <= 2) throw const ApiRequestFailed(503);
      throw const ApiRequestFailed(401);
    }, onSessionExpired: () => expirations++);

    expect(
      find.text('Could not refresh the bus location. Retrying…'),
      findsOneWidget,
    );
    await tester.pump(const Duration(seconds: 9));
    expect(reads, 1);
    await tester.pump(const Duration(seconds: 1));
    expect(reads, 2);
    await tester.pump(const Duration(seconds: 19));
    expect(reads, 2);
    await tester.tap(find.text('Try again'));
    await tester.pump();
    expect(expirations, 1);
    await tester.pump(const Duration(seconds: 30));
    expect(reads, 3);
  });
}

Future<void> _open(
  WidgetTester tester,
  Future<PassengerLocation> Function() read, {
  bool settle = true,
  VoidCallback? onSessionExpired,
}) async {
  tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
  await tester.pumpWidget(
    MaterialApp(
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: Builder(
        builder: (context) => Scaffold(
          body: TextButton(
            onPressed: () => Navigator.of(context).push(
              MaterialPageRoute<void>(
                builder: (_) => PassengerLiveMapScreen(
                  trip: _trip,
                  loadLocation: read,
                  onSessionExpired:
                      onSessionExpired ??
                      () => fail('Unexpected expired session'),
                  tileProvider: _TestTiles(),
                ),
              ),
            ),
            child: const Text('Open trip'),
          ),
        ),
      ),
    ),
  );
  await tester.tap(find.text('Open trip'));
  if (settle) {
    await tester.pumpAndSettle();
  } else {
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 400));
  }
}

Future<void> _transition(WidgetTester tester, AppLifecycleState state) =>
    tester.binding.defaultBinaryMessenger.handlePlatformMessage(
      SystemChannels.lifecycle.name,
      const StringCodec().encodeMessage(state.toString()),
      (_) {},
    );

class _TestTiles extends TileProvider {
  // A transparent 1×1 PNG keeps map widget tests independent of the tile service.
  final _tile = MemoryImage(
    base64Decode(
      'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAACklEQVR4nGNgAAIAAAUAAen63NgAAAAASUVORK5CYII=',
    ),
  );

  @override
  ImageProvider getImage(TileCoordinates coordinates, TileLayer options) =>
      _tile;
}

class _Api extends MobileApi {
  _Api() : super(Uri());

  final payload = <String, dynamic>{
    'tripId': 7,
    'locationState': 'FRESH',
    'position': {
      'latitude': 52.52,
      'longitude': 13.405,
      'capturedAt': '2027-01-15T08:30:00Z',
    },
  };

  @override
  Future<Map<String, dynamic>> request(
    String token,
    String method,
    String path, {
    Map<String, String>? query,
    Map<String, Object>? body,
  }) async {
    expect(token, 'passenger');
    expect(method, 'GET');
    expect(path, '/api/v1/passenger/trips/7/locations/latest');
    return payload;
  }
}
