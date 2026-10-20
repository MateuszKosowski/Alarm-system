import 'dart:async';

import 'package:flutter/foundation.dart';

import '../model/join_code.dart';
import '../model/push_status.dart';
import '../model/school_alarm.dart';
import '../model/school_invitation.dart';
import '../model/school_membership.dart';
import '../model/school_role.dart';
import '../service/school_api.dart';
import '../service/secure_identifiers.dart';
import '../service/session_store.dart';

/// Coordinates durable commands. A timed out mutation retains its request ID.
class ConnectedSchoolController extends ChangeNotifier {
  ConnectedSchoolController(this.api, this.store);
  final SchoolApi api;
  final SessionStore store;
  Map<String, dynamic> _session = {};
  bool initialized = false;
  bool busy = false;
  bool refreshing = false;
  bool online = false;
  bool canManageAlarms = false;
  bool pushLinked = false;
  String? error;
  String? testMessage;
  String? testEventId;
  String? commandMessage;
  String? _invitationCode;
  SchoolInvitation? invitation;
  SchoolMembership? membership;
  List<SchoolAlarm> alarms = [];
  DateTime? lastSyncedAt;
  DateTime? retryAt;
  Duration _clockOffset = Duration.zero;
  bool _disposed = false;
  bool _syncingPush = false;
  bool _testReceived = false;
  int _sessionGeneration = 0;
  Future<void> _mutationTail = Future.value();
  bool get pendingJoin => _session['pendingJoin'] != null;
  bool get pendingLeave => _session['pendingLeave'] == true;
  bool get hasSession => _session['apiToken'] is String;
  bool get pendingAlarmCommand => _session.keys.any(
    (key) => key == 'startRequestId' || key.startsWith('cancelRequestId:'),
  );
  bool get canMutate =>
      !_disposed &&
      !busy &&
      !pendingLeave &&
      (retryAt == null || !DateTime.now().isBefore(retryAt!));
  String? get deviceId => _session['deviceId'] as String?;
  String? get schoolId => _session['schoolId'] as String?;
  DateTime get serverNow => DateTime.now().toUtc().add(_clockOffset);
  SchoolAlarm? get currentAlarm {
    final active = alarms.where(
      (value) => value.status == 'ACTIVE' && value.expiresAt.isAfter(serverNow),
    );
    if (active.isNotEmpty) return active.first;
    return alarms.isEmpty ? null : alarms.first;
  }

  bool get alarmActive =>
      currentAlarm?.status == 'ACTIVE' &&
      currentAlarm!.expiresAt.isAfter(serverNow);

  void _notify() {
    if (!_disposed) notifyListeners();
  }

  String get _token => _session['apiToken'] as String;
  Future<Map<String, dynamic>> _request(
    String method,
    String path, {
    Map<String, dynamic>? body,
    bool authenticated = true,
  }) async {
    if (retryAt != null && DateTime.now().isBefore(retryAt!)) {
      final remaining = retryAt!.difference(DateTime.now());
      throw ApiFailure(
        'Serwer ograniczył liczbę prób. Spróbuj ponownie za ${remaining.inSeconds + 1} s.',
        status: 429,
        retryAfter: remaining,
      );
    }
    final usedToken = authenticated ? _token : null;
    try {
      final Future<Map<String, dynamic>> call;
      if (method == 'GET') {
        call = api.request(method, path, body: body, token: usedToken);
      } else {
        call = _mutationTail.then(
          (_) => api.request(method, path, body: body, token: usedToken),
        );
        _mutationTail = call.then<void>(
          (_) {},
          onError: (Object error, StackTrace stack) {},
        );
      }
      final value = await call;
      online = true;
      return value;
    } on ApiFailure catch (failure) {
      if (failure.status == null || failure.status! >= 500) online = false;
      if (failure.retryAfter != null) {
        retryAt = DateTime.now().add(failure.retryAfter!);
      }
      if (failure.unauthorized &&
          authenticated &&
          !_disposed &&
          _session['apiToken'] == usedToken) {
        await _revoke();
      }
      rethrow;
    }
  }

  Future<void> _save() async {
    _session['version'] = 1;
    _session['origin'] = api.origin;
    await store.save(_session);
  }

  Future<void> _nativeMembership({DateTime? serverTime}) =>
      store.setMembership({
        'schoolId': schoolId,
        'deviceId': deviceId,
        'apiToken': _token,
        'apiBaseUrl': api.origin,
        if (serverTime != null)
          'serverTime': serverTime.toUtc().toIso8601String(),
      });

