import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mobile/app.dart';
import 'package:mobile/driver/assignments_api.dart';
import 'package:mobile/preferences/app_preferences.dart';
import 'package:shared_preferences/shared_preferences.dart';

void main() {
  test('saved language and appearance survive a new store instance', () async {
    final storage = _MemoryPreferences();
    await AppPreferencesStore(storage).save(
      const AppPreferences(
        language: AppLanguage.de,
        appearance: ThemeMode.dark,
      ),
    );
    final loaded = await AppPreferencesStore(storage).load();
    expect(loaded.language.locale, const Locale('de'));
    expect(loaded.appearance, ThemeMode.dark);
    expect(storage.values, {
      'app.preferences': '{"language":"de","appearance":"dark"}',
    });
  });

  test('invalid stored fields fall back independently', () {
    final preferences = AppPreferences.decode(
      '{"language":"unsupported","appearance":"light"}',
    );
    expect(preferences.language, AppLanguage.device);
    expect(preferences.appearance, ThemeMode.light);

    final corrupt = AppPreferences.decode('{broken');
    expect(corrupt.language, AppLanguage.device);
    expect(corrupt.appearance, ThemeMode.system);
  });

  testWidgets(
    'changes language and theme before sign-in and restores both after restart',
    (tester) async {
      final storage = _MemoryPreferences();
      final store = AppPreferencesStore(storage);
      final languages = <String>[];
      Future<String> signIn(String language) async {
        languages.add(language);
        return 'token';
      }

      await tester.pumpWidget(_app(store, signIn: signIn));
      await tester.tap(find.byTooltip('Preferences'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('العربية'));
      await tester.pumpAndSettle();
      final title = find.text('التفضيلات');
      expect(title, findsOneWidget);
      expect(Directionality.of(tester.element(title)), TextDirection.rtl);
      await tester.tap(find.text('داكن'));
      await tester.pumpAndSettle();
      expect(Theme.of(tester.element(title)).brightness, Brightness.dark);

      await tester.tap(find.byType(BackButton));
      await tester.pumpAndSettle();
      await tester.tap(find.text('تسجيل الدخول'));
      await tester.pumpAndSettle();
      final assignments = find.text('الرحلات المعيّنة');
      expect(assignments, findsOneWidget);
      expect(Theme.of(tester.element(assignments)).brightness, Brightness.dark);
      expect(languages, ['ar']);

      await tester.pumpWidget(const SizedBox.shrink());
      final restored = await AppPreferencesStore(storage).load();
      await tester.pumpWidget(_app(store, initial: restored));
      await tester.pumpAndSettle();
      final signInButton = find.text('تسجيل الدخول');
      expect(signInButton, findsOneWidget);
      expect(
        Theme.of(tester.element(signInButton)).brightness,
        Brightness.dark,
      );
    },
  );

  testWidgets('System appearance follows live device brightness changes', (
    tester,
  ) async {
    final storage = _MemoryPreferences();
    final dispatcher = tester.binding.platformDispatcher;
    dispatcher.platformBrightnessTestValue = Brightness.light;
    addTearDown(dispatcher.clearPlatformBrightnessTestValue);
    await tester.pumpWidget(_app(AppPreferencesStore(storage)));
    final button = find.text('Sign in');
    expect(Theme.of(tester.element(button)).brightness, Brightness.light);

    dispatcher.platformBrightnessTestValue = Brightness.dark;
    await tester.pumpAndSettle();
    expect(Theme.of(tester.element(button)).brightness, Brightness.dark);
  });

  testWidgets(
    'unavailable storage is announced and the selection can be retried',
    (tester) async {
      final storage = _MemoryPreferences()..failedKeys.add('app.preferences');
      await tester.pumpWidget(_app(AppPreferencesStore(storage)));
      await tester.tap(find.byTooltip('Preferences'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Dark'));
      await tester.pumpAndSettle();

      final title = find.text('Preferences');
      expect(
        find.text('Could not save your preference. Try again.'),
        findsOneWidget,
      );
      expect(Theme.of(tester.element(title)).brightness, Brightness.light);
      expect(storage.values, isEmpty);

      storage.failedKeys.clear();
      await tester.tap(find.text('Dark'));
      await tester.pumpAndSettle();
      expect(
        find.text('Could not save your preference. Try again.'),
        findsNothing,
      );
      expect(Theme.of(tester.element(title)).brightness, Brightness.dark);
    },
  );
}

BusManagementApp _app(
  AppPreferencesStore store, {
  AppPreferences initial = const AppPreferences(),
  Future<String> Function(String)? signIn,
}) => BusManagementApp(
  initialPreferences: initial,
  savePreferences: store.save,
  readMobileRoles: (_) async => ['DRIVER'],
  listPassengerTrips: (_, _) async =>
      throw StateError('Unexpected passenger list'),
  signIn: signIn ?? (_) async => 'token',
  readPassengerLocation: (_, _) async =>
      throw StateError('Unexpected passenger location'),
  listAssignments: (_, _) async => (rows: <Assignment>[], hasMore: false),
  assignmentDetails: (_, _) async => throw UnsupportedError('Trip details'),
  publishLocation: (_, _, _) async =>
      throw StateError('Unexpected location upload'),
  startTrip: (_, _) async => throw UnsupportedError('Trip start'),
  readTrip: (_, _) async => throw UnsupportedError('Trip resume'),
  completeTrip: (_, _) async => throw UnsupportedError('Trip complete'),
);

class _MemoryPreferences implements SharedPreferencesAsync {
  final values = <String, Object>{};
  final failedKeys = <String>{};

  @override
  Future<Map<String, Object>> getAll({Set<String>? allowList}) async => {
    for (final entry in values.entries)
      if (allowList == null || allowList.contains(entry.key))
        entry.key: entry.value,
  };

  @override
  Future<void> setString(String key, String value) async {
    if (failedKeys.contains(key)) {
      throw const FormatException('Storage unavailable');
    }
    values[key] = value;
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}
