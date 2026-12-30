import 'package:material_ui/material_ui.dart';

import '../l10n/app_localizations.dart';
import 'app_preferences.dart';

class PreferencesScreen extends StatefulWidget {
  const PreferencesScreen({
    super.key,
    required this.initialPreferences,
    required this.onChange,
  });

  final AppPreferences initialPreferences;
  final Future<void> Function(AppPreferences) onChange;

  @override
  State<PreferencesScreen> createState() => _PreferencesScreenState();
}

class _PreferencesScreenState extends State<PreferencesScreen> {
  late AppPreferences _preferences = widget.initialPreferences;
  bool _saving = false;
  bool _saveFailed = false;

  Future<void> _save(AppPreferences next) async {
    if (_saving) return;
    setState(() {
      _saving = true;
      _saveFailed = false;
    });
    try {
      await widget.onChange(next);
      if (mounted) setState(() => _preferences = next);
    } on Exception {
      if (mounted) setState(() => _saveFailed = true);
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final labels = AppLocalizations.of(context)!;
    return Scaffold(
      appBar: AppBar(title: Text(labels.preferences)),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          if (_saving) const LinearProgressIndicator(),
          if (_saveFailed)
            Semantics(
              liveRegion: true,
              child: Text(labels.preferencesSaveFailed),
            ),
          Semantics(header: true, child: Text(labels.language)),
          RadioGroup<AppLanguage>(
            groupValue: _preferences.language,
            onChanged: (value) {
              if (value == null || value == _preferences.language) return;
              _save(
                AppPreferences(
                  language: value,
                  appearance: _preferences.appearance,
                ),
              );
            },
            child: Column(
              children: [
                for (final language in AppLanguage.values)
                  RadioListTile<AppLanguage>(
                    enabled: !_saving,
                    value: language,
                    title: switch (language) {
                      AppLanguage.device => Text(labels.deviceLanguage),
                      AppLanguage.en => const Text(
                        'English',
                        locale: Locale('en'),
                      ),
                      AppLanguage.de => const Text(
                        'Deutsch',
                        locale: Locale('de'),
                      ),
                      AppLanguage.ar => const Text(
                        'العربية',
                        locale: Locale('ar'),
                        textDirection: TextDirection.rtl,
                      ),
                    },
                  ),
              ],
            ),
          ),
          const Divider(),
          Semantics(header: true, child: Text(labels.appearance)),
          RadioGroup<ThemeMode>(
            groupValue: _preferences.appearance,
            onChanged: (value) {
              if (value == null || value == _preferences.appearance) return;
              _save(
                AppPreferences(
                  language: _preferences.language,
                  appearance: value,
                ),
              );
            },
            child: Column(
              children: [
                for (final mode in ThemeMode.values)
                  RadioListTile<ThemeMode>(
                    enabled: !_saving,
                    value: mode,
                    title: Text(switch (mode) {
                      ThemeMode.system => labels.appearanceSystem,
                      ThemeMode.light => labels.appearanceLight,
                      ThemeMode.dark => labels.appearanceDark,
                    }),
                  ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}
