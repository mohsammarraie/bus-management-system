import 'package:material_ui/material_ui.dart';

import 'app.dart';
import 'auth/mobile_session.dart';
import 'driver/assignments_api.dart';

void main() {
  final origin = appOrigin();
  runApp(
    BusManagementApp(
      signIn: MobileSession(origin).signIn,
      listAssignments: AssignmentsApi(origin).list,
    ),
  );
}
