import 'package:material_ui/material_ui.dart';

import 'auth/sign_in_screen.dart';
import 'driver/assignment_detail_screen.dart';
import 'driver/assignments_api.dart';
import 'driver/assignments_screen.dart';
import 'l10n/app_localizations.dart';

class BusManagementApp extends StatefulWidget {
  const BusManagementApp({
    super.key,
    required this.signIn,
    required this.listAssignments,
    required this.assignmentDetails,
    required this.startTrip,
    required this.readTrip,
    required this.completeTrip,
  });

  final Future<String> Function(String) signIn;
  final Future<AssignmentPage> Function(String, int) listAssignments;

  final Future<AssignmentDetails> Function(String, int) assignmentDetails;
  final Future<Trip> Function(String, int) startTrip;
  final Future<Trip> Function(String, int) readTrip;
  final Future<Trip> Function(String, int) completeTrip;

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
      key: ValueKey(token != null),
      onGenerateTitle: (context) => AppLocalizations.of(context)!.title,
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      theme: ThemeData(colorSchemeSeed: const Color(0xff17688c)),
      home: token == null
          ? SignInScreen(onSignIn: _signIn)
          : AssignmentsScreen(
              loadPage: (page) => widget.listAssignments(token, page),
              onSignOut: _signOut,
              onOpenAssignment: (context, id) {
                Navigator.of(context).push(
                  MaterialPageRoute<void>(
                    builder: (_) => AssignmentDetailScreen(
                      loadDetails: () => widget.assignmentDetails(token, id),
                      startTrip: () => widget.startTrip(token, id),
                      readTrip: (id) => widget.readTrip(token, id),
                      completeTrip: (id) => widget.completeTrip(token, id),
                      onSessionExpired: _signOut,
                    ),
                  ),
                );
              },
            ),
    );
  }
}
