import 'package:material_ui/material_ui.dart';

import '../l10n/app_localizations.dart';
import 'assignments_api.dart';
import 'tracking/location_sharing.dart';

class TripSummary extends StatelessWidget {
  const TripSummary({
    super.key,
    required this.assignment,
    required this.status,
  });

  final Assignment assignment;
  final TripStatus? status;

  @override
  Widget build(BuildContext context) {
    final labels = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final (label, icon, background, foreground) = switch (status) {
      TripStatus.inProgress => (
        labels.tripInProgress,
        Icons.directions_bus,
        colors.primaryContainer,
        colors.onPrimaryContainer,
      ),
      TripStatus.completed => (
        labels.tripCompleted,
        Icons.check_circle_outline,
        colors.tertiaryContainer,
        colors.onTertiaryContainer,
      ),
      TripStatus.cancelled => (
        labels.tripCancelled,
        Icons.cancel_outlined,
        colors.errorContainer,
        colors.onErrorContainer,
      ),
      null => (
        labels.tripNotStarted,
        Icons.schedule,
        colors.secondaryContainer,
        colors.onSecondaryContainer,
      ),
    };
    return _DetailCard(
      children: [
        Semantics(
          header: true,
          child: TripAssignmentHeading(assignment: assignment, prominent: true),
        ),
        const SizedBox(height: 12),
        Semantics(
          liveRegion: true,
          child: DecoratedBox(
            decoration: BoxDecoration(
              color: background,
              borderRadius: BorderRadius.circular(12),
            ),
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
              child: _IconLabel(
                icon: icon,
                color: foreground,
                child: Text(
                  label,
                  style: theme.textTheme.labelLarge?.copyWith(
                    color: foreground,
                  ),
                ),
              ),
            ),
          ),
        ),
      ],
    );
  }
}

class TripAssignmentHeading extends StatelessWidget {
  const TripAssignmentHeading({
    super.key,
    required this.assignment,
    this.prominent = false,
  });

  final Assignment assignment;
  final bool prominent;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          assignment.route,
          textDirection: TextDirection.ltr,
          style: prominent
              ? theme.textTheme.headlineSmall
              : theme.textTheme.titleMedium,
        ),
        const SizedBox(height: 8),
        _IconLabel(
          icon: Icons.directions_bus_outlined,
          child: Text(assignment.bus, textDirection: TextDirection.ltr),
        ),
        const SizedBox(height: 4),
        _IconLabel(
          icon: Icons.calendar_today_outlined,
          child: Text(
            MaterialLocalizations.of(context)
                .formatFullDate(assignment.serviceDate),
          ),
        ),
      ],
    );
  }
}

class TripProblem extends StatelessWidget {
  const TripProblem({
    super.key,
    required this.title,
    required this.message,
    required this.onReload,
  });

  final String title;
  final String message;
  final VoidCallback? onReload;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    return _DetailCard(
      color: colors.errorContainer,
      children: [
        Semantics(
          liveRegion: true,
          child: _IconLabel(
            icon: Icons.error_outline,
            color: colors.onErrorContainer,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  title,
                  style: theme.textTheme.titleMedium?.copyWith(
                    color: colors.onErrorContainer,
                  ),
                ),
                const SizedBox(height: 4),
                Text(message, style: TextStyle(color: colors.onErrorContainer)),
              ],
            ),
          ),
        ),
        const SizedBox(height: 8),
        TextButton.icon(
          onPressed: onReload,
          style: TextButton.styleFrom(foregroundColor: colors.onErrorContainer),
          icon: const Icon(Icons.refresh),
          label: Text(AppLocalizations.of(context)!.refreshTrip),
        ),
      ],
    );
  }
}

class TripSharingCard extends StatelessWidget {
  const TripSharingCard({
    super.key,
    required this.sharing,
    required this.message,
    required this.onToggle,
    required this.onReload,
  });

  final LocationSharing sharing;
  final String Function(SharingStatus) message;
  final VoidCallback? onToggle;
  final VoidCallback? onReload;

