import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/controller/connected_school_controller.dart';
import 'package:mobile/model/push_status.dart';
import 'package:mobile/model/school_membership.dart';
import 'package:mobile/model/school_role.dart';
import 'package:mobile/service/school_api.dart';

import '../support/connected_fakes.dart';

void main() {
  test(
    'fresh install requires a server preview and persists recovery before join',
    () async {
      final api = FakeSchoolApi();
      final store = FakeSessionStore();
      final controller = ConnectedSchoolController(api, store);
      addTearDown(controller.dispose);
      await controller.restore();
      expect(controller.membership, isNull);
      await controller.preview(testCode);
      expect(controller.invitation!.schoolId, testSchoolId);
      api.handler = (call) {
        if (call.path == '/api/devices/join') {
          expect(store.saved!['pendingJoin'], isNotNull);
          expect(call.token, isNull);
          expect(call.body!['requestId'], matches(RegExp(r'^[a-f0-9-]{36}$')));
          expect(call.body!['recoveryToken'], hasLength(43));
        }
        return api.defaults(call);
      };
      await controller.join(
        const SchoolMembership(
          schoolName: 'Szkoła testowa',
          role: SchoolRole.student,
        ),
      );
      expect(controller.hasSession, isTrue);
      expect(store.saved!['pendingJoin'], isNull);
      expect(store.nativeMembership!['apiBaseUrl'], testOrigin);
      expect(store.nativeMembership!['apiToken'], testToken);
    },
  );
  test(
    'lost join response retries the same durable body after process restart',
    () async {
      final api = FakeSchoolApi();
      final store = FakeSessionStore();
      final first = ConnectedSchoolController(api, store);
      await first.restore();
      await first.preview(testCode);
      api.handler = (call) {
        if (call.path == '/api/devices/join') throw const ApiFailure('offline');
        return api.defaults(call);
      };
      await first.join(
        const SchoolMembership(
          schoolName: 'Szkoła testowa',
          role: SchoolRole.student,
        ),
      );
      final original = api.calls.last.body;
      expect(first.pendingJoin, isTrue);
      first.dispose();
      api.handler = null;
      final second = ConnectedSchoolController(api, store);
      addTearDown(second.dispose);
      await second.restore();
      final repeated = api.calls
          .where((call) => call.path == '/api/devices/join')
          .last;
      expect(repeated.body, original);
      expect(second.hasSession, isTrue);
    },
  );
  test('failed durable save cannot send a join request', () async {
    final api = FakeSchoolApi();
    final store = FakeSessionStore();
    final c = ConnectedSchoolController(api, store);
    addTearDown(c.dispose);
    await c.restore();
    await c.preview(testCode);
    store.failSave = true;
    await c.join(
      const SchoolMembership(
        schoolName: 'Szkoła testowa',
        role: SchoolRole.student,
      ),
    );
    expect(
      api.calls.where((call) => call.path == '/api/devices/join'),
      isEmpty,
    );
    expect(c.hasSession, isFalse);
  });
  test(
    'cached membership remains available offline, 401 clears authority',
    () async {
      final api = FakeSchoolApi();
      final store = FakeSessionStore(savedSession(teacher: true));
      api.teacher = true;
      api.handler = (call) => throw const ApiFailure('offline');
      final c = ConnectedSchoolController(api, store);
      addTearDown(c.dispose);
      await c.restore();
      expect(c.membership!.firstName, 'Anna');
      expect(c.hasSession, isTrue);
      expect(c.online, isFalse);
      api.handler = (call) => throw const ApiFailure('revoked', status: 401);
      await c.refresh();
      expect(c.membership, isNull);
      expect(store.saved, isNull);
      expect(store.nativeMembership, isNull);
    },
  );
  test(
    'environment switch never sends the old bearer to a different origin',
    () async {
      final api = FakeSchoolApi()..origin = 'https://other.example';
      final store = FakeSessionStore(savedSession());
      final c = ConnectedSchoolController(api, store);
      addTearDown(c.dispose);
      await c.restore();
      expect(api.calls, isEmpty);
      expect(c.initialized, isFalse);
      expect(c.hasSession, isFalse);
      expect(store.saved!['origin'], testOrigin);
    },
  );
  test(
    'display-only cached membership does not prove server registration',
    () async {
      final store = FakeSessionStore({
        'version': 1,
        'origin': testOrigin,
        'membership': {'schoolName': 'Demo', 'role': 'student'},
      });
      final c = ConnectedSchoolController(FakeSchoolApi(), store);
      addTearDown(c.dispose);
      await c.restore();
      expect(c.membership, isNull);
      expect(c.hasSession, isFalse);
    },
  );
  test(
    'offline departure disables local routing but keeps revocation credentials',
    () async {
      final api = FakeSchoolApi();
      final store = FakeSessionStore(savedSession());
      final c = ConnectedSchoolController(api, store);
      await c.restore();
      api.handler = (call) {
        if (call.method == 'DELETE') throw const ApiFailure('offline');
        return api.defaults(call);
      };
      await c.leave();
      expect(c.pendingLeave, isTrue);
      expect(store.saved!['apiToken'], testToken);
      expect(store.nativeMembership, isNull);
      c.dispose();
      api.handler = null;
      final reopened = ConnectedSchoolController(api, store);
      addTearDown(reopened.dispose);
      await reopened.restore();
      expect(reopened.membership, isNull);
      expect(store.saved, isNull);
      expect(api.calls.last.method, 'DELETE');
    },
  );
  test(
    'push address sync is idempotent, rotates and disables the server endpoint',
    () async {
      final api = FakeSchoolApi();
      final store = FakeSessionStore(savedSession());
      final c = ConnectedSchoolController(api, store);
      addTearDown(c.dispose);
      await c.restore();
      const first = PushStatus(
        supported: true,
        enabled: true,
        registered: true,
        deviceToken: 'routing-token-first',
      );
      await c.syncPush(first);
      await c.syncPush(first);
      expect(
        api.calls.where((call) => call.path.endsWith('push-endpoint')),
        hasLength(1),
      );
      expect(c.pushLinked, isTrue);
      await c.syncPush(
        const PushStatus(
          supported: true,
          enabled: true,
          registered: true,
          deviceToken: 'routing-token-second',
        ),
      );
      expect(api.calls.last.body, {'token': 'routing-token-second'});
      await c.syncPush(const PushStatus(supported: true));
      expect(api.calls.last.method, 'DELETE');
      expect(c.pushLinked, isFalse);
    },
  );
  test(
    'self test is confirmed by its event id rather than a previous receipt',
    () async {
      final api = FakeSchoolApi();
      final c = ConnectedSchoolController(
        api,
        FakeSessionStore(savedSession()),
      );
      addTearDown(c.dispose);
      await c.restore();
      const push = PushStatus(
        supported: true,
        enabled: true,
        registered: true,
        deviceToken: 'routing-token-first',
      );
      await c.syncPush(push);
      await c.sendSelfTest();
      await c.syncPush(
        const PushStatus(
          supported: true,
          enabled: true,
          registered: true,
          deviceToken: 'routing-token-first',
          lastReceivedEventId: 'older-event',
          lastDeliveryResult: 'displayed',
        ),
      );
      expect(c.testMessage, contains('Czekamy'));
      await c.syncPush(
        const PushStatus(
          supported: true,
          enabled: true,
          registered: true,
          deviceToken: 'routing-token-first',
          lastReceivedEventId: testEventId,
          lastDeliveryResult: 'displayed',
        ),
      );
      expect(c.testMessage, contains('Telefon odebrał tę próbę'));
    },
  );
  test('a stale snapshot cannot resurrect a cancellation', () async {
    final api = FakeSchoolApi()
      ..alarms = [alarmData(status: 'CANCELLED', revision: 2)];
    final c = ConnectedSchoolController(api, FakeSessionStore(savedSession()));
    addTearDown(c.dispose);
    await c.restore();
    api.alarms = [alarmData()];
    await c.refresh();
    expect(c.currentAlarm!.revision, 2);
    expect(c.currentAlarm!.status, 'CANCELLED');
  });
  test(
    'a pending refresh cannot reinstall native membership after departure',
    () async {
      final api = FakeSchoolApi();
      final store = FakeSessionStore(savedSession());
      final c = ConnectedSchoolController(api, store);
      addTearDown(c.dispose);
      await c.restore();
      final delayed = Completer<Map<String, dynamic>>();
      api.handler = (call) =>
          call.method == 'GET' && call.path == '/api/devices/me'
          ? delayed.future
          : api.defaults(call);
      final refresh = c.refresh();
      await Future<void>.delayed(Duration.zero);
      await c.leave();
      delayed.complete(
        api.defaults(ApiCall('GET', '/api/devices/me', null, testToken)),
      );
      await refresh;
      expect(store.nativeMembership, isNull);
      expect(c.hasSession, isFalse);
    },
  );
  test('failed school command reuses its request id and successful retry clears it', () async {
    final api = FakeSchoolApi(teacher: true);
    final store = FakeSessionStore(savedSession(teacher: true));
    final c = ConnectedSchoolController(api, store);
    addTearDown(c.dispose);
    await c.restore();
    var fail = true;
    api.handler = (call) {
      if (call.path == '/api/alarms/test' && fail) {
        throw const ApiFailure('timeout');
      }
      return api.defaults(call);
    };
    await c.startAlarm();
    final first = api.calls.last.body;
    expect(store.saved!['startRequestId'], isNotNull);
    fail = false;
    await c.startAlarm();
    final commands = api.calls.where((call) => call.path == '/api/alarms/test');
    expect(commands.last.body, first);
    expect(store.saved!['startRequestId'], isNull);
  });
  test('resume checks an uncertain alarm command with GET and never starts a new alarm', () async {
    const requestId = '55555555-5555-4555-8555-555555555555';
    final api = FakeSchoolApi(teacher: true);
    final store = FakeSessionStore({
      ...savedSession(teacher: true),
      'startRequestId': requestId,
    });
    api.handler = (call) => call.path == '/api/alarms/commands/$requestId'
        ? {'alarmId': testAlarmId, 'queuedRecipients': 3}
        : api.defaults(call);
    final c = ConnectedSchoolController(api, store);
    addTearDown(c.dispose);
    await c.restore();
    expect(c.pendingAlarmCommand, isFalse);
    expect(api.calls.where((call) => call.method == 'POST'), isEmpty);
  });
  test('an unknown durable command waits for an explicit user retry', () async {
    const requestId = '55555555-5555-4555-8555-555555555555';
    final api = FakeSchoolApi(teacher: true);
    final store = FakeSessionStore({
      ...savedSession(teacher: true),
      'startRequestId': requestId,
    });
    api.handler = (call) {
      if (call.path.contains('/commands/')) {
        throw const ApiFailure(
          'not saved',
          status: 404,
          code: 'ALARM_COMMAND_NOT_FOUND',
        );
      }
      return api.defaults(call);
    };
    final c = ConnectedSchoolController(api, store);
    addTearDown(c.dispose);
    await c.restore();
    expect(c.pendingAlarmCommand, isTrue);
    expect(api.calls.where((call) => call.method == 'POST'), isEmpty);
    await c.retryAlarmCommand();
    expect(
      api.calls.where((call) => call.path == '/api/alarms/test').single.body,
      {'requestId': requestId},
    );
  });
  test('revoked join recovery lets the user scan a new invitation', () async {
    final api = FakeSchoolApi();
    final store = FakeSessionStore();
    final c = ConnectedSchoolController(api, store);
    addTearDown(c.dispose);
    await c.restore();
    await c.preview(testCode);
    api.handler = (call) {
      if (call.path == '/api/devices/join') {
        throw const ApiFailure(
          'revoked',
          status: 409,
          code: 'JOIN_ATTEMPT_REVOKED',
        );
      }
      return api.defaults(call);
    };
    await c.join(
      const SchoolMembership(
        schoolName: 'Szkoła testowa',
        role: SchoolRole.student,
      ),
    );
    expect(c.pendingJoin, isFalse);
    expect(c.hasSession, isFalse);
    expect(c.invitation, isNull);
    await c.preview(testCode);
    expect(c.invitation, isNotNull);
  });
  test(
    'native cancellation changes the school view even while API is offline',
    () async {
      final api = FakeSchoolApi()..alarms = [alarmData()];
      final c = ConnectedSchoolController(
        api,
        FakeSessionStore(savedSession()),
      );
      addTearDown(c.dispose);
      await c.restore();
      api.handler = (call) => throw const ApiFailure('offline');
      await c.syncPush(
        PushStatus(
          supported: true,
          enabled: true,
          registered: true,
          deviceToken: 'routing-token-first',
          schoolAlarms: [alarmData(status: 'CANCELLED', revision: 2)],
        ),
      );
      expect(c.currentAlarm!.status, 'CANCELLED');
      expect(c.alarmActive, isFalse);
    },
  );
  test(
    'updated student role drops cached teacher names and authority',
    () async {
      final api = FakeSchoolApi();
      final c = ConnectedSchoolController(
        api,
        FakeSessionStore(savedSession(teacher: true)),
      );
      addTearDown(c.dispose);
      await c.restore();
      expect(c.membership!.role, SchoolRole.student);
      expect(c.membership!.firstName, isNull);
      expect(c.canManageAlarms, isFalse);
    },
  );
}
