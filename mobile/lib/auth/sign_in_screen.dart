import 'package:flutter_appauth/flutter_appauth.dart';
import 'package:material_ui/material_ui.dart';

import '../l10n/app_localizations.dart';

class SignInScreen extends StatefulWidget {
  const SignInScreen({super.key, required this.onSignIn});

  final Future<void> Function(String) onSignIn;

  @override
  State<SignInScreen> createState() => _SignInScreenState();
}

class _SignInScreenState extends State<SignInScreen> {
  bool _busy = false;
  bool _failed = false;

  Future<void> _signIn() async {
    setState(() {
      _busy = true;
      _failed = false;
    });
    try {
      await widget.onSignIn(Localizations.localeOf(context).languageCode);
    } on FlutterAppAuthUserCancelledException {
      // Closing the browser returns the user to the sign-in button.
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
      appBar: AppBar(title: Text(labels.title)),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          if (_busy) const LinearProgressIndicator(),
          if (_failed)
            Semantics(liveRegion: true, child: Text(labels.signInFailed)),
          FilledButton(
            onPressed: _busy ? null : _signIn,
            child: Text(labels.signIn),
          ),
        ],
      ),
    );
  }
}
