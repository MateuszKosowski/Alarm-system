import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import '../model/notification_settings.dart';

abstract interface class NotificationService {
  Future<NotificationSettings> getStatus();
  Future<void> requestPermission();
  Future<void> openPolicySettings();
  Future<void> openDndExceptionSettings();
  Future<void> openChannelSettings();
  Future<void> openVisualChannelSettings();
  Future<void> openAppNotificationSettings();
  Future<void> openSoundSettings();
  Future<NotificationSettings> showTest();
  Future<void> stopTestVibration();
  Future<void> cancelTest();
}

class NotificationFailure implements Exception {
  const NotificationFailure(this.message, {this.settings});
  final String message;
  final NotificationSettings? settings;
}

/// Connects setup and alarm tests to the native Android implementation.
class AndroidNotificationService implements NotificationService {
  const AndroidNotificationService();

  static const _channel = MethodChannel(
    'pl.schoolalarm.mobile/alarm_notifications',
  );

  bool get _supportedPlatform =>
      !kIsWeb && defaultTargetPlatform == TargetPlatform.android;

  Future<T?> _invoke<T>(String method) async {
    if (!_supportedPlatform) {
      throw const NotificationFailure(
        'Ten test jest dostępny w aplikacji na Androida.',
      );
    }
    try {
      return await _channel.invokeMethod<T>(method);
    } on PlatformException catch (error) {
      throw NotificationFailure(
        switch (error.code) {
          'not_ready' => 'Do próby powiadomienia włącz powiadomienia aplikacji i kanał „Alarmy szkolne”.',
          'request_in_progress' => 'Dokończ poprzednią prośbę o uprawnienia.',
          'settings_unavailable' => 'Nie można otworzyć tego ekranu. Sprawdź ustawienia AlarmSystem ręcznie w ustawieniach telefonu.',
          _ => 'Nie udało się wykonać tej operacji. Odśwież ustawienia i spróbuj ponownie.',
        },
        settings: error.code == 'not_ready' && error.details is Map
            ? NotificationSettings.fromMap(
                error.details as Map<Object?, Object?>,
              )
            : null,
      );
    } on MissingPluginException {
      throw const NotificationFailure(
        'Zainstaluj ponownie aktualne APK. Zmiany obsługi Androida wymagają przebudowania aplikacji.',
      );
    }
  }

  Future<NotificationSettings> _status(String method) async {
    if (!_supportedPlatform) return const NotificationSettings();
    final values = await _invoke<Map<Object?, Object?>>(method);
    return NotificationSettings.fromMap(values ?? const {});
  }

  @override
  Future<NotificationSettings> getStatus() => _status('getStatus');

  @override
  Future<void> requestPermission() async {
    await _invoke<Object?>('requestPermission');
  }

  @override
  Future<void> openPolicySettings() async =>
      _invoke<void>('openPolicySettings');

  @override
  Future<void> openDndExceptionSettings() async =>
      _invoke<void>('openDndExceptionSettings');

  @override
  Future<void> openChannelSettings() async =>
      _invoke<void>('openChannelSettings');

  @override
  Future<void> openVisualChannelSettings() async =>
      _invoke<void>('openVisualChannelSettings');

  @override
  Future<void> openAppNotificationSettings() async =>
      _invoke<void>('openAppNotificationSettings');

  @override
  Future<void> openSoundSettings() async => _invoke<void>('openSoundSettings');

  @override
  Future<NotificationSettings> showTest() => _status('showTest');

  @override
  Future<void> stopTestVibration() async => _invoke<void>('stopTestVibration');

  @override
  Future<void> cancelTest() async {
    await _invoke<Object?>('cancelTest');
  }
}
