import 'package:material_ui/material_ui.dart';

import '../api/mobile_api.dart';
import '../l10n/app_localizations.dart';
import 'assignments_api.dart';
import 'tracking/driver_location.dart';
import 'tracking/location_sharing.dart';
import 'tracking/location_source.dart';
import 'trip_detail_sections.dart';

class AssignmentDetailScreen extends StatefulWidget {
  const AssignmentDetailScreen({
    super.key,
    required this.loadDetails,
    required this.startTrip,
    required this.readTrip,
    required this.completeTrip,
    required this.publishLocation,
    required this.locationSource,
    required this.onSessionExpired,
    this.resumeOnOpen = false,
  });

  final Future<AssignmentDetails> Function() loadDetails;
  final Future<Trip> Function() startTrip;
  final Future<Trip> Function(int) readTrip;
  final Future<Trip> Function(int) completeTrip;
  final Future<void> Function(int, DriverLocation) publishLocation;
  final LocationSource locationSource;
  final VoidCallback onSessionExpired;
  final bool resumeOnOpen;

  @override
  State<AssignmentDetailScreen> createState() => _AssignmentDetailScreenState();
}

class _AssignmentDetailScreenState extends State<AssignmentDetailScreen> {
  AssignmentDetails? _details;
  Trip? _trip;
  bool _busy = false;
  bool _openedTrip = false;
  String? _error;
  late final LocationSharing _sharing;
  late final AppLifecycleListener _lifecycle;

  @override
  void initState() {
    super.initState();
    _sharing = LocationSharing(
      source: widget.locationSource,
      publish: (location) => widget.publishLocation(_trip!.id, location),
      onSessionExpired: widget.onSessionExpired,
    );
    _lifecycle = AppLifecycleListener(onStateChange: _onLifecycleChange);
    final state = WidgetsBinding.instance.lifecycleState;
    if (state != null) _onLifecycleChange(state);
    _load(resume: widget.resumeOnOpen);
  }

  void _onLifecycleChange(AppLifecycleState state) {
    _sharing.setVisible(state == AppLifecycleState.resumed);
    switch (state) {
      case AppLifecycleState.hidden:
      case AppLifecycleState.paused:
      case AppLifecycleState.detached:
        if (_sharing.enabled) _sharing.stop(SharingStatus.paused);
      case AppLifecycleState.resumed:
      case AppLifecycleState.inactive:
        break;
    }
  }

  @override
  void dispose() {
    _lifecycle.dispose();
    _sharing.dispose();
    super.dispose();
  }

  Future<void> _load({bool resume = false}) => _run(() async {
    final details = await widget.loadDetails();
    if (!mounted) return;
    setState(() {
      _details = details;
      _trip = details.trip;
      _openedTrip = resume && details.trip?.status == TripStatus.inProgress;
    });
  });

  Future<void> _open(Future<Trip> Function() action) => _run(() async {
    final trip = await action();
    if (!mounted) return;
    setState(() {
      _trip = trip;
      _openedTrip = true;
    });
  });

  Future<void> _run(Future<void> Function() action) async {
    if (_busy) return;
    if (_sharing.status != SharingStatus.off) _sharing.stop();
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await action();
    } on ApiRequestFailed catch (error) {
      if (!mounted) return;
      if (error.status == 401) {
        widget.onSessionExpired();
      } else {
        setState(
          () => _error = switch (error.status) {
            403 => 'FORBIDDEN',
            404 => 'NOT_FOUND',
            _ => error.code ?? 'FAILED',
          },
        );
      }
    } on Exception {
      if (mounted) setState(() => _error = 'FAILED');
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final labels = AppLocalizations.of(context)!;
    final details = _details;
    final trip = _trip;
    final error = _error;
    return Scaffold(
      appBar: AppBar(title: Text(labels.tripDetails)),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          if (_busy) ...[
            const LinearProgressIndicator(),
            const SizedBox(height: 12),
          ],
          if (details != null) ...[
            TripSummary(assignment: details.assignment, status: trip?.status),
            const SizedBox(height: 12),
          ],
          if (error != null) ...[
            TripProblem(
              title: details == null
                  ? labels.tripLoadErrorTitle
                  : labels.tripActionErrorTitle,
              message: _errorMessage(labels, error),
              onReload: _busy ? null : _load,
            ),
            const SizedBox(height: 12),
          ],
          if (details != null) ...[
            if (error == null &&
                (trip == null || trip.status == TripStatus.inProgress)) ...[
              FilledButton.icon(
                onPressed: _busy
                    ? null
                    : () {
                        if (trip == null) {
                          _open(widget.startTrip);
                        } else {
                          _open(
                            () => _openedTrip
                                ? widget.completeTrip(trip.id)
                                : widget.readTrip(trip.id),
                          );
                        }
                      },
                icon: Icon(_openedTrip ? Icons.check : Icons.play_arrow),
                label: Text(
                  trip == null
                      ? labels.startTrip
                      : _openedTrip
                      ? labels.completeTrip
                      : labels.resumeTrip,
                ),
              ),
              const SizedBox(height: 12),
            ],
            if (_openedTrip &&
                trip?.status == TripStatus.inProgress &&
                error == null) ...[
              TripSharingCard(
                sharing: _sharing,
                message: (status) => _sharingMessage(labels, status),
                onReload: _busy ? null : _load,
                onToggle: _busy ? null : _toggleSharing,
              ),
              const SizedBox(height: 12),
            ],
            TripTimetable(details: details),
          ],
        ],
      ),
    );
  }

  void _toggleSharing() {
    if (_sharing.enabled) {
      _sharing.stop();
    } else {
      _sharing.start();
    }
  }

  String _sharingMessage(AppLocalizations labels, SharingStatus status) =>
      switch (status) {
        SharingStatus.off => labels.sharingOff,
        SharingStatus.paused => labels.sharingPaused,
        SharingStatus.requesting => labels.sharingRequesting,
        SharingStatus.awaitingFix => labels.sharingWaiting,
        SharingStatus.sharing => labels.sharingActive,
        SharingStatus.stale => labels.sharingStale,
        SharingStatus.offline => labels.sharingOffline,
        SharingStatus.denied => labels.sharingDenied,
        SharingStatus.deniedForever => labels.sharingDeniedForever,
        SharingStatus.serviceOff => labels.sharingServiceOff,
        SharingStatus.unavailable => labels.sharingUnavailable,
        SharingStatus.tripUnavailable => labels.sharingTripUnavailable,
      };

  String _errorMessage(AppLocalizations labels, String error) =>
      switch (error) {
        'FORBIDDEN' => labels.noAccess,
        'NOT_FOUND' => labels.tripUnavailable,
        'TRIP_OUTSIDE_START_WINDOW' => labels.tripOutsideWindow,
        'ACTIVE_TRIP_CONFLICT' => labels.activeTripConflict,
        'TRIP_STATE_CONFLICT' => labels.tripStateChanged,
        'SCHEDULE_INACTIVE' ||
        'ROUTE_INACTIVE' ||
        'BUS_INACTIVE' => labels.tripInactive,
        _ => labels.tripRequestFailed,
      };
}
