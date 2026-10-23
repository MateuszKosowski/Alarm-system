import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import '../model/remote_alarm_audio.dart';

abstract interface class RemoteAlarmAudioService {
  Future<RemoteAlarmAudioSnapshot> getStatus();
}

class RemoteAlarmAudioUnavailable implements Exception {
  const RemoteAlarmAudioUnavailable();
}

/// Reads the persisted native remote attempt without starting or stopping audio.
class AndroidRemoteAlarmAudioService implements RemoteAlarmAudioService {
  const AndroidRemoteAlarmAudioService();

  static const _channel = MethodChannel(
    'pl.schoolalarm.mobile/alarm_notifications',
  );

  @override
  Future<RemoteAlarmAudioSnapshot> getStatus() async {
    if (kIsWeb || defaultTargetPlatform != TargetPlatform.android) {
      throw const RemoteAlarmAudioUnavailable();
    }
    try {
      final values = await _channel
          .invokeMethod<Object?>('getRemoteAlarmAudioStatus')
          .timeout(
            const Duration(seconds: 2),
            onTimeout: () => throw const RemoteAlarmAudioUnavailable(),
          );
      if (values is! Map) throw const RemoteAlarmAudioUnavailable();
      return RemoteAlarmAudioSnapshot.fromMap(values);
    } on MissingPluginException {
      throw const RemoteAlarmAudioUnavailable();
    } on PlatformException {
      // Native exception details may include private device data.
      throw const RemoteAlarmAudioUnavailable();
    }
  }
}
