import 'dart:convert';

import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';

enum AppLanguage {
  device,
  en,
  de,
  ar;

  Locale? get locale => this == device ? null : Locale(name);
}

class AppPreferences {
  const AppPreferences({
    this.language = AppLanguage.device,
    this.appearance = ThemeMode.system,
  });

  final AppLanguage language;
  final ThemeMode appearance;

  factory AppPreferences.decode(String? value) {
    if (value == null) return const AppPreferences();
    try {
      final data = jsonDecode(value);
      if (data is! Map<String, dynamic>) return const AppPreferences();
      return AppPreferences(
        language: switch (data['language']) {
          'en' => AppLanguage.en,
          'de' => AppLanguage.de,
          'ar' => AppLanguage.ar,
          _ => AppLanguage.device,
        },
        appearance: switch (data['appearance']) {
          'light' => ThemeMode.light,
          'dark' => ThemeMode.dark,
          _ => ThemeMode.system,
        },
      );
    } on FormatException {
      return const AppPreferences();
    }
  }

  String encode() =>
      jsonEncode({'language': language.name, 'appearance': appearance.name});
}

class AppPreferencesStore {
  AppPreferencesStore(this._storage);

  static const _key = 'app.preferences';
  final SharedPreferencesAsync _storage;

  Future<AppPreferences> load() async {
    try {
      final values = await _storage.getAll(allowList: {_key});
      final value = values[_key];
      return AppPreferences.decode(value is String ? value : null);
    } on Exception {
      return const AppPreferences();
    }
  }

  Future<void> save(AppPreferences value) =>
      _storage.setString(_key, value.encode());
}
