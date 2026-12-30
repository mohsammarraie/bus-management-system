import 'package:material_ui/material_ui.dart';

import '../api/mobile_api.dart';
import '../l10n/app_localizations.dart';

typedef TripPage<T> = ({List<T> rows, bool hasMore});

class PagedTripsScreen<T> extends StatefulWidget {
  const PagedTripsScreen({
    super.key,
    required this.title,
    required this.refreshLabel,
    required this.loadFailed,
    required this.noAccess,
    required this.emptyMessage,
    required this.loadPage,
    required this.onSignOut,
    required this.onOpenPreferences,
    required this.buildTrip,
    required this.onOpenTrip,
    this.refreshAfterOpen = false,
  });

  final String title;
  final String refreshLabel;
  final String loadFailed;
  final String noAccess;
  final String emptyMessage;
  final Future<TripPage<T>> Function(int) loadPage;
  final VoidCallback onSignOut;
  final void Function(BuildContext) onOpenPreferences;
  final Widget Function(BuildContext, T, VoidCallback? open) buildTrip;
  final Future<void> Function(BuildContext, T) onOpenTrip;
  final bool refreshAfterOpen;

  @override
  State<PagedTripsScreen<T>> createState() => _PagedTripsScreenState<T>();
}

enum _Problem { loadFailed, forbidden }

class _PagedTripsScreenState<T> extends State<PagedTripsScreen<T>> {
  bool _busy = false;
  bool _hasMore = false;
  int _nextPage = 0;
  int _requestedPage = 0;
  _Problem? _problem;
  final _rows = <T>[];

  @override
  void initState() {
    super.initState();
    _load(0);
  }

  Future<void> _refresh() => _load(0);

  Future<void> _openTrip(T row) async {
    await widget.onOpenTrip(context, row);
    if (mounted && widget.refreshAfterOpen) await _refresh();
  }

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
    } on ApiRequestFailed catch (error) {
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
      _Problem.loadFailed => widget.loadFailed,
      _Problem.forbidden => widget.noAccess,
      null => null,
    };
    return Scaffold(
      appBar: AppBar(
        title: Text(widget.title),
        actions: [
          IconButton(
            tooltip: widget.refreshLabel,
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
        semanticsLabel: widget.refreshLabel,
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
                child: _ListNotice(
                  icon: Icons.error_outline,
                  message: message,
                  background: colors.errorContainer,
                  foreground: colors.onErrorContainer,
                ),
              ),
            for (final row in _rows)
              widget.buildTrip(
                context,
                row,
                _busy ? null : () => _openTrip(row),
              ),
            if (!_busy && _problem == null && _rows.isEmpty)
              _ListNotice(
                icon: Icons.event_available_outlined,
                message: widget.emptyMessage,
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

class _ListNotice extends StatelessWidget {
  const _ListNotice({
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
