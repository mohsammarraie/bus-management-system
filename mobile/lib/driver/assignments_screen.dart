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
  final void Function(BuildContext, int) onOpenAssignment;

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
      buildTrip: (context, row, busy) => _AssignmentCard(
        key: ValueKey(row.id),
        assignment: row,
        onTap: busy ? null : () => onOpenAssignment(context, row.id),
      ),
    );
  }
}

class _AssignmentCard extends StatelessWidget {
  const _AssignmentCard({super.key, required this.assignment, this.onTap});

  final Assignment assignment;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Card(
      margin: const EdgeInsets.only(bottom: 12),
      elevation: 0,
      color: colors.surfaceContainerLow,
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
                Expanded(child: TripAssignmentHeading(assignment: assignment)),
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
