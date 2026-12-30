import 'package:material_ui/material_ui.dart';

import '../l10n/app_localizations.dart';
import '../trips/paged_trips_screen.dart';
import 'assignments_api.dart';
import 'trip_detail_sections.dart';

class AssignmentsScreen extends StatelessWidget {
  const AssignmentsScreen({
    super.key,
    required this.loadPage,
    required this.onSignOut,
    required this.onOpenPreferences,
    required this.onOpenAssignment,
  });

  final Future<AssignmentPage> Function(int) loadPage;
  final VoidCallback onSignOut;
  final void Function(BuildContext) onOpenPreferences;
  final Future<void> Function(BuildContext, Assignment) onOpenAssignment;

  @override
  Widget build(BuildContext context) {
    final labels = AppLocalizations.of(context)!;
    return PagedTripsScreen<Assignment>(
      title: labels.assignments,
      refreshLabel: labels.refreshAssignments,
      loadFailed: labels.loadFailed,
      noAccess: labels.noAccess,
      emptyMessage: labels.empty,
      loadPage: loadPage,
      onSignOut: onSignOut,
      onOpenPreferences: onOpenPreferences,
      onOpenTrip: onOpenAssignment,
      refreshAfterOpen: true,
      buildTrip: (context, row, open) =>
          _AssignmentCard(key: ValueKey(row.id), assignment: row, onTap: open),
    );
  }
}

class _AssignmentCard extends StatelessWidget {
  const _AssignmentCard({super.key, required this.assignment, this.onTap});

  final Assignment assignment;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final labels = AppLocalizations.of(context)!;
    final active = assignment.status == AssignmentStatus.inProgress;
    return Card(
      margin: const EdgeInsets.only(bottom: 12),
      elevation: 0,
      color: active ? colors.primaryContainer : colors.surfaceContainerLow,
      shape: active
          ? RoundedRectangleBorder(
              borderRadius: BorderRadius.circular(12),
              side: BorderSide(color: colors.primary),
            )
          : null,
      clipBehavior: Clip.antiAlias,
      child: Semantics(
        button: true,
        enabled: onTap != null,
        child: InkWell(
          onTap: onTap,
          child: Padding(
            padding: const EdgeInsets.all(16),
            child: Row(
              children: [
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      _AssignmentStatusBadge(status: assignment.status),
                      const SizedBox(height: 8),
                      TripAssignmentHeading(assignment: assignment),
                      if (active) ...[
                        const SizedBox(height: 12),
                        Text(
                          labels.resumeTrip,
                          style: theme.textTheme.labelLarge?.copyWith(
                            color: colors.onPrimaryContainer,
                          ),
                        ),
                      ],
                    ],
                  ),
                ),
                const SizedBox(width: 12),
                ExcludeSemantics(
                  child: Icon(
                    Icons.arrow_forward_ios,
                    size: 18,
                    color: colors.onSurfaceVariant,
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

class _AssignmentStatusBadge extends StatelessWidget {
  const _AssignmentStatusBadge({required this.status});

  final AssignmentStatus? status;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final labels = AppLocalizations.of(context)!;
    final (label, icon, background, foreground) = switch (status) {
      AssignmentStatus.inProgress => (
        labels.tripInProgress,
        Icons.play_circle_outline,
        colors.primary,
        colors.onPrimary,
      ),
      AssignmentStatus.readyToStart => (
        labels.assignmentReady,
        Icons.flag_outlined,
        colors.tertiaryContainer,
        colors.onTertiaryContainer,
      ),
      AssignmentStatus.upcoming => (
        labels.assignmentUpcoming,
        Icons.schedule,
        colors.surfaceContainerHighest,
        colors.onSurfaceVariant,
      ),
      AssignmentStatus.completed => (
        labels.tripCompleted,
        Icons.check_circle_outline,
        colors.secondaryContainer,
        colors.onSecondaryContainer,
      ),
      AssignmentStatus.missed => (
        labels.assignmentMissed,
        Icons.history,
        colors.errorContainer,
        colors.onErrorContainer,
      ),
      AssignmentStatus.cancelled => (
        labels.tripCancelled,
        Icons.cancel_outlined,
        colors.surfaceContainerHighest,
        colors.onSurfaceVariant,
      ),
      null => (
        labels.tripNotStarted,
        Icons.event_outlined,
        colors.surfaceContainerHighest,
        colors.onSurfaceVariant,
      ),
    };

    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
      decoration: BoxDecoration(
        color: background,
        borderRadius: BorderRadius.circular(8),
      ),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          ExcludeSemantics(child: Icon(icon, size: 16, color: foreground)),
          const SizedBox(width: 6),
          Flexible(
            child: Text(
              label,
              style: theme.textTheme.labelLarge?.copyWith(color: foreground),
            ),
          ),
        ],
      ),
    );
  }
}
