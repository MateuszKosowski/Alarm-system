/// A snapshot of Android settings, not a receipt for a delivered notification.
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
  });

  factory NotificationSettings.fromMap(Map<Object?, Object?> values) =>
      NotificationSettings(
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
        interruptionFilter:
            (values['interruptionFilter'] as num?)?.toInt() ?? 0,
        dndBlocksAlarmOverride: values['dndBlocksAlarm'] as bool?,
        channelConfigurationFingerprint:
            values['channelConfigurationFingerprint'] as String? ?? '',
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

  // Android: UNKNOWN = 0, ALL = 1, PRIORITY = 2, NONE = 3, ALARMS = 4.
  bool get dndBlocksAlarm =>
      dndBlocksAlarmOverride ?? !const [1, 2, 4].contains(interruptionFilter);

  bool get ready =>
      supported &&
      notificationsEnabled &&
      policyAccessGranted &&
      channelCreated &&
      channelEnabled &&
      channelBypassesDnd &&
      soundEnabled &&
      vibrationEnabled &&
      hasVibrator &&
      alarmVolume > 0 &&
      alarmVolumeMax > 0 &&
      !dndBlocksAlarm;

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
    channelConfigurationFingerprint,
  ].join('|');
}
