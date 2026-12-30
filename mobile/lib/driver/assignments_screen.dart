import 'package:material_ui/material_ui.dart';

import '../l10n/app_localizations.dart';
import 'assignments_api.dart';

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
  _Problem? _problem;
  final _rows = <Assignment>[];

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() {
      _busy = true;
      _problem = null;
    });
    try {
      final page = await widget.loadPage(_nextPage);
      if (!mounted) return;
      setState(() {
        _rows.addAll(page.rows);
        _nextPage++;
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
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          if (_busy) const LinearProgressIndicator(),
          if (message != null)
            Semantics(liveRegion: true, child: Text(message)),
          for (final row in _rows)
            ListTile(
              onTap: _busy
                  ? null
                  : () => widget.onOpenAssignment(context, row.id),
              title: Text(row.route, textDirection: TextDirection.ltr),
              subtitle: Text(row.bus, textDirection: TextDirection.ltr),
              trailing: Text(
                MaterialLocalizations.of(context)
                    .formatCompactDate(row.serviceDate),
              ),
            ),
          if (!_busy && _problem == null && _rows.isEmpty) Text(labels.empty),
          if (_problem == _Problem.loadFailed || (_problem == null && _hasMore))
            OutlinedButton(
              onPressed: _busy ? null : _load,
              child: Text(_problem == null ? labels.more : labels.retry),
            ),
        ],
      ),
    );
  }
}
