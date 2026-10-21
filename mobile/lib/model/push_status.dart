import 'dart:convert';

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
    this.lastReceivedEventId,
    this.lastStateChangeEventId,
    this.revokedDeviceId,
    this.revokedApiBaseUrl,
    this.pushRegistrationProof,
    this.schoolAlarms = const [],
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
      lastReceivedEventId: values['lastReceivedEventId'] as String?,
      lastStateChangeEventId: values['lastStateChangeEventId'] as String?,
      revokedDeviceId: values['revokedDeviceId'] as String?,
      revokedApiBaseUrl: values['revokedApiBaseUrl'] as String?,
      pushRegistrationProof: _proof(values['pushRegistrationProof']),
      schoolAlarms: _alarms(values['schoolAlarmStatus']),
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
  final String? lastReceivedEventId;
  final String? lastStateChangeEventId;

  /// Native authentication failure for one membership, scoped to its server.
  final String? revokedDeviceId;
  final String? revokedApiBaseUrl;

  /// Silent delivery proof scoped and validated by the native membership store.
  final Map<String, String>? pushRegistrationProof;
  final List<Map<String, dynamic>> schoolAlarms;

  static Map<String, String>? _proof(Object? value) {
    if (value is! Map) return null;
    final requestId = value['requestId'];
    final nonce = value['nonce'];
    if (requestId is! String ||
        !RegExp(r'^[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}$')
            .hasMatch(requestId) ||
        nonce is! String ||
        !RegExp(r'^[A-Za-z0-9_-]{43}$').hasMatch(nonce)) {
      return null;
    }
    return {'requestId': requestId, 'nonce': nonce};
  }

  static List<Map<String, dynamic>> _alarms(Object? value) {
    if (value is! String) return const [];
    try {
      final decoded = jsonDecode(value);
      if (decoded is! List) return const [];
      return decoded.whereType<Map<String, dynamic>>().toList();
    } on FormatException {
      return const [];
    }
  }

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
