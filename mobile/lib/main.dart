import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'api/mobile_api.dart';
import 'app.dart';
import 'auth/mobile_session.dart';
import 'driver/assignments_api.dart';
import 'passenger/passenger_trips_api.dart';
import 'preferences/app_preferences.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  final preferencesStore = AppPreferencesStore(SharedPreferencesAsync());
  final preferences = await preferencesStore.load();
  final origin = appOrigin();
  final api = MobileApi(origin);
  final assignments = AssignmentsApi(api);
  final passengerTrips = PassengerTripsApi(api);
  runApp(
    BusManagementApp(
      initialPreferences: preferences,
      savePreferences: preferencesStore.save,
      signIn: MobileSession(origin).signIn,
      readMobileRoles: (token) async {
        final account = await api.request(token, 'GET', '/api/auth/mobile/me');
        return List<String>.from(account['roles'] as List);
      },
      listPassengerTrips: passengerTrips.list,
      readPassengerLocation: passengerTrips.latestLocation,
      listAssignments: assignments.list,
      assignmentDetails: assignments.details,
      startTrip: assignments.start,
      readTrip: assignments.trip,
      completeTrip: assignments.complete,
      publishLocation: assignments.publishLocation,
    ),
  );
}
