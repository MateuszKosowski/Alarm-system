/// A native SDK snapshot, not a guarantee of a live connection or delivery.
class PushStatus {
  const PushStatus({
    this.supported = false,
    this.enabled = false,
    this.registered = false,
    this.deviceToken,
    this.notificationsEnabled = false,
    this.batteryOptimizationIgnored = false,
    this.foregroundServiceEnabled = false,
    this.lastReceivedAt,
    this.lastNotificationPostedAt,
    this.lastDeliveryResult,
  });

  factory PushStatus.fromMap(Map<Object?, Object?> values) {
    final rawToken = values['deviceToken'];
    final token = rawToken is String && rawToken.trim().isNotEmpty
        ? rawToken
        : null;
    final rawResult = values['lastDeliveryResult'];
    return PushStatus(
      supported: values['supported'] == true,
      enabled: values['enabled'] == true,
      registered: values['registered'] == true,
      deviceToken: token,
      notificationsEnabled: values['notificationsEnabled'] == true,
      batteryOptimizationIgnored: values['batteryOptimizationIgnored'] == true,
      foregroundServiceEnabled: values['foregroundServiceEnabled'] == true,
      lastReceivedAt: _timestamp(values['lastReceivedAtMillis']),
      lastNotificationPostedAt: _timestamp(
        values['lastNotificationPostedAtMillis'],
      ),
      lastDeliveryResult: _deliveryResults.contains(rawResult)
          ? rawResult as String
          : null,
    );
  }

  final bool supported;
  final bool enabled;
  final bool registered;

  /// A delivery address. Never use this as authentication for our backend.
  final String? deviceToken;
  final bool notificationsEnabled;
  final bool batteryOptimizationIgnored;

  /// Whether our receiver's foreground service is running, not socket connectivity.
  final bool foregroundServiceEnabled;
  final DateTime? lastReceivedAt;
  final DateTime? lastNotificationPostedAt;
  final String? lastDeliveryResult;

  bool get hasDeviceToken => deviceToken?.trim().isNotEmpty == true;

  static const _deliveryResults = {
    'displayed',
    'notifications_disabled',
    'channel_disabled',
    'sound_blocked',
    'failed',
  };

  static DateTime? _timestamp(Object? value) {
    if (value is! int || value < 0 || value > 8640000000000000) return null;
    return DateTime.fromMillisecondsSinceEpoch(value, isUtc: true);
  }
}
