import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'app.dart';
import 'auth/mobile_session.dart';
import 'driver/assignments_api.dart';
import 'preferences/app_preferences.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  final preferencesStore = AppPreferencesStore(SharedPreferencesAsync());
  final preferences = await preferencesStore.load();
  final origin = appOrigin();
  final assignments = AssignmentsApi(origin);
  runApp(
    BusManagementApp(
      initialPreferences: preferences,
      savePreferences: preferencesStore.save,
      signIn: MobileSession(origin).signIn,
      listAssignments: assignments.list,
      assignmentDetails: assignments.details,
      startTrip: assignments.start,
      readTrip: assignments.trip,
      completeTrip: assignments.complete,
      publishLocation: assignments.publishLocation,
    ),
  );
}
