enum AlarmAllowance { allowed, blocked, unknown }

/// A snapshot of Android settings, not proof that an alarm was heard.
class NotificationSettings {
  const NotificationSettings({
    this.supported = false,
    this.notificationsEnabled = false,
    this.policyAccessGranted = false,
    this.channelCreated = false,
    this.channelEnabled = false,
    this.channelBypassesDnd = false,
    this.soundEnabled = false,
    this.vibrationEnabled = false,
    this.hasVibrator = false,
    this.ringerSilent = false,
    this.alarmVolume = 0,
    this.alarmVolumeMax = 0,
    this.interruptionFilter = 0,
    this.dndBlocksAlarmOverride,
    this.channelConfigurationFingerprint = '',
    this.channelImportance,
    this.visualChannelCreated,
    this.visualChannelEnabled,
    this.visualChannelImportance,
    this.visualChannelSoundEnabled,
    this.visualChannelVibrationEnabled,
    this.visualChannelBypassesDnd,
    this.soundChannelImportance,
    this.legacyChannelBypassesDnd,
    this.notificationAudioOwner,
    this.alarmStreamMuted,
    this.ringerMode,
    this.soundUsage,
    this.soundContentType,
    this.soundFlags,
    this.soundVolumeControlStreamEstimate,
    this.soundStreamVolumeEstimate,
    this.soundStreamVolumeMaxEstimate,
    this.soundStreamMutedEstimate,
    AlarmAllowance? dndAllowance,
    this.dndReason,
    this.readErrors = const [],
    this.manufacturer,
    this.model,
    this.androidVersion,
    this.sdkInt,
    this.appVersion,
    this.appBuild,
    // Keep the public argument name separate from the stored raw assessment.
    // ignore: prefer_initializing_formals
  }) : _dndAllowance = dndAllowance;

  factory NotificationSettings.fromMap(
    Map<Object?, Object?> values,
  ) => NotificationSettings(
    supported: values['supported'] == true,
    notificationsEnabled: values['notificationsEnabled'] == true,
    policyAccessGranted: values['policyAccessGranted'] == true,
    channelCreated: values['channelCreated'] == true,
    channelEnabled: values['channelEnabled'] == true,
    channelBypassesDnd: values['channelBypassesDnd'] == true,
    soundEnabled: values['soundEnabled'] == true,
    vibrationEnabled: values['vibrationEnabled'] == true,
    hasVibrator: values['hasVibrator'] == true,
    ringerSilent: values['ringerSilent'] == true,
    alarmVolume: (values['alarmVolume'] as num?)?.toInt() ?? 0,
    alarmVolumeMax: (values['alarmVolumeMax'] as num?)?.toInt() ?? 0,
    interruptionFilter: (values['interruptionFilter'] as num?)?.toInt() ?? 0,
    dndBlocksAlarmOverride: values['dndBlocksAlarm'] as bool?,
    channelConfigurationFingerprint:
        values['channelConfigurationFingerprint'] as String? ?? '',
    channelImportance: (values['channelImportance'] as num?)?.toInt(),
    visualChannelCreated: _boolean(values['visualChannelCreated']),
    visualChannelEnabled: _boolean(values['visualChannelEnabled']),
    visualChannelImportance: _integer(values['visualChannelImportance']),
    visualChannelSoundEnabled: _boolean(values['visualChannelSoundEnabled']),
    visualChannelVibrationEnabled: _boolean(
      values['visualChannelVibrationEnabled'],
    ),
    visualChannelBypassesDnd: _boolean(values['visualChannelBypassesDnd']),
    soundChannelImportance: _integer(values['soundChannelImportance']),
    legacyChannelBypassesDnd: _boolean(values['legacyChannelBypassesDnd']),
    notificationAudioOwner:
        _audioOwners.contains(values['notificationAudioOwner'])
        ? values['notificationAudioOwner'] as String
        : null,
    alarmStreamMuted: values['alarmStreamMuted'] as bool?,
    ringerMode: (values['ringerMode'] as num?)?.toInt(),
    soundUsage: (values['soundUsage'] as num?)?.toInt(),
    soundContentType: (values['soundContentType'] as num?)?.toInt(),
    soundFlags: (values['soundFlags'] as num?)?.toInt(),
    soundVolumeControlStreamEstimate:
        (values['soundVolumeControlStreamEstimate'] as num?)?.toInt(),
    soundStreamVolumeEstimate: (values['soundStreamVolumeEstimate'] as num?)
        ?.toInt(),
    soundStreamVolumeMaxEstimate:
        (values['soundStreamVolumeMaxEstimate'] as num?)?.toInt(),
    soundStreamMutedEstimate: values['soundStreamMutedEstimate'] as bool?,
    dndAllowance: switch (values['dndAllowance']) {
      'allowed' => AlarmAllowance.allowed,
      'blocked' => AlarmAllowance.blocked,
      _ => AlarmAllowance.unknown,
    },
    dndReason: values['dndReason'] as String?,
    readErrors: values['readErrors'] is List
        ? List<String>.unmodifiable(
            (values['readErrors'] as List).whereType<String>().where(
              _knownReadErrors.contains,
            ),
          )
        : const [],
    manufacturer: values['manufacturer'] as String?,
    model: values['model'] as String?,
    androidVersion: values['androidVersion'] as String?,
    sdkInt: (values['sdkInt'] as num?)?.toInt(),
    appVersion: values['appVersion'] as String?,
    appBuild: values['appBuild']?.toString(),
  );

