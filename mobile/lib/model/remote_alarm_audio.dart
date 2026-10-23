enum AlarmAudioFocusResult {
  notRequested('not_requested'),
  granted('granted'),
  denied('denied'),
  unknown('unknown');

  const AlarmAudioFocusResult(this.code);
  final String code;
}

enum RemoteAlarmAudioStatus {
  notRun('not_run'),
  accepted('accepted'),
  preparing('preparing'),
  playing('playing'),
  completed('completed'),
  stopped('stopped'),
  blocked('blocked'),
  failed('failed'),
  unknown('unknown');

  const RemoteAlarmAudioStatus(this.code);
  final String code;
}

/// Last native alarm playback attempt. Completion never establishes audibility.
/// The allowlist excludes payloads, event identifiers, sound URIs and errors.
class RemoteAlarmAudioSnapshot {
  const RemoteAlarmAudioSnapshot._({
    required this.source,
    required this.attemptId,
    required this.requestedAt,
    required this.startedAt,
    required this.finishedAt,
    required this.status,
    required this.focusResult,
    required this.stopReason,
    required this.foregroundServiceStarted,
  });

  factory RemoteAlarmAudioSnapshot.fromMap(Map<Object?, Object?> values) =>
      RemoteAlarmAudioSnapshot._(
        source: _sources.contains(values['source'])
            ? values['source'] as String
            : null,
        attemptId: switch (values['attemptId']) {
          int value when value >= 0 => value,
          _ => null,
        },
        requestedAt: _date(values['requestedAt']),
        startedAt: _date(values['startedAt']),
        finishedAt: _date(values['finishedAt']),
        status: RemoteAlarmAudioStatus.values.firstWhere(
          (status) => status.code == values['status'],
          orElse: () => RemoteAlarmAudioStatus.unknown,
        ),
        focusResult: AlarmAudioFocusResult.values.firstWhere(
          (result) => result.code == values['focusResult'],
          orElse: () => AlarmAudioFocusResult.unknown,
        ),
        stopReason: _stopReasons.contains(values['stopReason'])
            ? values['stopReason'] as String
            : null,
        foregroundServiceStarted: values['foregroundServiceStarted'] is bool
            ? values['foregroundServiceStarted'] as bool
            : null,
      );

  final String? source;
  final int? attemptId;
  final DateTime? requestedAt;
  final DateTime? startedAt;
  final DateTime? finishedAt;
  final RemoteAlarmAudioStatus status;
  final AlarmAudioFocusResult focusResult;
  final String? stopReason;
  final bool? foregroundServiceStarted;

  Map<String, Object?> get diagnosticSnapshot => {
    'source': source,
    'attemptId': attemptId,
    'requestedAt': requestedAt?.toUtc().toIso8601String(),
    'startedAt': startedAt?.toUtc().toIso8601String(),
    'finishedAt': finishedAt?.toUtc().toIso8601String(),
    'status': status.code,
    'focusResult': focusResult.code,
    'stopReason': stopReason,
    'foregroundServiceStarted': foregroundServiceStarted,
  };

  static DateTime? _date(Object? value) =>
      value is String ? DateTime.tryParse(value)?.toUtc() : null;

  static const _sources = {
    'local_test',
    'push_test',
    'school_alarm',
    'school_alarm_cancel',
  };

  static const _stopReasons = {
    'notifications_disabled',
    'channel_disabled',
    'sound_disabled',
    'alarm_volume_zero',
    'alarm_stream_muted',
    'dnd_blocked',
    'status_unavailable',
    'foreground_start_rejected',
    'foreground_promotion_failed',
    'notification_post_failed',
    'another_alarm_active',
    'player_setup_failed',
    'prepare_failed',
    'audio_focus_denied',
    'playback_start_failed',
    'playback_failed',
    'timeout',
    'completed',
    'cancelled',
    'remote_disabled',
    'replaced',
    'service_destroyed',
    'process_restarted',
    'audio_focus_lost',
    'audio_focus_lost_transient',
    'audio_focus_ducked',
    'user_stopped',
  };
}
