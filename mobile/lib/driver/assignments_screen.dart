import 'package:material_ui/material_ui.dart';

import '../l10n/app_localizations.dart';
import 'assignments_api.dart';
import 'trip_detail_sections.dart';

class AssignmentsScreen extends StatefulWidget {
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
  State<AssignmentsScreen> createState() => _AssignmentsScreenState();
}

enum _Problem { loadFailed, forbidden }

class _AssignmentsScreenState extends State<AssignmentsScreen> {
  bool _busy = false;
  bool _hasMore = false;
  int _nextPage = 0;
  int _requestedPage = 0;
  _Problem? _problem;
  final _rows = <Assignment>[];

  @override
  void initState() {
    super.initState();
    _load(0);
  }

  Future<void> _refresh() => _load(0);

  Future<void> _load(int pageIndex) async {
    if (_busy) return;
    setState(() {
      _busy = true;
      _requestedPage = pageIndex;
      _problem = null;
    });
    try {
      final page = await widget.loadPage(pageIndex);
      if (!mounted) return;
      setState(() {
        if (pageIndex == 0) _rows.clear();
        _rows.addAll(page.rows);
        _nextPage = pageIndex + 1;
        _hasMore = page.hasMore;
      });
    } on AssignmentRequestFailed catch (error) {
      if (!mounted) return;
      if (error.status == 401) {
        widget.onSignOut();
      } else {
        setState(
          () => _problem = error.status == 403
              ? _Problem.forbidden
              : _Problem.loadFailed,
        );
      }
    } on Exception {
      if (mounted) setState(() => _problem = _Problem.loadFailed);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final labels = AppLocalizations.of(context)!;
    final colors = Theme.of(context).colorScheme;
    final message = switch (_problem) {
      _Problem.loadFailed => labels.loadFailed,
      _Problem.forbidden => labels.noAccess,
      null => null,
    };
    return Scaffold(
      appBar: AppBar(
        title: Text(labels.assignments),
        actions: [
          IconButton(
            tooltip: labels.refreshAssignments,
            onPressed: _busy ? null : _refresh,
            icon: const Icon(Icons.refresh),
          ),
          IconButton(
            tooltip: labels.preferences,
            onPressed: () => widget.onOpenPreferences(context),
            icon: const Icon(Icons.settings),
          ),
          IconButton(
            tooltip: labels.signOut,
            onPressed: _busy ? null : widget.onSignOut,
            icon: const Icon(Icons.logout),
          ),
        ],
      ),
      body: RefreshIndicator(
        onRefresh: _refresh,
        semanticsLabel: labels.refreshAssignments,
        child: ListView(
          physics: const AlwaysScrollableScrollPhysics(),
          padding: const EdgeInsets.all(16),
          children: [
            if (_busy) ...[
              const LinearProgressIndicator(),
              const SizedBox(height: 12),
            ],
            if (message != null)
              Semantics(
                liveRegion: true,
                child: _AssignmentsNotice(
                  icon: Icons.error_outline,
                  message: message,
                  background: colors.errorContainer,
                  foreground: colors.onErrorContainer,
                ),
              ),
            for (final row in _rows)
              _AssignmentCard(
                key: ValueKey(row.id),
                assignment: row,
                onTap: _busy
                    ? null
                    : () => widget.onOpenAssignment(context, row.id),
              ),
            if (!_busy && _problem == null && _rows.isEmpty)
              _AssignmentsNotice(
                icon: Icons.event_available_outlined,
                message: labels.empty,
                background: colors.surfaceContainerLow,
                foreground: colors.onSurface,
              ),
            if (_problem == _Problem.loadFailed ||
                (_problem == null && _hasMore))
              OutlinedButton(
                onPressed: _busy
                    ? null
                    : () =>
                          _load(_problem == null ? _nextPage : _requestedPage),
                child: Text(_problem == null ? labels.more : labels.retry),
              ),
          ],
        ),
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

class _AssignmentsNotice extends StatelessWidget {
  const _AssignmentsNotice({
    required this.icon,
    required this.message,
    required this.background,
    required this.foreground,
  });

  final IconData icon;
  final String message;
  final Color background;
  final Color foreground;

  @override
  Widget build(BuildContext context) => Card(
    margin: const EdgeInsets.only(bottom: 12),
    elevation: 0,
    color: background,
    child: Padding(
      padding: const EdgeInsets.all(16),
      child: Row(
        children: [
          Icon(icon, color: foreground),
          const SizedBox(width: 12),
          Expanded(
            child: Text(message, style: TextStyle(color: foreground)),
          ),
        ],
      ),
    ),
  );
}
