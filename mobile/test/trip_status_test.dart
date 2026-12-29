import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/driver/assignments_api.dart';

void main() {
  test('maps the backend trip status values explicitly', () {
    expect(TripStatus.parse('IN_PROGRESS'), TripStatus.inProgress);
    expect(TripStatus.parse('COMPLETED'), TripStatus.completed);
    expect(TripStatus.parse('CANCELLED'), TripStatus.cancelled);
    expect(() => TripStatus.parse('UNKNOWN'), throwsFormatException);
  });
}