  @override
  Widget build(BuildContext context) {
    final labels = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final localizations = MaterialLocalizations.of(context);
    final colors = theme.colorScheme;

    return ListenableBuilder(
      listenable: sharing,
      builder: (context, _) {
        final status = sharing.status;
        final lastSent = sharing.lastSentAt;
        final (icon, background, foreground) = switch (status) {
          SharingStatus.sharing => (
            Icons.my_location,
            colors.primaryContainer,
            colors.onPrimaryContainer,
          ),
          SharingStatus.stale ||
          SharingStatus.offline ||
          SharingStatus.paused => (
            Icons.pause_circle_outline,
            colors.secondaryContainer,
            colors.onSecondaryContainer,
          ),
          SharingStatus.denied ||
          SharingStatus.deniedForever ||
          SharingStatus.serviceOff ||
          SharingStatus.unavailable ||
          SharingStatus.tripUnavailable => (
            Icons.location_disabled,
            colors.errorContainer,
            colors.onErrorContainer,
          ),
          _ => (
            Icons.location_on_outlined,
            colors.surfaceContainerHigh,
            colors.onSurface,
          ),
        };
        return _DetailCard(
          children: [
            Semantics(
              header: true,
              child: Text(
                labels.locationSharing,
                style: theme.textTheme.titleMedium,
              ),
            ),
            const SizedBox(height: 12),
            Semantics(
              liveRegion: true,
              child: DecoratedBox(
                decoration: BoxDecoration(
                  color: background,
                  borderRadius: BorderRadius.circular(12),
                ),
                child: Padding(
                  padding: const EdgeInsets.all(12),
                  child: _IconLabel(
                    icon: icon,
                    color: foreground,
                    child: Text(
                      message(status),
                      style: TextStyle(color: foreground),
                    ),
                  ),
                ),
              ),
            ),
            if (lastSent != null) ...[
              const SizedBox(height: 8),
              Text(
                labels.lastLocationSent(
                  localizations.formatTimeOfDay(
                    TimeOfDay.fromDateTime(lastSent.toLocal()),
                    alwaysUse24HourFormat: MediaQuery.alwaysUse24HourFormatOf(
                      context,
                    ),
                  ),
                ),
                style: theme.textTheme.bodySmall?.copyWith(
                  color: colors.onSurfaceVariant,
                ),
              ),
            ],
            const SizedBox(height: 8),
            if (status == SharingStatus.tripUnavailable)
              OutlinedButton.icon(
                onPressed: onReload,
                icon: const Icon(Icons.refresh),
                label: Text(labels.refreshTrip),
              )
            else
              OutlinedButton.icon(
                onPressed: onToggle,
                icon: Icon(
                  sharing.enabled
                      ? Icons.stop_circle_outlined
                      : Icons.my_location,
                ),
                label: Text(
                  sharing.enabled ? labels.stopSharing : labels.shareLocation,
                ),
              ),
          ],
        );
      },
    );
  }
}

class TripTimetable extends StatelessWidget {
  const TripTimetable({super.key, required this.details});

  final AssignmentDetails details;

  @override
  Widget build(BuildContext context) {
    final labels = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final locale = Localizations.localeOf(context).languageCode;
    return _DetailCard(
      children: [
        Semantics(
          header: true,
          child: Text(
            labels.scheduledStops,
            style: theme.textTheme.titleMedium,
          ),
        ),
        Text(
          details.timeZone,
          textDirection: TextDirection.ltr,
          style: theme.textTheme.bodySmall?.copyWith(
            color: colors.onSurfaceVariant,
          ),
        ),
        if (details.stops.isEmpty) ...[
          const SizedBox(height: 12),
          Text(labels.noScheduledStops),
        ],
        for (final (index, stop) in details.stops.indexed) ...[
          const Divider(height: 20),
          _IconLabel(
            icon: index == 0 ? Icons.trip_origin : Icons.location_on_outlined,
            color: colors.primary,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  stop.names[locale] as String? ?? stop.names['en'] as String,
                ),
                Text(
                  stop.dayOffset == 0
                      ? stop.time
                      : labels.overnightStop(stop.time),
                  style: theme.textTheme.labelLarge?.copyWith(
                    color: colors.primary,
                  ),
                ),
              ],
            ),
          ),
        ],
      ],
    );
  }
}

class _DetailCard extends StatelessWidget {
  const _DetailCard({required this.children, this.color});

  final List<Widget> children;
  final Color? color;

  @override
  Widget build(BuildContext context) => Card(
    margin: EdgeInsets.zero,
    elevation: 0,
    color: color ?? Theme.of(context).colorScheme.surfaceContainerLow,
    child: Padding(
      padding: const EdgeInsets.all(16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: children,
      ),
    ),
  );
}

class _IconLabel extends StatelessWidget {
  const _IconLabel({required this.icon, required this.child, this.color});

  final IconData icon;
  final Widget child;
  final Color? color;

  @override
  Widget build(BuildContext context) => Row(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      Icon(icon, size: 20, color: color),
      const SizedBox(width: 8),
      Flexible(child: child),
    ],
  );
}
