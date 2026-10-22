enum AlarmAudioTestStatus {
  notRun('not_run'),
  preparing('preparing'),
  playing('playing'),
  completed('completed'),
  stopped('stopped'),
  blocked('blocked'),
  failed('failed'),
  unknown('unknown');

  const AlarmAudioTestStatus(this.code);
  final String code;
  bool get isActive => this == preparing || this == playing;
}

enum AlarmAudioFocusResult {
  notRequested('not_requested'),
  granted('granted'),
  denied('denied'),
  unknown('unknown');

  const AlarmAudioFocusResult(this.code);
  final String code;
}

/// Describes a native player attempt, independently of whether it was heard.
/// Only selected, typed metadata crosses into exported diagnostics.
class AlarmAudioTestSnapshot {
  AlarmAudioTestSnapshot._({
    required this.attemptId,
    required this.requestedAt,
    required this.startedAt,
    required this.finishedAt,
    required this.status,
    required this.focusResult,
    required this.stopReason,
    required Map<String, Object?> preconditions,
  }) : preconditions = Map.unmodifiable(preconditions);

  factory AlarmAudioTestSnapshot.fromMap(Map<Object?, Object?> values) =>
      AlarmAudioTestSnapshot._(
        attemptId: _integer(values['attemptId'], min: 0) ?? 0,
        requestedAt: _date(values['requestedAt']),
        startedAt: _date(values['startedAt']),
        finishedAt: _date(values['finishedAt']),
        status: AlarmAudioTestStatus.values.firstWhere(
          (status) => status.code == values['status'],
          orElse: () => AlarmAudioTestStatus.unknown,
        ),
        focusResult: AlarmAudioFocusResult.values.firstWhere(
          (result) => result.code == values['focusResult'],
          orElse: () => AlarmAudioFocusResult.unknown,
        ),
        stopReason: _stopReasons.contains(values['stopReason'])
            ? values['stopReason'] as String
            : null,
        preconditions: _preconditions(values['preconditions']),
      );

  final int attemptId;
  final DateTime? requestedAt;
  final DateTime? startedAt;
  final DateTime? finishedAt;
  final AlarmAudioTestStatus status;
  final AlarmAudioFocusResult focusResult;
  final String? stopReason;
  final Map<String, Object?> preconditions;

  Map<String, Object?> get diagnosticSnapshot => {
    'attemptId': attemptId,
    'requestedAt': requestedAt?.toUtc().toIso8601String(),
    'startedAt': startedAt?.toUtc().toIso8601String(),
    'finishedAt': finishedAt?.toUtc().toIso8601String(),
    'status': status.code,
    'focusResult': focusResult.code,
    'stopReason': stopReason,
    'preconditions': preconditions,
  };

  static DateTime? _date(Object? value) =>
      value is String ? DateTime.tryParse(value)?.toUtc() : null;

  static int? _integer(Object? value, {int min = 0, int? max}) =>
      value is int && value >= min && (max == null || value <= max)
      ? value
      : null;

  static Map<String, Object?> _preconditions(Object? raw) {
    if (raw is! Map) return const {};
    final result = <String, Object?>{};
    for (final field in _booleanFields) {
      if (raw.containsKey(field)) {
        result[field] = raw[field] is bool ? raw[field] : null;
      }
    }
    for (final field in _integerFields) {
      if (raw.containsKey(field)) result[field] = _integer(raw[field]);
    }
    for (final entry in const {
      'channelImportance': 5,
      'ringerMode': 2,
      'interruptionFilter': 4,
    }.entries) {
      if (raw.containsKey(entry.key)) {
        result[entry.key] = _integer(raw[entry.key], max: entry.value);
      }
    }
    if (raw.containsKey('dndAllowance')) {
      result['dndAllowance'] = switch (raw['dndAllowance']) {
        'allowed' => 'allowed',
        'blocked' => 'blocked',
        _ => 'unknown',
      };
    }
    if (raw.containsKey('dndReason')) {
      result['dndReason'] = _dndReasons.contains(raw['dndReason'])
          ? raw['dndReason']
          : null;
    }
    if (raw['readErrors'] is List) {
      result['readErrors'] = List<String>.unmodifiable(
        (raw['readErrors'] as List).whereType<String>().where(
          _readErrors.contains,
        ),
      );
    }
    return result;
  }

  static const _booleanFields = {
    'supported',
    'notificationsEnabled',
    'channelCreated',
    'channelEnabled',
    'soundEnabled',
    'alarmStreamMuted',
    'channelBypassesDnd',
    'policyAccessGranted',
    'soundStreamMutedEstimate',
  };
  static const _integerFields = {
    'soundUsage',
    'soundContentType',
    'alarmVolume',
    'alarmVolumeMax',
    'soundFlags',
    'soundVolumeControlStreamEstimate',
    'soundStreamVolumeEstimate',
    'soundStreamVolumeMaxEstimate',
  };
  static const _readErrors = {
    'notificationsEnabled',
    'policyAccessGranted',
    'channel',
    'channelFingerprint',
    'alarmVolume',
    'alarmStreamMuted',
    'ringerMode',
    'dndPolicy',
    'vibrator',
    'deviceInfo',
    'audioMapping',
  };
  static const _dndReasons = {
    'unsupported',
    'dnd_off',
    'alarms_only',
    'total_silence',
    'alarms_allowed',
    'alarms_blocked',
    'alarms_disallowed',
    'legacy_priority',
    'policy_unavailable',
    'filter_unknown',
    'policy_unsupported',
    'system_unavailable',
  };
  static const _stopReasons = {
    'unsupported',
    'status_unavailable',
    'notifications_disabled',
    'channel_disabled',
    'sound_disabled',
    'channel_quiet',
    'alarm_volume_zero',
    'alarm_stream_muted',
    'dnd_blocked',
    'activity_not_visible',
    'player_setup_failed',
    'prepare_failed',
    'playback_failed',
    'playback_start_failed',
    'audio_focus_denied',
    'timeout',
    'user_stopped',
    'restarted',
    'screen_hidden',
    'activity_destroyed',
    'notification_test_started',
    'audio_focus_lost',
    'audio_focus_lost_transient',
    'audio_focus_ducked',
    'completed',
  };
}
