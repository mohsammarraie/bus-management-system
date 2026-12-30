import 'package:material_ui/material_ui.dart';

import 'auth/sign_in_screen.dart';
import 'driver/assignment_detail_screen.dart';
import 'driver/assignments_api.dart';
import 'driver/assignments_screen.dart';
import 'driver/tracking/driver_location.dart';
import 'driver/tracking/location_source.dart';
import 'l10n/app_localizations.dart';
import 'passenger/passenger_live_map_screen.dart';
import 'passenger/passenger_trips_api.dart';
import 'passenger/passenger_trips_screen.dart';
import 'preferences/app_preferences.dart';
import 'preferences/preferences_screen.dart';

class BusManagementApp extends StatefulWidget {
  const BusManagementApp({
    super.key,
    required this.initialPreferences,
    required this.savePreferences,
    required this.signIn,
    required this.readMobileRoles,
    required this.listPassengerTrips,
    required this.readPassengerLocation,
    required this.listAssignments,
    required this.assignmentDetails,
    required this.startTrip,
    required this.readTrip,
    required this.completeTrip,
    required this.publishLocation,
    this.locationSource = const LocationSource(),
  });

  final AppPreferences initialPreferences;
  final Future<void> Function(AppPreferences) savePreferences;
  final Future<String> Function(String) signIn;
  final Future<List<String>> Function(String) readMobileRoles;
  final Future<PassengerTripPage> Function(String, int) listPassengerTrips;
  final Future<PassengerLocation> Function(String, int) readPassengerLocation;
  final Future<AssignmentPage> Function(String, int) listAssignments;

  final Future<AssignmentDetails> Function(String, int) assignmentDetails;
  final Future<Trip> Function(String, int) startTrip;
  final Future<Trip> Function(String, int) readTrip;
  final Future<Trip> Function(String, int) completeTrip;
  final Future<void> Function(String, int, DriverLocation) publishLocation;
  final LocationSource locationSource;

  @override
  State<BusManagementApp> createState() => _BusManagementAppState();
}

class _BusManagementAppState extends State<BusManagementApp> {
  String? _accessToken;
  bool _isDriver = false;
  late AppPreferences _preferences = widget.initialPreferences;

  Future<void> _signIn(String language) async {
    final token = await widget.signIn(language);
    final roles = await widget.readMobileRoles(token);
    final driver = roles.contains('DRIVER');
    if (!driver && !roles.contains('PASSENGER')) {
      throw const UnsupportedMobileAccount();
    }
    if (!mounted) return;
    setState(() {
      _accessToken = token;
      _isDriver = driver;
    });
  }

  void _signOut() {
    setState(() {
      _accessToken = null;
      _isDriver = false;
    });
  }

  void _openPreferences(BuildContext context) {
    Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => PreferencesScreen(
          initialPreferences: _preferences,
          onChange: (value) async {
            await widget.savePreferences(value);
            if (mounted) setState(() => _preferences = value);
          },
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final token = _accessToken;
    return MaterialApp(
      key: ValueKey(token != null),
      onGenerateTitle: (context) => AppLocalizations.of(context)!.title,
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      locale: _preferences.language.locale,
      themeMode: _preferences.appearance,
      theme: ThemeData(colorSchemeSeed: const Color(0xff17688c)),
      darkTheme: ThemeData(
        colorSchemeSeed: const Color(0xff17688c),
        brightness: Brightness.dark,
      ),
      home: token == null
          ? SignInScreen(onSignIn: _signIn, onOpenPreferences: _openPreferences)
          : !_isDriver
          ? PassengerTripsScreen(
              loadPage: (page) => widget.listPassengerTrips(token, page),
              onOpenTrip: (context, trip) {
                return Navigator.of(context).push(
                  MaterialPageRoute<void>(
                    builder: (_) => PassengerLiveMapScreen(
                      trip: trip,
                      loadLocation: () =>
                          widget.readPassengerLocation(token, trip.id),
                      onSessionExpired: _signOut,
                    ),
                  ),
                );
              },
              onSignOut: _signOut,
              onOpenPreferences: _openPreferences,
            )
          : AssignmentsScreen(
              loadPage: (page) => widget.listAssignments(token, page),
              onSignOut: _signOut,
              onOpenPreferences: _openPreferences,
              onOpenAssignment: (context, assignment) {
                final id = assignment.id;
                return Navigator.of(context).push(
                  MaterialPageRoute<void>(
                    builder: (_) => AssignmentDetailScreen(
                      loadDetails: () => widget.assignmentDetails(token, id),
                      resumeOnOpen:
                          assignment.status == AssignmentStatus.inProgress,
                      startTrip: () => widget.startTrip(token, id),
                      readTrip: (id) => widget.readTrip(token, id),
                      completeTrip: (id) => widget.completeTrip(token, id),
                      publishLocation: (tripId, location) =>
                          widget.publishLocation(token, tripId, location),
                      locationSource: widget.locationSource,
                      onSessionExpired: _signOut,
                    ),
                  ),
                );
              },
            ),
    );
  }
}
