import 'dart:convert';

import 'package:flutter/services.dart';

abstract interface class SessionStore {
  Future<Map<String, dynamic>?> load();
  Future<void> save(Map<String, dynamic> value);
  Future<void> clear();
  Future<void> setMembership(Map<String, dynamic> value);
  Future<void> clearMembership();
  Future<void> setPushRegistration(Map<String, dynamic> value);
  Future<void> clearPushRegistration({String? requestId});
  Future<void> applyAlarm(Map<String, dynamic> value);
}

/// The native implementation encrypts the complete envelope using Android Keystore.
class NativeSessionStore implements SessionStore {
  const NativeSessionStore();
  static const _channel = MethodChannel('pl.schoolalarm.mobile/session');
  @override
  Future<Map<String, dynamic>?> load() async {
    final value = await _channel.invokeMethod<String>('loadSession');
    if (value == null) return null;
    final decoded = jsonDecode(value);
    if (decoded is! Map<String, dynamic>) {
      throw const FormatException('Invalid session.');
    }
    return decoded;
  }

  @override
  Future<void> save(Map<String, dynamic> value) =>
      _channel.invokeMethod('saveSession', {'value': jsonEncode(value)});
  @override
  Future<void> clear() => _channel.invokeMethod('clearSession');
  @override
  Future<void> setMembership(Map<String, dynamic> value) =>
      _channel.invokeMethod('setMembership', value);
  @override
  Future<void> clearMembership() => _channel.invokeMethod('clearMembership');
  @override
  Future<void> setPushRegistration(Map<String, dynamic> value) =>
      _channel.invokeMethod('setPushRegistration', value);
  @override
  Future<void> clearPushRegistration({String? requestId}) =>
      _channel.invokeMethod(
        'clearPushRegistration',
        requestId == null ? <String, dynamic>{} : {'requestId': requestId},
      );
  @override
  Future<void> applyAlarm(Map<String, dynamic> value) => _channel.invokeMethod(
    'applyAlarmState',
    {'alarm': value, 'source': 'SYNC'},
  );
}
