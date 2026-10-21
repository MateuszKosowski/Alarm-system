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
  ConnectedSchoolController(this.api, this.store, {DateTime Function()? now})
    : _now = now ?? DateTime.now;
  final SchoolApi api;
  final SessionStore store;
  final DateTime Function() _now;
  Map<String, dynamic> _session = {};
  bool initialized = false;
  bool busy = false;
  bool refreshing = false;
  bool online = false;
  bool canManageAlarms = false;
  bool pushLinked = false;
  int accessRevocationCount = 0;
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
  Duration? _cancelledDisplayDuration;
  Timer? _alarmPresentationTimer;
  bool _disposed = false;
  bool _syncingPush = false;
  PushStatus? _latestPushStatus;
  int _pushObservation = 0;
  DateTime? _pushRetryAt;
  bool _testReceived = false;
  bool _revoking = false;
  int _sessionGeneration = 0;
  Future<void> _mutationTail = Future.value();
  bool get pendingJoin => _session['pendingJoin'] != null;
  bool get pendingLeave => _session['pendingLeave'] == true;
  bool get pendingPushRegistration => _session['pushRegistration'] is Map;
  bool get hasSession => _session['apiToken'] is String;
  bool get revoking => _revoking;
  bool get pendingAlarmCommand => _session.keys.any(
    (key) => key == 'startRequestId' || key.startsWith('cancelRequestId:'),
  );
  bool get canMutate =>
      !_disposed &&
      !_revoking &&
      !busy &&
      !pendingLeave &&
      (retryAt == null || !DateTime.now().isBefore(retryAt!));
  String? get deviceId => _session['deviceId'] as String?;
  String? get schoolId => _session['schoolId'] as String?;
  DateTime get serverNow => _now().toUtc().add(_clockOffset);
  SchoolAlarm? get currentAlarm {
    final now = serverNow;
    final active = alarms.where(
      (value) => value.status == 'ACTIVE' && value.expiresAt.isAfter(now),
    );
    if (active.isNotEmpty) return active.first;
    if (alarms.isEmpty) return null;
    final latest = alarms.first;
    if (latest.status != 'CANCELLED') return null;
    final deadline = _cancelledDisplayDeadline(latest);
    // Older servers have no display policy. Keep their cancellation visible
    // rather than inventing a timeout that disagrees with the server.
    return deadline == null || deadline.isAfter(now) ? latest : null;
  }

  bool get alarmActive =>
      currentAlarm?.status == 'ACTIVE' &&
      currentAlarm!.expiresAt.isAfter(serverNow);

  void _notify() {
    if (!_disposed) notifyListeners();
  }

  DateTime? _cancelledDisplayDeadline(SchoolAlarm alarm) {
    final duration = _cancelledDisplayDuration;
    final cancelledAt = alarm.cancelledAt;
    return duration == null || cancelledAt == null
        ? null
        : cancelledAt.add(duration);
  }

  void _rearmAlarmPresentationTimer() {
    _alarmPresentationTimer?.cancel();
    _alarmPresentationTimer = null;
    if (_disposed || !hasSession || pendingLeave) return;
    final visible = currentAlarm;
    if (visible == null) return;
    final deadline = visible.status == 'ACTIVE'
        ? visible.expiresAt
        : _cancelledDisplayDeadline(visible);
    if (deadline == null) return;
    final remaining = deadline.difference(serverNow);
    if (remaining <= Duration.zero) return;
    final generation = _sessionGeneration;
    _alarmPresentationTimer = Timer(remaining, () {
      _alarmPresentationTimer = null;
      if (_disposed || generation != _sessionGeneration || pendingLeave) return;
      // This changes presentation only. Keep cancellation revisions in durable
      // state and in the native receiver so a delayed ACTIVE cannot revive it.
      _rearmAlarmPresentationTimer();
      _notify();
    });
  }

  static Duration _parseCancelledDisplayDuration(Object? value) {
    if (value is! int || value < 1 || value > 7 * 24 * 60 * 60) {
      throw const FormatException('Invalid cancelled alarm display duration.');
    }
    return Duration(seconds: value);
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
        await _revoke(accessLost: true);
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
        if (_session.containsKey('cancelledDisplaySeconds')) {
          _cancelledDisplayDuration = _parseCancelledDisplayDuration(
            _session['cancelledDisplaySeconds'],
          );
        }
        if (_session.containsKey('serverClockOffsetMicroseconds')) {
          final offset = _session['serverClockOffsetMicroseconds'];
          if (offset is! int) throw const FormatException();
          _clockOffset = Duration(microseconds: offset);
        }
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
          alarms.sort((a, b) => b.startedAt.compareTo(a.startedAt));
        }
        _rearmAlarmPresentationTimer();
        if (hasSession && !pendingLeave) {
          await _nativeMembership();
          // Resume native proof routing only after a current SDK snapshot confirms
          // the receiver is enabled. Restoring a session never opts the user in.
        }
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
    final cancelledDisplayDuration =
        snapshot.containsKey('cancelledDisplaySeconds')
        ? _parseCancelledDisplayDuration(snapshot['cancelledDisplaySeconds'])
        : _cancelledDisplayDuration;
    final parsed = (snapshot['alarms'] as List)
        .map(
          (value) =>
              SchoolAlarm.fromJson(Map<String, dynamic>.from(value as Map)),
        )
        .toList();
    if (parsed.any((alarm) => alarm.schoolId != schoolId)) {
      throw const FormatException();
    }
    _clockOffset = time.difference(_now().toUtc());
    _cancelledDisplayDuration = cancelledDisplayDuration;
    await _nativeMembership(serverTime: time);
    if (generation != _sessionGeneration || pendingLeave) return;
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
    _rearmAlarmPresentationTimer();
    canManageAlarms = snapshot['canManageAlarms'] == true;
    _session['alarms'] = alarms.map((alarm) => alarm.toJson()).toList();
    if (_cancelledDisplayDuration != null) {
      _session['cancelledDisplaySeconds'] =
          _cancelledDisplayDuration!.inSeconds;
    }
    _session['serverClockOffsetMicroseconds'] = _clockOffset.inMicroseconds;
    _session['lastSyncedAt'] = time.toIso8601String();
    await _save();
    for (final alarm in alarms) {
      if (generation != _sessionGeneration || pendingLeave) return;
      await store.applyAlarm(alarm.toJson());
    }
    lastSyncedAt = time;
  }

  Future<void> syncPush(PushStatus? status) async {
    _latestPushStatus = status;
    final observation = ++_pushObservation;
    if (status?.enabled != true ||
        status?.registered != true ||
        status?.deviceToken != _session['pushToken']) {
      pushLinked = false;
    }
    if (!_disposed &&
        hasSession &&
        status?.revokedDeviceId == deviceId &&
        status?.revokedApiBaseUrl == api.origin) {
      await _revoke(accessLost: true);
      return;
    }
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
      if (_mergeNativeAlarms(status)) {
        _session['alarms'] = alarms.map((alarm) => alarm.toJson()).toList();
        await _save();
        if (generation != _sessionGeneration || pendingLeave) return;
      }
      if (status.enabled && status.registered && status.deviceToken != null) {
        await _syncPushRegistration(status, generation);
      } else if (!status.enabled) {
        final registration = _pushRegistration;
        await store.clearPushRegistration(
          requestId: registration?['requestId'] as String?,
        );
        if (generation != _sessionGeneration || pendingLeave) return;
        if ((_session['pushToken'] != null ||
                registration != null ||
                _session['pushDisablePending'] == true) &&
            !_pushRetryBlocked) {
          await _disablePushEndpoint(generation);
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
      if (generation == _sessionGeneration && hasSession && !pendingLeave) {
        _pushRetryAt = DateTime.now().add(_pushRetryDelay(failure));
        final pending = _pushRegistration;
        if (pending != null) {
          pending['retryAt'] = _pushRetryAt!.toUtc().toIso8601String();
          _session['pushRegistration'] = pending;
          try {
            await _save();
          } catch (_) {
            // The original pending request is already durable; retain its ID.
          }
        }
      }
    } finally {
      _syncingPush = false;
      _notify();
      if (!_disposed && observation != _pushObservation) {
        unawaited(syncPush(_latestPushStatus));
      }
    }
  }

  Map<String, dynamic>? get _pushRegistration {
    final raw = _session['pushRegistration'];
    if (raw is! Map) return null;
    final value = Map<String, dynamic>.from(raw);
    if (value['requestId'] is! String || value['token'] is! String) {
      throw const FormatException();
    }
    return value;
  }

  bool get _pushRetryBlocked =>
      _pushRetryAt != null && DateTime.now().isBefore(_pushRetryAt!);

  bool _pushStillCurrent(int generation, String token) =>
      !_disposed &&
      generation == _sessionGeneration &&
      hasSession &&
      !pendingLeave &&
      _latestPushStatus?.enabled == true &&
      _latestPushStatus?.registered == true &&
      _latestPushStatus?.deviceToken == token;

  bool _registrationStillCurrent(int generation, String token, String id) =>
      _pushStillCurrent(generation, token) &&
      _pushRegistration?['requestId'] == id;

  Future<void> _syncPushRegistration(PushStatus status, int generation) async {
    final token = status.deviceToken!;
    if (_session['pushDisablePending'] == true) {
      if (_pushRetryBlocked) return;
      await _disablePushEndpoint(generation);
      if (!_pushStillCurrent(generation, token)) return;
    }
    var pending = _pushRegistration;
    if (pending == null &&
        _session['pushToken'] == token &&
        _session['pushVerified'] == true) {
      final completed = _session['pushRegistrationId'];
      if (completed is String) {
        // Finish cleanup if the process died after saving ACTIVE but before
        // clearing the encrypted native proof. A stale ID cannot clear a new one.
        await store.clearPushRegistration(requestId: completed);
        if (!_pushStillCurrent(generation, token)) return;
      }
      pushLinked = true;
      return;
    }
    pushLinked = false;
    if (pending != null && pending['token'] != token) {
      await store.clearPushRegistration(
        requestId: pending['requestId'] as String,
      );
      if (!_pushStillCurrent(generation, token)) return;
      _session.remove('pushRegistration');
      pending = null;
      _pushRetryAt = null;
    }
    if (pending == null) {
      pending = {'requestId': newRequestId(), 'token': token};
      _session['pushRegistration'] = pending;
      // Secure storage and native routing must be ready before a fast Pushy delivery.
      await _save();
      if (!_pushStillCurrent(generation, token)) return;
    }
    final id = pending['requestId'] as String;
    // A previous storage failure must never allow an unpersisted ID onto the wire.
    await _save();
    if (!_registrationStillCurrent(generation, token, id)) return;
    await store.setPushRegistration({'requestId': id, 'token': token});
    if (!_registrationStillCurrent(generation, token, id)) return;
    _notify();
    final proof = _latestPushStatus?.pushRegistrationProof;
    final canConfirm = proof?['requestId'] == id;
    final storedRetry = DateTime.tryParse(pending['retryAt'] as String? ?? '');
    if (_pushRetryBlocked ||
        (!canConfirm &&
            storedRetry != null &&
            DateTime.now().isBefore(storedRetry))) {
      return;
    }
    // A proof is useful even when the initial HTTP acknowledgement was lost.
    final Map<String, dynamic> response;
    try {
      response = await _request(
        canConfirm ? 'POST' : 'PUT',
        canConfirm
            ? '/api/devices/me/push-endpoint/confirm'
            : '/api/devices/me/push-endpoint',
        body: canConfirm
            ? {'requestId': id, 'nonce': proof!['nonce']}
            : {'requestId': id, 'token': token},
      );
    } on ApiFailure catch (failure) {
      if (((failure.status == 410 &&
                  failure.code == 'PUSH_REGISTRATION_EXPIRED') ||
              (failure.status == 409 &&
                  failure.code == 'PUSH_REGISTRATION_CONFLICT')) &&
          _registrationStillCurrent(generation, token, id)) {
        _session.remove('pushRegistration');
        _session.remove('pushToken');
        _session.remove('pushVerified');
        _session.remove('pushRegistrationId');
        _pushRetryAt = null;
        await _save();
        await store.clearPushRegistration(requestId: id);
        error = 'Nie potwierdzono odbioru na czas. Automatycznie ponowimy połączenie powiadomień.';
        return;
      }
      rethrow;
    }
    if (!_registrationStillCurrent(generation, token, id)) return;
    if (response['requestId'] == null) {
      throw const ApiFailure(
        'Serwer wymaga aktualizacji obsługi powiadomień. Spróbuj ponownie po aktualizacji serwera.',
      );
    }
    if (response['provider'] != 'PUSHY' || response['requestId'] != id) {
      throw const FormatException();
    }
    if (response['status'] == 'ACTIVE' && response['active'] == true) {
      final before = Map<String, dynamic>.from(_session);
      _session['pushToken'] = token;
      _session['pushVerified'] = true;
      _session['pushRegistrationId'] = id;
      _session.remove('pushRegistration');
      try {
        await _save();
      } catch (_) {
        if (generation == _sessionGeneration && hasSession && !pendingLeave) {
          _session = before;
        }
        rethrow;
      }
      if (!_pushStillCurrent(generation, token)) return;
      await store.clearPushRegistration(requestId: id);
      if (!_pushStillCurrent(generation, token)) return;
      _pushRetryAt = null;
      pushLinked = true;
      error = null;
    } else if (response['status'] == 'PENDING' && response['active'] == false) {
      final retry = response['retryAfterSeconds'];
      final expires = response['expiresAt'];
      if (retry is! int ||
          retry < 0 ||
          expires is! String ||
          DateTime.tryParse(expires) == null) {
        throw const FormatException();
      }
      pending['retryAt'] = DateTime.now()
          .add(Duration(seconds: retry))
          .toUtc()
          .toIso8601String();
      pending['expiresAt'] = expires;
      _session['pushRegistration'] = pending;
      await _save();
      error = null;
    } else {
      throw const FormatException();
    }
  }

  Future<void> _disablePushEndpoint(int generation) async {
    _session['pushDisablePending'] = true;
    await _save();
    if (_disposed || generation != _sessionGeneration || pendingLeave) return;
    await _request('DELETE', '/api/devices/me/push-endpoint');
    if (_disposed || generation != _sessionGeneration || pendingLeave) return;
    final before = Map<String, dynamic>.from(_session);
    _session.remove('pushToken');
    _session.remove('pushVerified');
    _session.remove('pushRegistrationId');
    _session.remove('pushRegistration');
    _session.remove('pushDisablePending');
    try {
      await _save();
    } catch (_) {
      if (generation == _sessionGeneration && hasSession && !pendingLeave) {
        _session = before;
      }
      rethrow;
    }
    _pushRetryAt = null;
  }

  static Duration _pushRetryDelay(Object failure) {
    if (failure is ApiFailure && failure.retryAfter != null) {
      return failure.retryAfter!;
    }
    const configured = int.fromEnvironment(
      'API_PUSH_RETRY_SECONDS',
      defaultValue: 15,
    );
    return Duration(seconds: configured.clamp(2, 300));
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

  bool _mergeNativeAlarms(PushStatus status) {
    final current = {for (final alarm in alarms) alarm.id: alarm};
    var changed = false;
    for (final value in status.schoolAlarms) {
      try {
        final alarm = SchoolAlarm.fromJson(value);
        if (alarm.schoolId != schoolId) continue;
        final before = current[alarm.id];
        if (before == null || alarm.revision > before.revision) {
          current[alarm.id] = before == null
              ? alarm
              : SchoolAlarm.fromJson({
                  ...alarm.toJson(),
                  'startedAt': before.startedAt.toUtc().toIso8601String(),
                  if (alarm.status == 'CANCELLED') 'message': before.message,
                  'triggeredByName':
                      alarm.triggeredByName ?? before.triggeredByName,
                });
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
    _rearmAlarmPresentationTimer();
    return changed;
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
      _rearmAlarmPresentationTimer();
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

  Future<void> _revoke({bool accessLost = false}) async {
    _revoking = true;
    ++_sessionGeneration;
    // Remove authority before asynchronous storage calls or another HTTP response.
    _session = {};
    initialized = true;
    membership = null;
    invitation = null;
    alarms = [];
    _alarmPresentationTimer?.cancel();
    _alarmPresentationTimer = null;
    _cancelledDisplayDuration = null;
    canManageAlarms = false;
    pushLinked = false;
    _pushRetryAt = null;
    testEventId = null;
    _testReceived = false;
    testMessage = null;
    commandMessage = null;
    online = false;
    lastSyncedAt = null;
    retryAt = null;
    _clockOffset = Duration.zero;
    if (accessLost) {
      accessRevocationCount++;
      error = 'Dostęp tego telefonu do szkoły został zakończony. Zeskanuj nowy kod, aby dołączyć ponownie.';
    }
    _notify();
    try {
      try {
        await store.clearMembership();
      } finally {
        await store.clear();
      }
    } finally {
      _revoking = false;
      _notify();
    }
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
    _alarmPresentationTimer?.cancel();
    _alarmPresentationTimer = null;
    ++_sessionGeneration;
    super.dispose();
  }
}
