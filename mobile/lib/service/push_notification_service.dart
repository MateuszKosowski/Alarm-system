import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import '../model/push_status.dart';

abstract interface class PushNotificationService {
  Future<PushStatus> getStatus();
  Future<PushStatus> connect();
  Future<PushStatus> disconnect();
  Future<void> openBatterySettings();
}

/// Foreground hints only. Authentication and alarm revisions remain in the
/// existing native snapshot and backend responses.
abstract interface class PushEventSource {
  Stream<PushEvent> get events;
}

class PushEvent {
  const PushEvent(this.type, {this.initial = false});
  final String type;
  final bool initial;
}

class PushNotificationFailure implements Exception {
  const PushNotificationFailure(this.message);

  final String message;
}

/// The SDK stores its registration privately. No sending API key enters Flutter.
class AndroidPushNotificationService
    implements PushNotificationService, PushEventSource {
  const AndroidPushNotificationService();

  static const _channel = MethodChannel(
    'pl.schoolalarm.mobile/push_notifications',
  );
  static const _events = EventChannel('pl.schoolalarm.mobile/push_events');

  @override
  Stream<PushEvent> get events => !_supportedPlatform
      ? const Stream.empty()
      : _events
            .receiveBroadcastStream()
            .where((value) => value is Map)
            .where((value) => (value as Map)['type'] is String)
            .map(
              (value) => PushEvent(
                (value as Map)['type'] as String,
                initial: value['initial'] == true,
              ),
            );

  bool get _supportedPlatform =>
      !kIsWeb && defaultTargetPlatform == TargetPlatform.android;

  Future<T?> _invoke<T>(String method) async {
    if (!_supportedPlatform) {
      throw const PushNotificationFailure(
        'Zdalny test jest obecnie dostępny w aplikacji na Androida.',
      );
    }
    try {
      return await _channel.invokeMethod<T>(method);
    } on PlatformException catch (error) {
      // Native errors can contain SDK details. Expose only our own messages.
      throw PushNotificationFailure(switch (error.code) {
        'notifications_disabled' || 'permission_required' =>
          'Najpierw włącz powiadomienia w ustawieniach aplikacji.',
        'settings_unavailable' => 'Nie można otworzyć ustawień. Znajdź AlarmSystem w ustawieniach baterii telefonu.',
        'operation_in_progress' =>
          'Poczekaj na zakończenie poprzedniej operacji.',
        'registration_failed' => 'Nie udało się zarejestrować telefonu. Sprawdź internet i spróbuj ponownie.',
        'service_start_failed' => 'Nie udało się uruchomić odbioru w tle. Wróć do aplikacji i spróbuj ponownie.',
        _ => 'Nie udało się wykonać operacji. Spróbuj ponownie.',
      });
    } on MissingPluginException {
      throw const PushNotificationFailure(
        'Zainstaluj aktualne APK z obsługą zdalnych powiadomień.',
      );
    }
  }

  Future<PushStatus> _status(String method) async {
    final values = await _invoke<Map<Object?, Object?>>(method);
    if (values == null) {
      throw const PushNotificationFailure(
        'Nie udało się odczytać stanu odbioru. Spróbuj ponownie.',
      );
    }
    return PushStatus.fromMap(values);
  }

  @override
  Future<PushStatus> getStatus() async {
    if (!_supportedPlatform) return const PushStatus();
    try {
      final values = await _channel.invokeMethod<Map<Object?, Object?>>(
        'getStatus',
      );
      if (values == null) {
        throw const PushNotificationFailure(
          'Nie udało się odczytać stanu odbioru. Spróbuj ponownie.',
        );
      }
      return PushStatus.fromMap(values);
    } on MissingPluginException {
      // A web preview or older APK must not break the existing school view.
      return const PushStatus();
    } on PlatformException {
      throw const PushNotificationFailure(
        'Nie udało się odczytać stanu odbioru. Spróbuj ponownie.',
      );
    }
  }

  @override
  Future<PushStatus> connect() => _status('connect');

  @override
  Future<PushStatus> disconnect() => _status('disconnect');

  @override
  Future<void> openBatterySettings() async {
    await _invoke<void>('openBatterySettings');
  }
}
