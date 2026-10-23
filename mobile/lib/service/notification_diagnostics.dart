import 'dart:convert';

import '../model/alarm_audio_test.dart';
import '../model/notification_settings.dart';
import '../model/push_status.dart';
import '../model/remote_alarm_audio.dart';

/// Formats selected settings and delivery metadata for manual diagnostics.
/// A posted notification does not establish playback or audibility.
abstract final class NotificationDiagnostics {
  static String format({
    required NotificationSettings settings,
    PushStatus? pushStatus,
    DateTime? lastTestAt,
    bool testSent = false,
    AlarmAudioTestSnapshot? audioTest,
    bool? audioTestHeard,
    DateTime? audioTestObservedAt,
    bool? audioTestSettingsChanged,
    bool audioTestStatusAvailable = true,
    RemoteAlarmAudioSnapshot? remoteAudio,
    bool remoteAudioStatusAvailable = false,
    DateTime? capturedAt,
  }) {
    // The model owns the allowlist for device metadata and configuration.
    // Never include the raw platform snapshot, sound URIs, or fingerprints.
    final snapshot = settings.diagnosticSnapshot;
    final report = <String, Object?>{
      'schemaVersion': 3,
      'capturedAt': _timestamp(capturedAt ?? DateTime.now()),
      'device': snapshot['device'],
      'configuration': snapshot['configuration'],
      'localTest': <String, Object?>{
        'lastRequestedAt': _timestamp(lastTestAt),
        'status': testSent ? 'notification_posted' : 'not_run',
      },
      'audioTest': {
        ...?audioTest?.diagnosticSnapshot,
        if (audioTest == null) 'status': 'not_run',
        'statusAvailable': audioTestStatusAvailable,
        'settingsChangedSinceAttempt': audioTestSettingsChanged,
        'manualObservation': {
          'heard': audioTestHeard,
          'observedAt': _timestamp(audioTestObservedAt),
        },
      },
      'remoteAudio': {
        ...?remoteAudio?.diagnosticSnapshot,
        if (remoteAudio == null) 'status': 'unknown',
        'statusAvailable': remoteAudioStatusAvailable,
      },
      'push': pushStatus == null ? null : _pushSnapshot(pushStatus),
    };
    return const JsonEncoder.withIndent('  ').convert(report);
  }

  static Map<String, Object?> _pushSnapshot(PushStatus status) => {
    'enabled': status.enabled,
    'registered': status.registered,
    'foregroundServiceEnabled': status.foregroundServiceEnabled,
    'batteryOptimizationIgnored': status.batteryOptimizationIgnored,
    'lastReceivedAt': _timestamp(status.lastReceivedAt),
    'lastNotificationPostedAt': _timestamp(status.lastNotificationPostedAt),
    // The public constructor also accepts arbitrary strings. Do not let an
    // exception message or address enter the report through this field.
    'lastDeliveryResult': _deliveryResults.contains(status.lastDeliveryResult)
        ? status.lastDeliveryResult
        : null,
  };

  static String? _timestamp(DateTime? value) =>
      value?.toUtc().toIso8601String();

  static const _deliveryResults = {
    'displayed',
    'notifications_disabled',
    'channel_disabled',
    'sound_blocked',
    'expired',
    'failed',
  };
}