  Future<void> restore() async {
    if (busy) return;
    busy = true;
    error = null;
    _notify();
    try {
      final restored = await store.load();
      if (_disposed) return;
      if (restored != null) {
        if (restored['origin'] != api.origin || restored['version'] != 1) {
          await store.clearMembership();
          throw const ApiFailure(
            'Zapisane dane należą do innego serwera lub wersji aplikacji. Użyj właściwej konfiguracji aplikacji; nie przesłano danych logowania.',
          );
        }
        _session = restored;
        if (hasSession &&
            (!RegExp(r'^[A-Za-z0-9_-]{43}$').hasMatch(_token) ||
                deviceId == null ||
                schoolId == null ||
                _session['membership'] is! Map)) {
          throw const FormatException();
        }
        if (hasSession && _session['membership'] is Map) {
          membership = SchoolMembership.fromJson(
            Map<String, dynamic>.from(_session['membership'] as Map),
          );
        }
        if (_session['lastSyncedAt'] is String) {
          lastSyncedAt = DateTime.tryParse(_session['lastSyncedAt'] as String);
        }
        if (_session['alarms'] is List) {
          alarms = (_session['alarms'] as List)
              .map(
                (value) => SchoolAlarm.fromJson(
                  Map<String, dynamic>.from(value as Map),
                ),
              )
              .toList();
        }
        if (hasSession && !pendingLeave) await _nativeMembership();
      }
      initialized = true;
      if (pendingLeave) {
        await store.clearMembership();
        await _finishLeave();
      } else if (pendingJoin) {
        await _finishJoin();
      } else if (hasSession) {
        await _refresh();
      }
    } catch (failure) {
      error = _message(failure);
    } finally {
      busy = false;
      _notify();
    }
  }

  Future<void> preview(String raw) async {
    if (!canMutate || hasSession || pendingJoin) return;
    busy = true;
    error = null;
    _notify();
    try {
      final code = JoinCode.parse(raw).value;
      final value = await _request(
        'POST',
        '/api/join-invitations/preview',
        body: {'code': code},
        authenticated: false,
      );
      invitation = SchoolInvitation(
        schoolName: value['schoolName'] as String,
        schoolId: value['schoolId'] as String,
        role: _role(value['role']),
        expiresAt: value['expiresAt'] == null
            ? null
            : DateTime.parse(value['expiresAt'] as String),
      );
      _invitationCode = code;
    } catch (failure) {
      error = _message(failure);
    } finally {
      busy = false;
      _notify();
    }
  }

  void back() {
    if (!busy && !pendingJoin) {
      invitation = null;
      _invitationCode = null;
      error = null;
      _notify();
    }
  }

  Future<void> join(SchoolMembership input) async {
    if (!canMutate || invitation == null || _invitationCode == null) return;
    busy = true;
    error = null;
    _notify();
    try {
      final value = input.validated();
      if (value.role != invitation!.role ||
          value.schoolName != invitation!.schoolName) {
        throw const FormatException();
      }
      _session['pendingJoin'] = {
        'body': {
          'code': _invitationCode,
          'platform': 'ANDROID',
          'requestId': newRequestId(),
          'recoveryToken': newRecoveryToken(),
          if (value.firstName != null) 'firstName': value.firstName,
          if (value.lastName != null) 'lastName': value.lastName,
        },
        'membership': value.toJson(),
        'schoolId': invitation!.schoolId,
      };
      await _save();
      await _finishJoin();
    } catch (failure) {
      error = _message(failure);
    } finally {
      busy = false;
      _notify();
    }
  }

  Future<void> retryPending() async {
    if (busy || (retryAt != null && DateTime.now().isBefore(retryAt!))) return;
    busy = true;
    error = null;
    _notify();
    try {
      await _save();
      if (pendingLeave) {
        await _finishLeave();
      } else if (pendingJoin) {
        await _finishJoin();
      }
    } catch (failure) {
      error = _message(failure);
    } finally {
      busy = false;
      _notify();
    }
  }

