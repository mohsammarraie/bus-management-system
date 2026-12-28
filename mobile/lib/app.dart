import 'package:material_ui/material_ui.dart';

import 'auth/sign_in_screen.dart';
import 'driver/assignments_api.dart';
import 'driver/assignments_screen.dart';
import 'l10n/app_localizations.dart';

class BusManagementApp extends StatefulWidget {
  const BusManagementApp({
    super.key,
    required this.signIn,
    required this.listAssignments,
  });

  final Future<String> Function(String) signIn;
  final Future<AssignmentPage> Function(String, int) listAssignments;

  @override
  State<BusManagementApp> createState() => _BusManagementAppState();
}

class _BusManagementAppState extends State<BusManagementApp> {
  String? _accessToken;

  Future<void> _signIn(String language) async {
    final token = await widget.signIn(language);
    if (mounted) setState(() => _accessToken = token);
  }

  void _signOut() {
    setState(() => _accessToken = null);
  }

  @override
  Widget build(BuildContext context) {
    final token = _accessToken;
    return MaterialApp(
      onGenerateTitle: (context) => AppLocalizations.of(context)!.title,
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      theme: ThemeData(colorSchemeSeed: const Color(0xff17688c)),
      home: token == null
          ? SignInScreen(onSignIn: _signIn)
          : AssignmentsScreen(
              loadPage: (page) => widget.listAssignments(token, page),
              onSignOut: _signOut,
            ),
    );
  }
}
