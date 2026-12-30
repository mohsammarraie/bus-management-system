import 'package:flutter_appauth/flutter_appauth.dart';
import 'package:material_ui/material_ui.dart';

import '../l10n/app_localizations.dart';

class UnsupportedMobileAccount implements Exception {
  const UnsupportedMobileAccount();
}

class SignInScreen extends StatefulWidget {
  const SignInScreen({
    super.key,
    required this.onSignIn,
    required this.onOpenPreferences,
  });

  final Future<void> Function(String) onSignIn;
  final void Function(BuildContext) onOpenPreferences;

  @override
  State<SignInScreen> createState() => _SignInScreenState();
}

class _SignInScreenState extends State<SignInScreen> {
  bool _busy = false;
  bool _failed = false;
  bool _unsupported = false;

  Future<void> _signIn() async {
    setState(() {
      _busy = true;
      _failed = false;
      _unsupported = false;
    });
    try {
      await widget.onSignIn(Localizations.localeOf(context).languageCode);
    } on FlutterAppAuthUserCancelledException {
      // Closing the browser returns the user to the sign-in button.
    } on UnsupportedMobileAccount {
      if (mounted) setState(() => _unsupported = true);
    } on Exception {
      if (mounted) setState(() => _failed = true);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final labels = AppLocalizations.of(context)!;
    return Scaffold(
      appBar: AppBar(
        title: Text(labels.title),
        actions: [
          IconButton(
            tooltip: labels.preferences,
            onPressed: _busy ? null : () => widget.onOpenPreferences(context),
            icon: const Icon(Icons.settings),
          ),
        ],
      ),
      body: SafeArea(
        child: LayoutBuilder(
          builder: (context, constraints) => SingleChildScrollView(
            child: ConstrainedBox(
              constraints: BoxConstraints(minHeight: constraints.maxHeight),
              child: Center(
                child: ConstrainedBox(
                  constraints: const BoxConstraints(maxWidth: 360),
                  child: Padding(
                    padding: const EdgeInsets.all(16),
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        if (_busy) const LinearProgressIndicator(),
                        if (_failed || _unsupported)
                          Semantics(
                            liveRegion: true,
                            child: Text(
                              _unsupported
                                  ? labels.mobileRoleRequired
                                  : labels.signInFailed,
                              textAlign: TextAlign.center,
                            ),
                          ),
                        FilledButton(
                          onPressed: _busy ? null : _signIn,
                          child: Text(labels.signIn),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}
