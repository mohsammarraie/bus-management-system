import 'dart:async';

import 'package:flutter_map/flutter_map.dart';
import 'package:material_ui/material_ui.dart';

import '../api/mobile_api.dart';
import '../l10n/app_localizations.dart';
import 'passenger_position_map.dart';
import 'passenger_trips_api.dart';

class PassengerLiveMapScreen extends StatefulWidget {
  const PassengerLiveMapScreen({
    super.key,
    required this.trip,
    required this.loadLocation,
    required this.onSessionExpired,
    this.tileProvider,
  });

  final PassengerTrip trip;
  final Future<PassengerLocation> Function() loadLocation;
  final VoidCallback onSessionExpired;
  final TileProvider? tileProvider;

  @override
  State<PassengerLiveMapScreen> createState() => _PassengerLiveMapScreenState();
}

enum _Problem { offline, forbidden, unavailable }

class _PassengerLiveMapScreenState extends State<PassengerLiveMapScreen> {
  late final AppLifecycleListener _lifecycle;
  Timer? _timer;
  PassengerLocation? _location;
  _Problem? _problem;
  bool _active = false;
  bool _closed = false;
  bool _loading = false;
  bool _rechecking = false;
  int _generation = 0;
  int _failures = 0;

  bool get _terminal =>
      _location?.state == PassengerLocationState.tripEnded ||
      _problem == _Problem.forbidden ||
      _problem == _Problem.unavailable;

  @override
  void initState() {
    super.initState();
    _lifecycle = AppLifecycleListener(onStateChange: _lifecycleChanged);
    final lifecycle = WidgetsBinding.instance.lifecycleState;
    _active = lifecycle == null || lifecycle == AppLifecycleState.resumed;
    unawaited(_poll());
  }

  void _lifecycleChanged(AppLifecycleState state) {
    final active = state == AppLifecycleState.resumed;
    if (_closed || _terminal || _active == active) return;
    _active = active;
    if (_active) {
      setState(() => _rechecking = true);
      unawaited(_poll());
    } else {
      _stopPolling();
    }
  }

  void _stopPolling() {
    _timer?.cancel();
    _generation++;
  }

  Future<void> _poll() async {
    if (!_active || _closed || _terminal || _loading) return;
    _timer?.cancel();
    final generation = _generation;
    setState(() => _loading = true);
    try {
      final result = await widget.loadLocation();
      if (_closed || generation != _generation) return;
      setState(() {
        _location = result;
        _problem = null;
        _failures = 0;
        _rechecking = false;
      });
    } on ApiRequestFailed catch (error) {
      if (_closed || generation != _generation) return;
      switch (error.status) {
        case 401:
          _close();
          widget.onSessionExpired();
        case 403:
        case 404:
          setState(() {
            _location = null;
            _problem = error.status == 403
                ? _Problem.forbidden
                : _Problem.unavailable;
            _rechecking = false;
          });
        default:
          _showOffline();
      }
    } on Exception {
      if (!_closed && generation == _generation) _showOffline();
    } finally {
      if (!_closed) {
        setState(() => _loading = false);
        if (_active && !_terminal) {
          if (generation != _generation) {
            // Resume after the previous request settles without overlapping reads.
            unawaited(_poll());
          } else {
            final delay = switch (_failures) {
              0 => 5,
              1 => 10,
              2 => 20,
              _ => 30,
            };
            _timer = Timer(Duration(seconds: delay), _poll);
          }
        }
      }
    }
  }

  void _showOffline() {
    setState(() {
      _problem = _Problem.offline;
      _failures++;
      _rechecking = false;
    });
  }

  void _close() {
    _closed = true;
    _stopPolling();
  }

  @override
  void dispose() {
    _close();
    _lifecycle.dispose();
    super.dispose();
  }

  String _status(AppLocalizations labels) {
    if (_rechecking) return labels.checkingBusLocation;
    return switch (_problem) {
      _Problem.offline => labels.busLocationOffline,
      _Problem.forbidden => labels.passengerTripsNoAccess,
      _Problem.unavailable => labels.busLocationUnavailable,
      null => switch (_location?.state) {
        PassengerLocationState.awaitingPosition => labels.awaitingBusLocation,
        PassengerLocationState.fresh => labels.liveBusLocation,
        PassengerLocationState.stale => labels.staleBusLocation,
        PassengerLocationState.tripEnded => labels.busTripEnded,
        null => labels.checkingBusLocation,
      },
    };
  }

  @override
  Widget build(BuildContext context) {
    final labels = AppLocalizations.of(context)!;
    final trip = widget.trip;
    final language = Localizations.localeOf(context).languageCode;
    final position = _location?.position;
    final live =
        _location?.state == PassengerLocationState.fresh &&
        _problem == null &&
        !_rechecking;
    final localizations = MaterialLocalizations.of(context);
    return PopScope<void>(
      onPopInvokedWithResult: (didPop, _) {
        if (didPop) _close();
      },
      child: Scaffold(
        appBar: AppBar(title: Text(labels.viewBusLocation)),
        body: SafeArea(
          child: ListView(
            padding: const EdgeInsets.all(16),
            children: [
              Semantics(
                header: true,
                child: Text(
                  trip.destination[language] ??
                      trip.destination['en'] ??
                      trip.route,
                  style: Theme.of(context).textTheme.headlineSmall,
                ),
              ),
              Text(
                '${trip.route} · ${trip.bus}',
                textDirection: TextDirection.ltr,
              ),
              const SizedBox(height: 16),
              Semantics(
                liveRegion: true,
                child: Text(
                  _status(labels),
                  style: Theme.of(context).textTheme.titleMedium,
                ),
              ),
              if (position == null && _loading && _problem == null)
                const LinearProgressIndicator(),
              if (position != null) ...[
                Text(
                  labels.lastBusPosition(
                    localizations.formatTimeOfDay(
                      TimeOfDay.fromDateTime(position.capturedAt.toLocal()),
                      alwaysUse24HourFormat: MediaQuery.alwaysUse24HourFormatOf(
                        context,
                      ),
                    ),
                  ),
                ),
                const SizedBox(height: 16),
                PassengerPositionMap(
                  position: position,
                  live: live,
                  tileProvider: widget.tileProvider,
                ),
              ],
              if (_problem == _Problem.offline)
                Align(
                  alignment: AlignmentDirectional.centerStart,
                  child: TextButton.icon(
                    onPressed: _loading ? null : _poll,
                    icon: const Icon(Icons.refresh),
                    label: Text(labels.retry),
                  ),
                ),
            ],
          ),
        ),
      ),
    );
  }
}