  final bool supported;
  final bool notificationsEnabled;
  final bool policyAccessGranted;
  final bool channelCreated;
  final bool channelEnabled;
  final bool channelBypassesDnd;
  final bool soundEnabled;
  final bool vibrationEnabled;
  final bool hasVibrator;
  final bool ringerSilent;
  final int alarmVolume;
  final int alarmVolumeMax;
  final int interruptionFilter;
  final bool? dndBlocksAlarmOverride;
  final String channelConfigurationFingerprint;
  final int? channelImportance;
  final bool? visualChannelCreated;
  final bool? visualChannelEnabled;
  final int? visualChannelImportance;
  final bool? visualChannelSoundEnabled;
  final bool? visualChannelVibrationEnabled;
  final bool? visualChannelBypassesDnd;
  final int? soundChannelImportance;
  final bool? legacyChannelBypassesDnd;
  final String? notificationAudioOwner;
  final bool? alarmStreamMuted;
  final int? ringerMode;
  final int? soundUsage;
  final int? soundContentType;
  final int? soundFlags;
  final int? soundVolumeControlStreamEstimate;
  final int? soundStreamVolumeEstimate;
  final int? soundStreamVolumeMaxEstimate;
  final bool? soundStreamMutedEstimate;
  final AlarmAllowance? _dndAllowance;
  final String? dndReason;
  final List<String> readErrors;
  final String? manufacturer;
  final String? model;
  final String? androidVersion;
  final int? sdkInt;
  final String? appVersion;
  final String? appBuild;

  static const _knownReadErrors = {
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
    'visualChannel',
  };

  static const _audioOwners = {'player', 'channel', 'blocked'};
  static bool? _boolean(Object? value) => value is bool ? value : null;
  static int? _integer(Object? value) =>
      value is num && value.isFinite ? value.toInt() : null;

