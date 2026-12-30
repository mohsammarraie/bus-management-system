import 'package:flutter/foundation.dart';
import 'package:geolocator/geolocator.dart';

import 'driver_location.dart';

enum LocationAccess { granted, serviceOff, denied, deniedForever }

class LocationSource {
  const LocationSource();

  Future<LocationAccess> requestAccess() async {
    if (!await Geolocator.isLocationServiceEnabled()) {
      return LocationAccess.serviceOff;
    }
    var permission = await Geolocator.checkPermission();
    if (permission == LocationPermission.denied) {
      permission = await Geolocator.requestPermission();
    }
    return switch (permission) {
      LocationPermission.always ||
      LocationPermission.whileInUse => LocationAccess.granted,
      LocationPermission.deniedForever => LocationAccess.deniedForever,
      _ => LocationAccess.denied,
    };
  }

  Stream<DriverLocation> positions() =>
      Geolocator.getPositionStream(
        locationSettings: switch (defaultTargetPlatform) {
          TargetPlatform.android => AndroidSettings(
            accuracy: LocationAccuracy.high,
            intervalDuration: const Duration(seconds: 5),
          ),
          TargetPlatform.iOS => AppleSettings(
            accuracy: LocationAccuracy.high,
            activityType: ActivityType.automotiveNavigation,
            allowBackgroundLocationUpdates: false,
          ),
          _ => const LocationSettings(accuracy: LocationAccuracy.high),
        },
      ).map(
        (position) => DriverLocation(
          latitude: position.latitude,
          longitude: position.longitude,
          accuracyMeters: position.accuracy,
          capturedAt: position.timestamp,
        ),
      );
}
