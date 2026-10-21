import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/controller/connected_school_controller.dart';
import 'package:mobile/model/push_status.dart';
import 'package:mobile/service/school_api.dart';

import '../support/connected_fakes.dart';

const _route = 'routing-address';
const _oldId = '66666666-6666-4666-8666-666666666666';
final _nonce = List.filled(43, 'n').join();

PushStatus _status({String token = _route, String? proofId}) => PushStatus(
  supported: true,
  enabled: true,
  registered: true,
  deviceToken: token,
  pushRegistrationProof: proofId == null
      ? null
      : {'requestId': proofId, 'nonce': _nonce},
);

Map<String, dynamic> _pending(String id) => {
  'provider': 'PUSHY',
  'active': false,
  'status': 'PENDING',
  'requestId': id,
  'expiresAt': DateTime.now()
      .toUtc()
      .add(const Duration(minutes: 2))
      .toIso8601String(),
  'retryAfterSeconds': 30,
};

Iterable<ApiCall> _bindings(FakeSchoolApi api) => api.calls.where(
  (call) => call.path.startsWith('/api/devices/me/push-endpoint'),
);

Future<void> _flush() async {
  for (var i = 0; i < 15; i++) {
    await Future<void>.delayed(Duration.zero);
  }
}

void main() {
  test('a lost opt-out acknowledgement is finished before cached receiver can be linked again', () async {
    final store = FakeSessionStore({
      ...savedSession(),
      'pushToken': _route,
      'pushVerified': true,
      'pushRegistrationId': _oldId,
    });
    final api = FakeSchoolApi();
    final first = ConnectedSchoolController(api, store);
    await first.restore();
    api.handler = (call) {
      if (call.method == 'DELETE') {
        expect(store.saved!['pushDisablePending'], isTrue);
        throw const ApiFailure('timeout');
      }
      return api.defaults(call);
    };
    await first.syncPush(const PushStatus(supported: true));
    expect(first.pushLinked, isFalse);
    expect(store.saved!['pushDisablePending'], isTrue);
    first.dispose();
    api.handler = (call) => call.method == 'PUT'
        ? _pending(call.body!['requestId'] as String)
        : api.defaults(call);
    final reopened = ConnectedSchoolController(api, store);
    addTearDown(reopened.dispose);
    await reopened.restore();
    await reopened.syncPush(_status());
    expect(reopened.pushLinked, isFalse);
    expect(reopened.pendingPushRegistration, isTrue);
    expect(_bindings(api).map((call) => call.method), [
      'DELETE',
      'DELETE',
      'PUT',
    ]);
    expect(store.saved!['pushDisablePending'], isNull);
    expect(store.saved!['pushToken'], isNull);
  });

  test(
    'restore never enables a disabled receiver just to resume pending proof',
    () async {
      final store = _ReceiverDisabledStore({
        ...savedSession(),
        'pushRegistration': {'requestId': _oldId, 'token': _route},
      });
      final c = ConnectedSchoolController(FakeSchoolApi(), store);
      addTearDown(c.dispose);
      await c.restore();
      expect(c.initialized, isTrue);
      expect(c.hasSession, isTrue);
      expect(c.pendingPushRegistration, isTrue);
      expect(store.setPendingCalls, 0);
      await c.syncPush(const PushStatus(supported: true));
      expect(c.hasSession, isTrue);
      expect(c.pendingPushRegistration, isFalse);
      expect(c.pushLinked, isFalse);
      expect(store.setPendingCalls, 0);
    },
  );

  test(
    'restart finishes native proof cleanup after ACTIVE was already saved',
    () async {
      final store = FakeSessionStore({
        ...savedSession(),
        'pushToken': _route,
        'pushVerified': true,
        'pushRegistrationId': _oldId,
      })..nativePushRegistration = {'requestId': _oldId, 'token': _route};
      final api = FakeSchoolApi();
      final c = ConnectedSchoolController(api, store);
      addTearDown(c.dispose);
      await c.restore();
      await c.syncPush(_status(proofId: _oldId));
      expect(c.pushLinked, isTrue);
      expect(store.nativePushRegistration, isNull);
      expect(store.clearedPushRegistrations.last, _oldId);
      expect(_bindings(api), isEmpty);
    },
  );

  test('binding saves request and native receiver before HTTP; proof activates silently', () async {
    final api = FakeSchoolApi();
    final store = FakeSessionStore(savedSession());
    final c = ConnectedSchoolController(api, store);
    addTearDown(c.dispose);
    await c.restore();
    api.handler = (call) {
      if (call.path.endsWith('/push-endpoint')) {
        final id = call.body!['requestId'] as String;
        expect(store.saved!['pushRegistration'], {
          'requestId': id,
          'token': _route,
        });
        expect(store.nativePushRegistration, {
          'requestId': id,
          'token': _route,
        });
        return _pending(id);
      }
      return api.defaults(call);
    };
    await c.syncPush(_status());
    final id = store.nativePushRegistration!['requestId'] as String;
    expect(c.pendingPushRegistration, isTrue);
    expect(c.pushLinked, isFalse);
    expect(store.saved!['pushToken'], isNull);
    await c.syncPush(_status());
    expect(
      _bindings(api),
      hasLength(1),
      reason: 'server retry interval prevents 2-second PUT polling',
    );
    await c.syncPush(_status(proofId: id));
    expect(_bindings(api).last.body, {'requestId': id, 'nonce': _nonce});
    expect(c.pushLinked, isTrue);
    expect(store.saved!['pushToken'], _route);
    expect(store.saved!['pushVerified'], isTrue);
    expect(c.pendingPushRegistration, isFalse);
    expect(store.nativePushRegistration, isNull);
    expect(store.clearedPushRegistrations.last, id);
    expect(
      api.calls.where((call) => call.path.endsWith('/push-tests')),
      isEmpty,
    );
    expect(store.applied, isEmpty);
  });

  test('fast proof arriving before initial HTTP response is automatically confirmed', () async {
    final api = FakeSchoolApi();
    final store = FakeSessionStore(savedSession());
    final c = ConnectedSchoolController(api, store);
    addTearDown(c.dispose);
    await c.restore();
    final initial = Completer<Map<String, dynamic>>();
    api.handler = (call) => call.path.endsWith('/push-endpoint')
        ? initial.future
        : api.defaults(call);
    final first = c.syncPush(_status());
    await _flush();
    final id = store.nativePushRegistration!['requestId'] as String;
    await c.syncPush(_status(proofId: id));
    initial.complete(_pending(id));
    await first;
    await _flush();
    expect(c.pushLinked, isTrue);
    expect(_bindings(api).map((call) => call.method), ['PUT', 'POST']);
  });

  test('pending request and early proof survive a process restart', () async {
    final api = FakeSchoolApi();
    final store = FakeSessionStore(savedSession());
    final first = ConnectedSchoolController(api, store);
    await first.restore();
    api.handler = (call) => call.path.endsWith('/push-endpoint')
        ? _pending(call.body!['requestId'] as String)
        : api.defaults(call);
    await first.syncPush(_status());
    final id = store.nativePushRegistration!['requestId'] as String;
    first.dispose();
    final reopened = ConnectedSchoolController(api, store);
    addTearDown(reopened.dispose);
    await reopened.restore();
    expect(store.nativePushRegistration!['requestId'], id);
    await reopened.syncPush(_status(proofId: id));
    expect(reopened.pushLinked, isTrue);
    expect(_bindings(api).where((call) => call.method == 'PUT'), hasLength(1));
  });

  test('lost initial acknowledgement reuses durable ID and native proof after restart', () async {
    final api = FakeSchoolApi();
    final store = FakeSessionStore(savedSession());
    final first = ConnectedSchoolController(api, store);
    await first.restore();
    api.handler = (call) {
      if (call.path.endsWith('/push-endpoint')) {
        throw const ApiFailure('timeout');
      }
      return api.defaults(call);
    };
    await first.syncPush(_status());
    final id = store.nativePushRegistration!['requestId'] as String;
    expect(first.hasSession, isTrue);
    await first.syncPush(_status());
    expect(_bindings(api), hasLength(1));
    first.dispose();
    final reopened = ConnectedSchoolController(api, store);
    addTearDown(reopened.dispose);
    await reopened.restore();
    await reopened.syncPush(_status(proofId: id));
    expect(reopened.pushLinked, isTrue);
    expect(_bindings(api).last.body!['requestId'], id);
  });

  test('lost confirmation acknowledgement retries same proof without a new binding', () async {
    final api = FakeSchoolApi();
    final store = FakeSessionStore(savedSession());
    final first = ConnectedSchoolController(api, store);
    await first.restore();
    var failConfirmation = true;
    api.handler = (call) {
      if (call.path.endsWith('/push-endpoint')) {
        return _pending(call.body!['requestId'] as String);
      }
      if (call.path.endsWith('/confirm') && failConfirmation) {
        throw const ApiFailure('timeout');
      }
      return api.defaults(call);
    };
    await first.syncPush(_status());
    final id = store.nativePushRegistration!['requestId'] as String;
    await first.syncPush(_status(proofId: id));
    expect(store.saved!['pushRegistration'], isNotNull);
    expect(first.pushLinked, isFalse);
    first.dispose();
    failConfirmation = false;
    final reopened = ConnectedSchoolController(api, store);
    addTearDown(reopened.dispose);
    await reopened.restore();
    await reopened.syncPush(_status(proofId: id));
    expect(reopened.pushLinked, isTrue);
    expect(_bindings(api).where((call) => call.method == 'PUT'), hasLength(1));
    expect(
      _bindings(api)
          .where((call) => call.method == 'POST')
          .map((call) => call.body),
      everyElement({'requestId': id, 'nonce': _nonce}),
    );
  });

  for (final failure in [
    const ApiFailure('expired', status: 410, code: 'PUSH_REGISTRATION_EXPIRED'),
    const ApiFailure(
      'owner changed',
      status: 409,
      code: 'PUSH_REGISTRATION_CONFLICT',
    ),
  ]) {
    test(
      '${failure.code} retires only matching pending request and starts a new one',
      () async {
        final api = FakeSchoolApi();
        final store = FakeSessionStore(savedSession());
        final c = ConnectedSchoolController(api, store);
        addTearDown(c.dispose);
        await c.restore();
        var reject = true;
        api.handler = (call) {
          if (call.path.endsWith('/push-endpoint')) {
            return _pending(call.body!['requestId'] as String);
          }
          if (call.path.endsWith('/confirm') && reject) throw failure;
          return api.defaults(call);
        };
        await c.syncPush(_status());
        final id = store.nativePushRegistration!['requestId'] as String;
        await c.syncPush(_status(proofId: id));
        expect(c.hasSession, isTrue);
        expect(c.pendingPushRegistration, isFalse);
        expect(store.nativePushRegistration, isNull);
        reject = false;
        await c.syncPush(_status(proofId: id));
        expect(store.nativePushRegistration!['requestId'], isNot(id));
        expect(_bindings(api).last.method, 'PUT');
      },
    );
  }

  test(
    'a proof for an earlier request or SDK token cannot confirm a new route',
    () async {
      final api = FakeSchoolApi();
      final store = FakeSessionStore(savedSession());
      final c = ConnectedSchoolController(api, store);
      addTearDown(c.dispose);
      await c.restore();
      api.handler = (call) => call.path.endsWith('/push-endpoint')
          ? _pending(call.body!['requestId'] as String)
          : api.defaults(call);
      await c.syncPush(_status());
      final firstId = store.nativePushRegistration!['requestId'] as String;
      await c.syncPush(_status(token: 'rotated-route', proofId: firstId));
      expect(_bindings(api).where((call) => call.method == 'POST'), isEmpty);
      expect(store.nativePushRegistration!['token'], 'rotated-route');
      expect(store.nativePushRegistration!['requestId'], isNot(firstId));
      expect(store.clearedPushRegistrations, contains(firstId));
    },
  );

  test('opt-out during verification does not reactivate and deletes pending server binding', () async {
    final api = FakeSchoolApi();
    final store = FakeSessionStore(savedSession());
    final c = ConnectedSchoolController(api, store);
    addTearDown(c.dispose);
    await c.restore();
    final initial = Completer<Map<String, dynamic>>();
    api.handler = (call) =>
        call.method == 'PUT' ? initial.future : api.defaults(call);
    final first = c.syncPush(_status());
    await _flush();
    final id = store.nativePushRegistration!['requestId'] as String;
    await c.syncPush(const PushStatus(supported: true));
    initial.complete({
      'provider': 'PUSHY',
      'requestId': id,
      'status': 'ACTIVE',
      'active': true,
    });
    await first;
    await _flush();
    expect(c.pushLinked, isFalse);
    expect(c.pendingPushRegistration, isFalse);
    expect(store.nativePushRegistration, isNull);
    expect(store.saved!['pushToken'], isNull);
    expect(_bindings(api).map((call) => call.method), ['PUT', 'DELETE']);
  });

  test(
    'late active response cannot restore authority after leaving school',
    () async {
      final api = FakeSchoolApi();
      final store = FakeSessionStore(savedSession());
      final c = ConnectedSchoolController(api, store);
      addTearDown(c.dispose);
      await c.restore();
      final initial = Completer<Map<String, dynamic>>();
      api.handler = (call) =>
          call.method == 'PUT' ? initial.future : api.defaults(call);
      final binding = c.syncPush(_status());
      await _flush();
      final id = store.nativePushRegistration!['requestId'] as String;
      final leave = c.leave();
      await _flush();
      initial.complete({
        'provider': 'PUSHY',
        'requestId': id,
        'status': 'ACTIVE',
        'active': true,
      });
      await Future.wait([binding, leave]);
      expect(c.hasSession, isFalse);
      expect(c.pushLinked, isFalse);
      expect(store.saved, isNull);
      expect(store.nativePushRegistration, isNull);
    },
  );

  test('failed secure save never sends registration even when the next poll retries', () async {
    final api = FakeSchoolApi();
    final store = FakeSessionStore(savedSession());
    final c = ConnectedSchoolController(api, store);
    addTearDown(c.dispose);
    await c.restore();
    store.failSave = true;
    await c.syncPush(_status());
    await c.syncPush(_status());
    expect(_bindings(api), isEmpty);
    expect(store.nativePushRegistration, isNull);
    expect(c.hasSession, isTrue);
    expect(c.pushLinked, isFalse);
  });

  test('failed active persistence retains the pending ID for safe confirmation retry', () async {
    final api = FakeSchoolApi();
    final store = FakeSessionStore(savedSession());
    final first = ConnectedSchoolController(api, store);
    await first.restore();
    api.handler = (call) {
      if (call.method == 'PUT') {
        return _pending(call.body!['requestId'] as String);
      }
      if (call.path.endsWith('/confirm')) store.failSave = true;
      return api.defaults(call);
    };
    await first.syncPush(_status());
    final id = store.nativePushRegistration!['requestId'] as String;
    await first.syncPush(_status(proofId: id));
    expect(first.pendingPushRegistration, isTrue);
    expect(first.pushLinked, isFalse);
    expect(store.saved!['pushRegistration']['requestId'], id);
    first.dispose();
    store.failSave = false;
    api.handler = null;
    final reopened = ConnectedSchoolController(api, store);
    addTearDown(reopened.dispose);
    await reopened.restore();
    await reopened.syncPush(_status(proofId: id));
    expect(reopened.pushLinked, isTrue);
  });

  test('server permission error keeps school membership and does not claim success', () async {
    final api = FakeSchoolApi();
    final store = FakeSessionStore(savedSession());
    final c = ConnectedSchoolController(api, store);
    addTearDown(c.dispose);
    await c.restore();
    api.handler = (call) => call.method == 'PUT'
        ? throw const ApiFailure('unavailable', status: 403)
        : api.defaults(call);
    await c.syncPush(_status());
    expect(c.hasSession, isTrue);
    expect(c.accessRevocationCount, 0);
    expect(c.pendingPushRegistration, isTrue);
    expect(c.pushLinked, isFalse);
  });

  test('wrong response request ID never marks pending token active', () async {
    final api = FakeSchoolApi();
    final store = FakeSessionStore(savedSession());
    final c = ConnectedSchoolController(api, store);
    addTearDown(c.dispose);
    await c.restore();
    api.handler = (call) => call.method == 'PUT'
        ? {
            'provider': 'PUSHY',
            'requestId': _oldId,
            'status': 'ACTIVE',
            'active': true,
          }
        : api.defaults(call);
    await c.syncPush(_status());
    expect(c.pushLinked, isFalse);
    expect(c.pendingPushRegistration, isTrue);
    expect(store.saved!['pushToken'], isNull);
  });
}

class _ReceiverDisabledStore extends FakeSessionStore {
  _ReceiverDisabledStore(super.value);
  int setPendingCalls = 0;
  @override
  Future<void> setPushRegistration(Map<String, dynamic> value) async {
    setPendingCalls++;
    throw StateError('receiver disabled');
  }
}
