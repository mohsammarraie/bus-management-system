import 'package:material_ui/material_ui.dart';

import '../l10n/app_localizations.dart';
import 'assignments_api.dart';

class AssignmentDetailScreen extends StatefulWidget {
  const AssignmentDetailScreen({
    super.key,
    required this.loadDetails,
    required this.startTrip,
    required this.readTrip,
    required this.completeTrip,
    required this.onSessionExpired,
  });

  final Future<AssignmentDetails> Function() loadDetails;
  final Future<Trip> Function() startTrip;
  final Future<Trip> Function(int) readTrip;
  final Future<Trip> Function(int) completeTrip;
  final VoidCallback onSessionExpired;

  @override
  State<AssignmentDetailScreen> createState() => _AssignmentDetailScreenState();
}

class _AssignmentDetailScreenState extends State<AssignmentDetailScreen> {
  AssignmentDetails? _details;
  Trip? _trip;
  bool _busy = false;
  bool _openedTrip = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() => _run(() async {
    final details = await widget.loadDetails();
    if (!mounted) return;
    setState(() {
      _details = details;
      _trip = details.trip;
      _openedTrip = false;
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
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await action();
    } on AssignmentRequestFailed catch (error) {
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
    final status = switch (trip?.status) {
      TripStatus.inProgress => labels.tripInProgress,
      TripStatus.completed => labels.tripCompleted,
      TripStatus.cancelled => labels.tripCancelled,
      null => labels.tripNotStarted,
    };
    return Scaffold(
      appBar: AppBar(title: Text(labels.tripDetails)),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          if (_busy) const LinearProgressIndicator(),
          if (error != null) ...[
            Semantics(
              liveRegion: true,
              child: Text(_errorMessage(labels, error)),
            ),
            OutlinedButton(
              onPressed: _busy ? null : _load,
              child: Text(labels.refreshTrip),
            ),
          ],
          if (details != null) ...[
            ListTile(
              title: Text(
                details.assignment.route,
                textDirection: TextDirection.ltr,
              ),
              subtitle: Text(
                details.assignment.bus,
                textDirection: TextDirection.ltr,
              ),
              trailing: Text(
                MaterialLocalizations.of(context)
                    .formatCompactDate(details.assignment.serviceDate),
              ),
            ),
            Semantics(liveRegion: true, child: Text(status)),
            if (error == null)
              if (trip == null)
                FilledButton(
                  onPressed: _busy ? null : () => _open(widget.startTrip),
                  child: Text(labels.startTrip),
                )
              else if (trip.status == TripStatus.inProgress)
                FilledButton(
                  onPressed: _busy
                      ? null
                      : () => _open(
                          () => _openedTrip
                              ? widget.completeTrip(trip.id)
                              : widget.readTrip(trip.id),
                        ),
                  child: Text(
                    _openedTrip ? labels.completeTrip : labels.resumeTrip,
                  ),
                ),
            Semantics(header: true, child: Text(labels.scheduledStops)),
            Text(details.timeZone, textDirection: TextDirection.ltr),
            for (final stop in details.stops)
              ListTile(
                title: Text(
                  stop.names[Localizations.localeOf(context).languageCode]
                          as String? ??
                      stop.names['en'] as String,
                ),
                subtitle: Text(
                  stop.dayOffset == 0
                      ? stop.time
                      : labels.overnightStop(stop.time),
                ),
              ),
          ],
        ],
      ),
    );
  }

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
