import 'package:material_ui/material_ui.dart';

import '../l10n/app_localizations.dart';
import '../trips/paged_trips_screen.dart';
import 'passenger_trips_api.dart';

class PassengerTripsScreen extends StatelessWidget {
  const PassengerTripsScreen({
    super.key,
    required this.loadPage,
    required this.onSignOut,
    required this.onOpenTrip,
    required this.onOpenPreferences,
  });

  final Future<PassengerTripPage> Function(int) loadPage;
  final VoidCallback onSignOut;
  final Future<void> Function(BuildContext, PassengerTrip) onOpenTrip;
  final void Function(BuildContext) onOpenPreferences;

  @override
  Widget build(BuildContext context) {
    final labels = AppLocalizations.of(context)!;
    final language = Localizations.localeOf(context).languageCode;
    return PagedTripsScreen<PassengerTrip>(
      title: labels.passengerTrips,
      refreshLabel: labels.refreshPassengerTrips,
      loadFailed: labels.passengerTripsLoadFailed,
      noAccess: labels.passengerTripsNoAccess,
      emptyMessage: labels.noPassengerTrips,
      loadPage: loadPage,
      onSignOut: onSignOut,
      onOpenPreferences: onOpenPreferences,
      onOpenTrip: onOpenTrip,
      buildTrip: (context, trip, open) => Card(
        key: ValueKey(trip.id),
        margin: const EdgeInsets.only(bottom: 12),
        elevation: 0,
        color: Theme.of(context).colorScheme.surfaceContainerLow,
        child: ListTile(
          leading: const Icon(Icons.directions_bus_outlined),
          trailing: const Icon(Icons.chevron_right),
          onTap: open,
          title: Text(
            trip.destination[language] ?? trip.destination['en'] ?? trip.route,
          ),
          subtitle: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                '${trip.route} · ${trip.bus}',
                textDirection: TextDirection.ltr,
              ),
              Text(labels.viewBusLocation),
            ],
          ),
        ),
      ),
    );
  }
}
