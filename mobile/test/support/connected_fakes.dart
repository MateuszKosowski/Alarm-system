import 'dart:async';
import 'dart:convert';

import 'package:mobile/service/school_api.dart';
import 'package:mobile/service/session_store.dart';

const testOrigin = 'https://school.example';
const testSchoolId = '11111111-1111-4111-8111-111111111111';
const testDeviceId = '22222222-2222-4222-8222-222222222222';
const testEventId = '33333333-3333-4333-8333-333333333333';
const testAlarmId = '44444444-4444-4444-8444-444444444444';
final testToken = List.filled(43, 't').join();
final testCode = List.filled(43, 'q').join();
Map<String, dynamic> cloneJson(Map<String, dynamic> value) =>
    jsonDecode(jsonEncode(value)) as Map<String, dynamic>;
Map<String, dynamic> savedSession({bool teacher = false}) => {
  'version': 1,
  'origin': testOrigin,
  'deviceId': testDeviceId,
  'schoolId': testSchoolId,
  'apiToken': testToken,
  'membership': {
    'schoolName': 'Szkoła testowa',
    'role': teacher ? 'teacher' : 'student',
    if (teacher) 'firstName': 'Anna',
    if (teacher) 'lastName': 'Nowak',
  },
};
Map<String, dynamic> alarmData({String status = 'ACTIVE', int revision = 1}) =>
    {
      'alarmId': testAlarmId,
      'eventId': testEventId,
      'schoolId': testSchoolId,
      'status': status,
      'revision': revision,
      'message': 'Alarm testowy. To tylko próba.',
      'startedAt': DateTime.now()
          .toUtc()
          .subtract(const Duration(minutes: 1))
          .toIso8601String(),
      'expiresAt': DateTime.now()
          .toUtc()
          .add(const Duration(minutes: 10))
          .toIso8601String(),
      'cancelledAt': status == 'CANCELLED'
          ? DateTime.now().toUtc().toIso8601String()
          : null,
      'triggeredByName': 'Anna Nowak',
    };

class FakeSchoolApi implements SchoolApi {
  FakeSchoolApi({this.teacher = false});
  bool teacher;
  List<Map<String, dynamic>> alarms = [];
  final calls = <ApiCall>[];
  FutureOr<Map<String, dynamic>> Function(ApiCall call)? handler;
  @override
  String origin = testOrigin;
  @override
  Future<Map<String, dynamic>> request(
    String method,
    String path, {
    Map<String, dynamic>? body,
    String? token,
  }) async {
    final call = ApiCall(
      method,
      path,
      body == null ? null : cloneJson(body),
      token,
    );
    calls.add(call);
    if (handler != null) return await handler!(call);
    return defaults(call);
  }

  Map<String, dynamic> defaults(ApiCall call) => switch (call.path) {
    '/api/join-invitations/preview' => {
      'schoolId': testSchoolId,
      'schoolName': 'Szkoła testowa',
      'role': teacher ? 'TEACHER' : 'STUDENT',
      'expiresAt': null,
    },
    '/api/devices/join' => {
      'schoolId': testSchoolId,
      'deviceId': testDeviceId,
      'schoolName': 'Szkoła testowa',
      'role': teacher ? 'TEACHER' : 'STUDENT',
      'apiToken': testToken,
    },
    '/api/devices/me' => {
      'schoolId': testSchoolId,
      'deviceId': testDeviceId,
      'schoolName': 'Szkoła testowa',
      'role': teacher ? 'TEACHER' : 'STUDENT',
      if (teacher) 'person': {'firstName': 'Anna', 'lastName': 'Nowak'},
    },
    '/api/alarms/status' => {
      'serverTime': DateTime.now().toUtc().toIso8601String(),
      'alarms': alarms,
      'canManageAlarms': teacher,
    },
    '/api/devices/me/push-tests' => {
      'eventId': testEventId,
      'status': 'PENDING',
    },
    '/api/devices/me/push-endpoint' when call.method == 'PUT' => {
      'provider': 'PUSHY',
      'active': true,
      'status': 'ACTIVE',
      'requestId': call.body!['requestId'],
      'expiresAt': null,
      'retryAfterSeconds': 0,
    },
    '/api/devices/me/push-endpoint/confirm' => {
      'provider': 'PUSHY',
      'active': true,
      'status': 'ACTIVE',
      'requestId': call.body!['requestId'],
      'expiresAt': null,
      'retryAfterSeconds': 0,
    },
    _ => {},
  };
  @override
  void close() {}
}

class ApiCall {
  ApiCall(this.method, this.path, this.body, this.token);
  final String method, path;
  final Map<String, dynamic>? body;
  final String? token;
}

class FakeSessionStore implements SessionStore {
  FakeSessionStore([Map<String, dynamic>? value])
    : saved = value == null ? null : cloneJson(value);
  Map<String, dynamic>? saved;
  Map<String, dynamic>? nativeMembership;
  Map<String, dynamic>? nativePushRegistration;
  final clearedPushRegistrations = <String?>[];
  final applied = <Map<String, dynamic>>[];
  int writes = 0;
  int clears = 0;
  bool failSave = false;
  @override
  Future<Map<String, dynamic>?> load() async =>
      saved == null ? null : cloneJson(saved!);
  @override
  Future<void> save(Map<String, dynamic> value) async {
    if (failSave) throw StateError('storage unavailable');
    writes++;
    saved = cloneJson(value);
  }

  @override
  Future<void> clear() async {
    clears++;
    saved = null;
  }

  @override
  Future<void> setMembership(Map<String, dynamic> value) async {
    nativeMembership = cloneJson(value);
  }

  @override
  Future<void> clearMembership() async {
    nativeMembership = null;
    nativePushRegistration = null;
  }

  @override
  Future<void> setPushRegistration(Map<String, dynamic> value) async {
    nativePushRegistration = cloneJson(value);
  }

  @override
  Future<void> clearPushRegistration({String? requestId}) async {
    clearedPushRegistrations.add(requestId);
    if (requestId == null ||
        nativePushRegistration?['requestId'] == requestId) {
      nativePushRegistration = null;
    }
  }

  @override
  Future<void> applyAlarm(Map<String, dynamic> value) async {
    applied.add(cloneJson(value));
  }
}