  static const _knownDndReasons = {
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

  /// Failed reads must not turn a default false into a confirmed refusal.
  bool isKnown(String field) {
    final group = switch (field) {
      'channelCreated' ||
      'channelEnabled' ||
      'channelBypassesDnd' ||
      'channelImportance' ||
      'visualChannelCreated' ||
      'visualChannelEnabled' ||
      'visualChannelImportance' ||
      'visualChannelSoundEnabled' ||
      'visualChannelVibrationEnabled' ||
      'visualChannelBypassesDnd' ||
      'soundChannelImportance' ||
      'legacyChannelBypassesDnd' ||
      'notificationAudioOwner' ||
      'soundEnabled' ||
      'soundUsage' ||
      'soundContentType' ||
      'vibrationEnabled' => 'channel',
      'hasVibrator' => 'vibrator',
      'alarmVolumeMax' => 'alarmVolume',
      'soundFlags' ||
      'soundVolumeControlStreamEstimate' ||
      'soundStreamVolumeEstimate' ||
      'soundStreamVolumeMaxEstimate' ||
      'soundStreamMutedEstimate' => 'audioMapping',
      _ => field,
    };
    return !readErrors.contains(group) &&
        !(group == 'channel' && readErrors.contains('visualChannel'));
  }

  // Android: UNKNOWN = 0, ALL = 1, PRIORITY = 2, NONE = 3, ALARMS = 4.
  AlarmAllowance get dndAllowance =>
      _dndAllowance ??
      (dndBlocksAlarmOverride == null
          ? switch (interruptionFilter) {
              1 || 4 => AlarmAllowance.allowed,
              3 => AlarmAllowance.blocked,
              _ => AlarmAllowance.unknown,
            }
          : dndBlocksAlarmOverride!
          ? AlarmAllowance.blocked
          : AlarmAllowance.allowed);

  bool get dndBlocksAlarm => dndAllowance == AlarmAllowance.blocked;

  /// A user-requested channel test is useful even if its audio is restricted.
  bool get canRunTest =>
      supported &&
      isKnown('notificationsEnabled') &&
      notificationsEnabled &&
      isKnown('channelCreated') &&
      channelCreated &&
      channelEnabled &&
      visualChannelCreated != false &&
      visualChannelEnabled != false;

  /// Older native snapshots omit visual settings; never infer a refusal from that.
  bool get visualChannelNeedsRepair =>
      isKnown('visualChannelEnabled') &&
      (visualChannelEnabled == false || visualChannelCreated == false);

  int? get alarmVolumePercent => !isKnown('alarmVolume') || alarmVolumeMax <= 0
      ? null
      : (100 * alarmVolume / alarmVolumeMax).round().clamp(0, 100);

  bool get ready =>
      canRunTest &&
      channelImportance != null &&
      channelImportance! >= 3 &&
      soundEnabled &&
      isKnown('alarmVolume') &&
      alarmVolume > 0 &&
      alarmVolumeMax > 0 &&
      isKnown('alarmStreamMuted') &&
      alarmStreamMuted == false &&
      isKnown('dndPolicy') &&
      dndAllowance == AlarmAllowance.allowed;

  /// Explicit allowlist: no sound URI, token, personal data or raw errors.
  Map<String, Object?> get diagnosticSnapshot => {
    'device': {
      'manufacturer': manufacturer,
      'model': model,
      'androidVersion': androidVersion,
      'sdkInt': sdkInt,
      'appVersion': appVersion,
      'appBuild': appBuild,
    },
    'configuration': {
      'supported': supported,
      'notificationsEnabled': isKnown('notificationsEnabled')
          ? notificationsEnabled
          : null,
      'policyAccessGranted': isKnown('policyAccessGranted')
          ? policyAccessGranted
          : null,
      'channelCreated': isKnown('channelCreated') ? channelCreated : null,
      'channelEnabled': isKnown('channelEnabled') ? channelEnabled : null,
      'channelImportance': isKnown('channelImportance')
          ? channelImportance
          : null,
      'channelBypassesDnd': isKnown('channelBypassesDnd')
          ? channelBypassesDnd
          : null,
      'visualChannelCreated': isKnown('visualChannelCreated')
          ? visualChannelCreated
          : null,
      'visualChannelEnabled': isKnown('visualChannelEnabled')
          ? visualChannelEnabled
          : null,
      'visualChannelImportance': isKnown('visualChannelImportance')
          ? visualChannelImportance
          : null,
      'visualChannelSoundEnabled': isKnown('visualChannelSoundEnabled')
          ? visualChannelSoundEnabled
          : null,
      'visualChannelVibrationEnabled': isKnown('visualChannelVibrationEnabled')
          ? visualChannelVibrationEnabled
          : null,
      'visualChannelBypassesDnd': isKnown('visualChannelBypassesDnd')
          ? visualChannelBypassesDnd
          : null,
      'soundChannelImportance': isKnown('soundChannelImportance')
          ? soundChannelImportance
          : null,
      'legacyChannelBypassesDnd': isKnown('legacyChannelBypassesDnd')
          ? legacyChannelBypassesDnd
          : null,
      'notificationAudioOwner':
          isKnown('notificationAudioOwner') &&
              _audioOwners.contains(notificationAudioOwner)
          ? notificationAudioOwner
          : null,
      'soundEnabled': isKnown('soundEnabled') ? soundEnabled : null,
      'soundUsage': isKnown('soundUsage') ? soundUsage : null,
      'soundContentType': isKnown('soundContentType') ? soundContentType : null,
      'soundFlags': isKnown('soundFlags') ? soundFlags : null,
      'soundVolumeControlStreamEstimate':
          isKnown('soundVolumeControlStreamEstimate')
          ? soundVolumeControlStreamEstimate
          : null,
      'soundStreamVolumeEstimate': isKnown('soundStreamVolumeEstimate')
          ? soundStreamVolumeEstimate
          : null,
      'soundStreamVolumeMaxEstimate': isKnown('soundStreamVolumeMaxEstimate')
          ? soundStreamVolumeMaxEstimate
          : null,
      'soundStreamMutedEstimate': isKnown('soundStreamMutedEstimate')
          ? soundStreamMutedEstimate
          : null,
      'vibrationEnabled': isKnown('vibrationEnabled') ? vibrationEnabled : null,
      'hasVibrator': isKnown('hasVibrator') ? hasVibrator : null,
      'alarmVolume': isKnown('alarmVolume') ? alarmVolume : null,
      'alarmVolumeMax': isKnown('alarmVolume') ? alarmVolumeMax : null,
      'alarmVolumePercent': alarmVolumePercent,
      'alarmStreamMuted': isKnown('alarmStreamMuted') ? alarmStreamMuted : null,
      'ringerMode': isKnown('ringerMode') ? ringerMode : null,
      'interruptionFilter': interruptionFilter,
      'dndAllowance': dndAllowance.name,
      'dndReason': _knownDndReasons.contains(dndReason) ? dndReason : null,
      'readErrors': readErrors.where(_knownReadErrors.contains).toList(),
      'canRunTest': canRunTest,
      'currentSettingsAllowAlarm': ready,
    },
  };

  /// Identifies a settings snapshot independently of a physical test result.
  String get fingerprint => [
    supported,
    notificationsEnabled,
    policyAccessGranted,
    channelCreated,
    channelEnabled,
    channelBypassesDnd,
    soundEnabled,
    vibrationEnabled,
    hasVibrator,
    ringerSilent,
    alarmVolume,
    alarmVolumeMax,
    interruptionFilter,
    dndBlocksAlarm,
    dndAllowance,
    dndReason,
    channelImportance,
    visualChannelCreated,
    visualChannelEnabled,
    visualChannelImportance,
    visualChannelSoundEnabled,
    visualChannelVibrationEnabled,
    visualChannelBypassesDnd,
    soundChannelImportance,
    legacyChannelBypassesDnd,
    notificationAudioOwner,
    soundUsage,
    soundContentType,
    soundFlags,
    soundVolumeControlStreamEstimate,
    soundStreamVolumeEstimate,
    soundStreamVolumeMaxEstimate,
    soundStreamMutedEstimate,
    alarmStreamMuted,
    ringerMode,
    readErrors.join(','),
    channelConfigurationFingerprint,
  ].join('|');
}
