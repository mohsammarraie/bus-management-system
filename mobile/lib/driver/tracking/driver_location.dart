class DriverLocation {
  const DriverLocation({
    required this.latitude,
    required this.longitude,
    required this.accuracyMeters,
    required this.capturedAt,
  });

  final double latitude;
  final double longitude;
  final double accuracyMeters;
  final DateTime capturedAt;

  bool isUsable(DateTime now) {
    final age = now.difference(capturedAt);
    return latitude.isFinite &&
        latitude.abs() <= 90 &&
        longitude.isFinite &&
        longitude.abs() <= 180 &&
        accuracyMeters >= 0 &&
        accuracyMeters <= 100 &&
        age >= const Duration(seconds: -5) &&
        age < const Duration(seconds: 20);
  }

  Map<String, Object> toJson() => {
    'latitude': latitude,
    'longitude': longitude,
    'accuracyMeters': accuracyMeters,
    'capturedAt': capturedAt.toUtc().toIso8601String(),
  };
}
