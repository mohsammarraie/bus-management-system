import 'package:material_ui/material_ui.dart';

import 'app.dart';
import 'auth/mobile_session.dart';
import 'driver/assignments_api.dart';

void main() {
  final origin = appOrigin();
  final assignments = AssignmentsApi(origin);
  runApp(
    BusManagementApp(
      signIn: MobileSession(origin).signIn,
      listAssignments: assignments.list,
      assignmentDetails: assignments.details,
      startTrip: assignments.start,
      readTrip: assignments.trip,
      completeTrip: assignments.complete,
    ),
  );
}
