import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import '../model/alarm_audio_test.dart';

abstract interface class AlarmAudioTestService {
  Future<AlarmAudioTestSnapshot> start();
  Future<AlarmAudioTestSnapshot> stop({
    int? attemptId,
    String reason = 'user_stopped',
  });
  Future<AlarmAudioTestSnapshot> getStatus();
}

class AlarmAudioTestFailure implements Exception {
  const AlarmAudioTestFailure(this.message);
  final String message;
}

/// A foreground-only experiment; push delivery keeps its existing behavior.
class AndroidAlarmAudioTestService implements AlarmAudioTestService {
  const AndroidAlarmAudioTestService();

  static const _channel = MethodChannel(
    'pl.schoolalarm.mobile/alarm_notifications',
  );

  Future<AlarmAudioTestSnapshot> _invoke(
    String method, [
    Map<String, Object?>? arguments,
  ]) async {
    if (kIsWeb || defaultTargetPlatform != TargetPlatform.android) {
      throw const AlarmAudioTestFailure(
        'Ta próba jest dostępna w aplikacji na Androida.',
      );
    }
    try {
      final values = await _channel.invokeMapMethod<Object?, Object?>(
        method,
        arguments,
      );
      return AlarmAudioTestSnapshot.fromMap(values ?? const {});
    } on MissingPluginException {
      throw const AlarmAudioTestFailure(
        'Zainstaluj aktualne APK, aby uruchomić tę próbę.',
      );
    } on PlatformException {
      // Raw native errors may contain paths or device-specific private data.
      throw const AlarmAudioTestFailure(
        'Nie udało się sprawdzić odtwarzacza. Spróbuj ponownie.',
      );
    }
  }

  @override
  Future<AlarmAudioTestSnapshot> start() => _invoke('startAlarmAudioTest');

  @override
  Future<AlarmAudioTestSnapshot> stop({
    int? attemptId,
    String reason = 'user_stopped',
  }) => _invoke('stopAlarmAudioTest', {
    'attemptId': ?attemptId,
    'reason':
        const {'user_stopped', 'screen_hidden', 'restarted'}.contains(reason)
        ? reason
        : 'user_stopped',
  });

  @override
  Future<AlarmAudioTestSnapshot> getStatus() =>
      _invoke('getAlarmAudioTestStatus');
}