  Future<void> _finishJoin() async {
    final pending = Map<String, dynamic>.from(_session['pendingJoin'] as Map);
    final Map<String, dynamic> value;
    try {
      value = await _request(
        'POST',
        '/api/devices/join',
        body: Map<String, dynamic>.from(pending['body'] as Map),
        authenticated: false,
      );
    } on ApiFailure catch (failure) {
      // These responses mean the transaction was rejected. Ambiguous failures
      // retain the recovery secret instead of creating a second installation.
      if (!_disposed &&
          ({400, 404, 410, 422}.contains(failure.status) ||
              {
                'JOIN_ATTEMPT_REVOKED',
                'JOIN_ATTEMPT_CONFLICT',
              }.contains(failure.code))) {
        _session.remove('pendingJoin');
        invitation = null;
        _invitationCode = null;
        await _save();
      }
      rethrow;
    }
    if (_disposed) return;
    final rawToken = value['apiToken'];
    if (rawToken is! String ||
        !RegExp(r'^[A-Za-z0-9_-]{43}$').hasMatch(rawToken)) {
      throw const FormatException();
    }
    final display = Map<String, dynamic>.from(pending['membership'] as Map);
    if (pending['schoolId'] != null &&
        pending['schoolId'] != value['schoolId']) {
      throw const FormatException();
    }
    display['schoolName'] = value['schoolName'];
    display['role'] = _role(value['role']).name;
    if (value['person'] is Map) {
      final person = Map<String, dynamic>.from(value['person'] as Map);
      display['firstName'] = person['firstName'];
      display['lastName'] = person['lastName'];
    }
    final joined = SchoolMembership.fromJson(display);
    final old = Map<String, dynamic>.from(_session);
    _session = {
      ..._session,
      'apiToken': rawToken,
      'deviceId': value['deviceId'],
      'schoolId': value['schoolId'],
      'membership': joined.toJson(),
    };
    _session.remove('pendingJoin');
    try {
      await _save();
    } catch (_) {
      _session = old;
      rethrow;
    }
    membership = joined;
    invitation = null;
    _invitationCode = null;
    await _nativeMembership();
    await _refresh();
  }

  Future<void> refresh() async {
    if (busy || refreshing || !hasSession || pendingLeave) return;
    refreshing = true;
    _notify();
    try {
      await _refresh();
      error = null;
    } catch (failure) {
      error = _message(failure);
    } finally {
      refreshing = false;
      _notify();
    }
  }

  Future<void> _refresh() async {
    final generation = _sessionGeneration;
    final me = await _request('GET', '/api/devices/me');
    if (generation != _sessionGeneration || pendingLeave) return;
    if (me['deviceId'] != deviceId || me['schoolId'] != schoolId) {
      throw const FormatException();
    }
    final previous = membership;
    final role = _role(me['role']);
    final person = me['person'] is Map
        ? Map<String, dynamic>.from(me['person'] as Map)
        : null;
    membership = SchoolMembership(
      schoolName: me['schoolName'] as String,
      role: role,
      firstName: role == SchoolRole.teacher
          ? (person?['firstName'] as String? ?? previous?.firstName)
          : null,
      lastName: role == SchoolRole.teacher
          ? (person?['lastName'] as String? ?? previous?.lastName)
          : null,
    ).validated();
    _session['membership'] = membership!.toJson();
    await _nativeMembership();
    await _resolveKnownCommands();
    if (generation != _sessionGeneration || pendingLeave) return;
    final snapshot = await _request('GET', '/api/alarms/status');
    if (generation != _sessionGeneration || pendingLeave) return;
    final time = DateTime.parse(snapshot['serverTime'] as String).toUtc();
    _clockOffset = time.difference(DateTime.now().toUtc());
    await _nativeMembership(serverTime: time);
    if (generation != _sessionGeneration || pendingLeave) return;
    final parsed = (snapshot['alarms'] as List)
        .map(
          (value) =>
              SchoolAlarm.fromJson(Map<String, dynamic>.from(value as Map)),
        )
        .toList();
    if (parsed.any((alarm) => alarm.schoolId != schoolId)) {
      throw const FormatException();
    }
    // A delayed HTTP response cannot roll back a newer state already observed here.
    final existing = {for (final alarm in alarms) alarm.id: alarm};
    final merged = <SchoolAlarm>[];
    for (final incoming in parsed) {
      final before = existing.remove(incoming.id);
      merged.add(
        before != null && before.revision > incoming.revision
            ? before
            : incoming,
      );
    }
    merged.addAll(
      existing.values.where((alarm) => alarm.expiresAt.isAfter(time)),
    );
    merged.sort((a, b) => b.startedAt.compareTo(a.startedAt));
    alarms = merged;
    canManageAlarms = snapshot['canManageAlarms'] == true;
    _session['alarms'] = alarms.map((alarm) => alarm.toJson()).toList();
    _session['lastSyncedAt'] = time.toIso8601String();
    await _save();
    for (final alarm in alarms) {
      if (generation != _sessionGeneration || pendingLeave) return;
      await store.applyAlarm(alarm.toJson());
    }
    lastSyncedAt = time;
  }

