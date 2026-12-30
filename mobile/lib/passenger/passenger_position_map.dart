import 'package:flutter_map/flutter_map.dart';
import 'package:latlong2/latlong.dart';
import 'package:material_ui/material_ui.dart';
import 'package:url_launcher/url_launcher.dart';

import '../l10n/app_localizations.dart';
import 'passenger_trips_api.dart';

class PassengerPositionMap extends StatefulWidget {
  const PassengerPositionMap({
    super.key,
    required this.position,
    required this.live,
    this.tileProvider,
  });

  final PassengerPosition position;
  final bool live;
  final TileProvider? tileProvider;

  @override
  State<PassengerPositionMap> createState() => _PassengerPositionMapState();
}

class _PassengerPositionMapState extends State<PassengerPositionMap> {
  final _controller = MapController();
  late final _tiles =
      widget.tileProvider ??
      NetworkTileProvider(
        headers: {
          'User-Agent': 'BusManagementSystemMobile (+https://github.com/mohsammarraie/bus-management-system)',
        },
      );
  bool _following = true;

  LatLng get _point =>
      LatLng(widget.position.latitude, widget.position.longitude);

  @override
  void didUpdateWidget(PassengerPositionMap oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (_following &&
        (widget.position.latitude != oldWidget.position.latitude ||
            widget.position.longitude != oldWidget.position.longitude)) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted && _following) _centerBus();
      });
    }
  }

  void _centerBus() {
    _following = true;
    _controller.move(_point, _controller.camera.zoom);
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final labels = AppLocalizations.of(context)!;
    final colors = Theme.of(context).colorScheme;
    return Column(
      children: [
        ClipRRect(
          borderRadius: BorderRadius.circular(12),
          child: SizedBox(
            height: 320,
            child: Stack(
              fit: StackFit.expand,
              children: [
                Semantics(
                  label: labels.busPositionMap,
                  child: ExcludeSemantics(
                    child: FlutterMap(
                      mapController: _controller,
                      options: MapOptions(
                        initialCenter: _point,
                        initialZoom: 15,
                        maxZoom: 19,
                        backgroundColor: colors.surfaceContainerHigh,
                        onPositionChanged: (_, hasGesture) {
                          if (hasGesture) _following = false;
                        },
                      ),
                      children: [
                        TileLayer(
                          urlTemplate:
                              'https://tile.openstreetmap.org/{z}/{x}/{y}.png',
                          tileProvider: _tiles,
                          userAgentPackageName:
                              'io.github.mohsammarraie.busmanagement.mobile',
                          panBuffer: 0,
                        ),
                        MarkerLayer(
                          markers: [
                            Marker(
                              point: _point,
                              width: 40,
                              height: 40,
                              child: DecoratedBox(
                                decoration: BoxDecoration(
                                  color: widget.live
                                      ? colors.primary
                                      : colors.secondaryContainer,
                                  border: Border.all(color: colors.outline),
                                  shape: BoxShape.circle,
                                ),
                                child: Icon(
                                  Icons.directions_bus,
                                  color: widget.live
                                      ? colors.onPrimary
                                      : colors.onSecondaryContainer,
                                ),
                              ),
                            ),
                          ],
                        ),
                      ],
                    ),
                  ),
                ),
                PositionedDirectional(
                  top: 4,
                  end: 4,
                  start: 4,
                  child: Align(
                    alignment: AlignmentDirectional.centerEnd,
                    child: Card(
                      margin: EdgeInsets.zero,
                      color: colors.surface,
                      child: TextButton(
                        onPressed: () async {
                          await launchUrl(
                            Uri.https('www.openstreetmap.org', '/copyright'),
                            mode: LaunchMode.externalApplication,
                          );
                        },
                        child: const Text('© OpenStreetMap contributors'),
                      ),
                    ),
                  ),
                ),
              ],
            ),
          ),
        ),
        TextButton.icon(
          onPressed: _centerBus,
          icon: const Icon(Icons.my_location),
          label: Text(labels.centerBusOnMap),
        ),
      ],
    );
  }
}
