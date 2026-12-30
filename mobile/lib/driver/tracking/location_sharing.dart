import 'dart:async';
import 'dart:io';

import 'package:flutter/foundation.dart';

import '../assignments_api.dart';
import 'driver_location.dart';
import 'location_source.dart';

enum SharingStatus {
  off,
  paused,
  requesting,
  awaitingFix,
  sharing,
  stale,
  offline,
  serviceOff,
  denied,
  deniedForever,
  unavailable,
  tripUnavailable,
}

class LocationSharing extends ChangeNotifier {
  LocationSharing({
    required this.source,
    required this.publish,
    required this.onSessionExpired,
    this.now = DateTime.now,
  });

  final LocationSource source;
  final Future<void> Function(DriverLocation) publish;
  final VoidCallback onSessionExpired;
  final DateTime Function() now;

  static const _uploadInterval = Duration(milliseconds: 5200);
  static const _staleAfter = Duration(seconds: 30);
  final _sinceUpload = Stopwatch();
  StreamSubscription<DriverLocation>? _subscription;
  Timer? _staleTimer;
  Object? _run;
  DateTime? _lastAttempt;
  DateTime? _lastSentAt;
  bool _uploading = false;
  bool _visible = true;

  SharingStatus _status = SharingStatus.off;
  SharingStatus get status => _status;
  DateTime? get lastSentAt => _lastSentAt;
  bool get enabled => _run != null;

  Future<void> start() async {
    if (enabled || !_visible) return;
    final run = Object();
    _run = run;
    _update(SharingStatus.requesting);
    try {
      final access = await source.requestAccess();
      if (_run != run) return;
      if (access != LocationAccess.granted) {
        stop(switch (access) {
          LocationAccess.serviceOff => SharingStatus.serviceOff,
          LocationAccess.deniedForever => SharingStatus.deniedForever,
          _ => SharingStatus.denied,
        });
        return;
      }
      _update(SharingStatus.awaitingFix);
      _watchForStaleFix();
      _subscription = source.positions().listen(
        (location) => unawaited(_onLocation(run, location)),
        onError: (Object _) {
          if (_run == run) stop(SharingStatus.unavailable);
        },
        onDone: () {
          if (_run == run) stop(SharingStatus.unavailable);
        },
      );
    } on Exception {
      if (_run == run) stop(SharingStatus.unavailable);
    }
  }

  void setVisible(bool visible) => _visible = visible;

  Future<void> _onLocation(Object run, DriverLocation location) async {
    if (_run != run ||
        !_visible ||
        _uploading ||
        (_sinceUpload.isRunning && _sinceUpload.elapsed < _uploadInterval) ||
        !location.isUsable(now()) ||
        (_lastAttempt != null && !location.capturedAt.isAfter(_lastAttempt!))) {
      return;
    }

    _uploading = true;
    _lastAttempt = location.capturedAt;
    try {
      await publish(location);
      if (_run == run) {
        _lastSentAt = now();
        _update(SharingStatus.sharing);
        _watchForStaleFix(location.capturedAt);
      }
    } on AssignmentRequestFailed catch (error) {
      if (_run != run) return;
      if (error.status == 401) {
        stop();
        onSessionExpired();
      } else if (error.status == 403 ||
          error.status == 404 ||
          error.code == 'LOCATION_TRIP_ENDED') {
        stop(SharingStatus.tripUnavailable);
      } else if (error.status >= 500) {
        _update(SharingStatus.offline);
      } else if (error.status != 429) {
        _update(SharingStatus.awaitingFix);
        _watchForStaleFix();
      }
    } on IOException {
      if (_run == run) _update(SharingStatus.offline);
    } on TimeoutException {
      if (_run == run) _update(SharingStatus.offline);
    } on Exception {
      if (_run == run) stop(SharingStatus.unavailable);
    } finally {
      _uploading = false;
      // Measure from receipt of the response, which is after server acceptance.
      _sinceUpload
        ..reset()
        ..start();
    }
  }

  void _watchForStaleFix([DateTime? capturedAt]) {
    _staleTimer?.cancel();
    final remaining = capturedAt == null
        ? _staleAfter
        : _staleAfter - now().difference(capturedAt);
    _staleTimer = Timer(remaining, () {
      if (_status != SharingStatus.offline) _update(SharingStatus.stale);
    });
  }

  void stop([SharingStatus status = SharingStatus.off]) {
    _clear();
    _update(status);
  }

  void _clear() {
    _run = null;
    _lastSentAt = null;
    _staleTimer?.cancel();
    unawaited(_subscription?.cancel());
    _subscription = null;
  }

  void _update(SharingStatus status) {
    _status = status;
    notifyListeners();
  }

  @override
  void dispose() {
    _clear();
    super.dispose();
  }
}