  Future<void> syncPush(PushStatus? status) async {
    if (_syncingPush ||
        busy ||
        !hasSession ||
        pendingLeave ||
        status == null ||
        !status.supported) {
      return;
    }
    _syncingPush = true;
    final generation = _sessionGeneration;
    try {
      _mergeNativeAlarms(status);
      if (status.enabled && status.registered && status.deviceToken != null) {
        if (_session['pushToken'] != status.deviceToken) {
          await _request(
            'PUT',
            '/api/devices/me/push-endpoint',
            body: {'token': status.deviceToken},
          );
          if (generation != _sessionGeneration || pendingLeave) return;
          _session['pushToken'] = status.deviceToken;
          await _save();
        }
        pushLinked = true;
      } else if (!status.enabled) {
        if (_session['pushToken'] != null) {
          await _request('DELETE', '/api/devices/me/push-endpoint');
          if (generation != _sessionGeneration || pendingLeave) return;
          _session.remove('pushToken');
          await _save();
        }
        pushLinked = false;
      }
      if (testEventId != null && status.lastReceivedEventId == testEventId) {
        _testReceived = true;
        testMessage = status.lastDeliveryResult == 'displayed'
            ? 'Telefon odebrał tę próbę i przekazał powiadomienie Androidowi.'
            : 'Telefon odebrał tę próbę. Sprawdź uprawnienia i sygnalizację.';
      }
    } catch (failure) {
      pushLinked = false;
      error = _message(failure);
    } finally {
      _syncingPush = false;
      _notify();
    }
  }

  Future<void> sendSelfTest() async {
    if (!canMutate || !hasSession || !pushLinked) return;
    busy = true;
    error = null;
    _notify();
    try {
      _session['testRequestId'] ??= newRequestId();
      await _save();
      final value = await _request(
        'POST',
        '/api/devices/me/push-tests',
        body: {'requestId': _session['testRequestId']},
      );
      testEventId = value['eventId'] as String;
      _testReceived = false;
      _session.remove('testRequestId');
      await _save();
      testMessage = 'Próba została zapisana. Czekamy na odbiór tego konkretnego powiadomienia.';
    } catch (failure) {
      error = _message(failure);
    } finally {
      busy = false;
      _notify();
    }
  }

  void _mergeNativeAlarms(PushStatus status) {
    final current = {for (final alarm in alarms) alarm.id: alarm};
    var changed = false;
    for (final value in status.schoolAlarms) {
      try {
        final alarm = SchoolAlarm.fromJson(value);
        if (alarm.schoolId != schoolId) continue;
        final before = current[alarm.id];
        if (before == null || alarm.revision > before.revision) {
          current[alarm.id] = alarm;
          changed = true;
        }
      } catch (_) {
        /* A malformed diagnostic entry never replaces valid state. */
      }
    }
    if (changed) {
      alarms = current.values.toList()
        ..sort((a, b) => b.startedAt.compareTo(a.startedAt));
    }
  }

  Future<void> pollTest() async {
    if (testEventId == null || busy || !hasSession || pendingLeave) return;
    try {
      final value = await _request(
        'GET',
        '/api/devices/me/push-tests/$testEventId',
      );
      if (!_testReceived &&
          {'FAILED', 'EXPIRED', 'SKIPPED'}.contains(value['status'])) {
        testMessage =
            'Próba nie została dostarczona: ${value['status'] == 'EXPIRED' ? 'upłynął czas wysyłki' : 'wysyłka została zakończona bez dostarczenia'}. Możesz wysłać nową próbę.';
        _notify();
      }
    } catch (failure) {
      error = _message(failure);
      _notify();
    }
  }

  Future<void> startAlarm() => _alarmCommand(null);
  Future<void> retryAlarmCommand() async {
    final pending = _session.keys
        .where(
          (key) =>
              key == 'startRequestId' || key.startsWith('cancelRequestId:'),
        )
        .firstOrNull;
    if (pending == null) return;
    await _alarmCommand(
      pending == 'startRequestId'
          ? null
          : pending.substring('cancelRequestId:'.length),
    );
  }

  Future<void> cancelAlarm() async {
    final current = currentAlarm;
    if (current == null || !alarmActive) return;
    await _alarmCommand(current.id);
  }

  Future<void> _alarmCommand(String? alarmId) async {
    if (!canMutate || !hasSession || !canManageAlarms) return;
    busy = true;
    error = null;
    _notify();
    final key = alarmId == null ? 'startRequestId' : 'cancelRequestId:$alarmId';
    try {
      _session[key] ??= newRequestId();
      await _save();
      final result = await _request(
        'POST',
        alarmId == null ? '/api/alarms/test' : '/api/alarms/$alarmId/cancel',
        body: {'requestId': _session[key]},
      );
      commandMessage = result['queuedRecipients'] == 0
          ? 'Zapisano zmianę alarmu, ale nie ma aktywnych odbiorców powiadomień w tej szkole.'
          : alarmId == null
          ? 'Alarm zapisany. Powiadomienia zostały skierowane do odbiorców.'
          : 'Alarm został odwołany.';
      _session.remove(key);
      await _save();
      await _refresh();
    } catch (failure) {
      if (failure is ApiFailure &&
          {400, 403, 404, 409, 410, 422}.contains(failure.status) &&
          hasSession) {
        _session.remove(key);
        try {
          await _save();
          await _refresh();
        } catch (_) {
          /* Retain the original actionable error. */
        }
      }
      error = _message(failure);
    } finally {
      busy = false;
      _notify();
    }
  }

  Future<void> _resolveKnownCommands() async {
    final keys = _session.keys
        .where(
          (key) =>
              key == 'startRequestId' || key.startsWith('cancelRequestId:'),
        )
        .toList();
    for (final key in keys) {
      try {
        final result = await _request(
          'GET',
          '/api/alarms/commands/${_session[key]}',
        );
        if (_disposed || pendingLeave || !hasSession) return;
        if (result['alarmId'] is! String) throw const FormatException();
        _session.remove(key);
        commandMessage = result['queuedRecipients'] == 0
            ? 'Sprawdzono poprzednią operację. Została zapisana, ale nie miała aktywnych odbiorców powiadomień.'
            : 'Sprawdzono poprzednią operację. Serwer zapisał ją poprawnie.';
      } on ApiFailure catch (failure) {
        if (failure.status != 404 ||
            failure.code != 'ALARM_COMMAND_NOT_FOUND') {
          rethrow;
        }
        // Absence is not permission to replay an old START automatically.
      }
    }
  }

  Future<void> leave() async {
    if (!canMutate || !hasSession) return;
    busy = true;
    error = null;
    _notify();
    try {
      final before = Map<String, dynamic>.from(_session);
      _session['pendingLeave'] = true;
      try {
        await _save();
      } catch (_) {
        _session = before;
        rethrow;
      }
      ++_sessionGeneration;
      await store.clearMembership();
      await _finishLeave();
    } catch (failure) {
      error =
          'Nie udało się dokończyć opuszczania szkoły. Ponów operację, aby potwierdzić wyłączenie odbioru i zmianę na serwerze. ${_message(failure)}';
    } finally {
      busy = false;
      _notify();
    }
  }

  Future<void> _finishLeave() async {
    try {
      await _request('DELETE', '/api/devices/me');
    } on ApiFailure catch (failure) {
      if (!failure.unauthorized) rethrow;
    }
    if (_disposed) return;
    await _revoke();
  }

  Future<void> _revoke() async {
    ++_sessionGeneration;
    await store.clearMembership();
    await store.clear();
    _session = {};
    membership = null;
    invitation = null;
    alarms = [];
    canManageAlarms = false;
    pushLinked = false;
    testEventId = null;
    _testReceived = false;
    testMessage = null;
    commandMessage = null;
  }

  static SchoolRole _role(Object? value) => switch (value) {
    'STUDENT' || 'student' => SchoolRole.student,
    'TEACHER' || 'teacher' => SchoolRole.teacher,
    _ => throw const FormatException(),
  };
  static String _message(Object failure) => failure is ApiFailure
      ? failure.message
      : failure is FormatException
      ? 'Nieprawidłowe dane. Sprawdź kod lub zaktualizuj aplikację.'
      : 'Nie udało się bezpiecznie zapisać lub odczytać danych. Spróbuj ponownie.';
  @override
  void dispose() {
    _disposed = true;
    ++_sessionGeneration;
    super.dispose();
  }
}
