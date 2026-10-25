import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/controller/connected_school_controller.dart';
import 'package:mobile/model/push_status.dart';
import 'package:mobile/model/school_membership.dart';
import 'package:mobile/model/school_role.dart';
import 'package:mobile/service/school_api.dart';

import '../support/connected_fakes.dart';

void main() {
  testWidgets(
    'binding failure keeps its minimum retry deadline even after an intervening event',
    (tester) async {
      final api = FakeSchoolApi();
      final controller = ConnectedSchoolController(
        api,
        FakeSessionStore(savedSession()),
        now: tester.binding.clock.now,
        retryJitter: () => 0,
      );
      await controller.restore();
      var attempts = 0;
      api.handler = (call) {
        if (call.method == 'PUT' &&
            call.path.endsWith('/push-endpoint') &&
            ++attempts == 1) {
          throw const ApiFailure('unavailable', status: 503);
        }
        return api.defaults(call);
      };
      await controller.syncPush(
        const PushStatus(
          supported: true,
          enabled: true,
          registered: true,
          deviceToken: 'binding-route',
        ),
      );
      expect(attempts, 1);
      await tester.pump(const Duration(seconds: 1));
      await controller.synchronize();
      await tester.pump(const Duration(seconds: 13));
      expect(attempts, 1);
      await tester.pump(const Duration(seconds: 1));
      expect(attempts, 2);
      expect(controller.pushLinked, isTrue);
      controller.dispose();
    },
  );

  testWidgets(
    'an event during a rate-limited durable join preserves its retry timer',
    (tester) async {
      final api = FakeSchoolApi();
      final controller = ConnectedSchoolController(
        api,
        FakeSessionStore(),
        now: tester.binding.clock.now,
        retryJitter: () => 0,
      );
      await controller.restore();
      await controller.preview(testCode);
      var attempts = 0;
      api.handler = (call) {
        if (call.path == '/api/devices/join' && ++attempts == 1) {
          throw const ApiFailure(
            'limited',
            status: 429,
            retryAfter: Duration(seconds: 20),
          );
        }
        return api.defaults(call);
      };
      await controller.join(
        const SchoolMembership(
          schoolName: 'Szkoła testowa',
          role: SchoolRole.student,
        ),
      );
      await tester.pump(const Duration(seconds: 1));
      await controller.synchronize();
      await tester.pump(const Duration(seconds: 18));
      expect(attempts, 1);
      await tester.pump(const Duration(seconds: 1));
      expect(attempts, 2);
      expect(controller.hasSession, isTrue);
      controller.dispose();
    },
  );

  testWidgets(
    'successful recovery resets the budget for a later independent failure',
    (tester) async {
      final api = FakeSchoolApi();
      final controller = ConnectedSchoolController(
        api,
        FakeSessionStore(savedSession()),
        now: tester.binding.clock.now,
        retryJitter: () => 0,
      );
      await controller.restore();
      for (var cycle = 0; cycle < 8; cycle++) {
        var failed = false;
        api.handler = (call) {
          if (!failed) {
            failed = true;
            throw const ApiFailure('offline');
          }
          return api.defaults(call);
        };
        await controller.refresh(manual: false);
        expect(controller.online, isFalse);
        await tester.pump(const Duration(seconds: 2));
        expect(controller.online, isTrue, reason: 'recovery cycle $cycle');
      }
      controller.dispose();
    },
  );

  testWidgets(
    'manual refresh without connectivity never leaves a spinning button',
    (tester) async {
      final api = FakeSchoolApi();
      final controller = ConnectedSchoolController(
        api,
        FakeSessionStore(savedSession()),
        now: tester.binding.clock.now,
      );
      await controller.restore();
      final requests = api.calls.length;
      controller.setNetworkAvailable(false);
      await controller.refresh();
      expect(controller.refreshing, isFalse);
      expect(api.calls.length, requests);
      controller.setNetworkAvailable(true);
      await controller.synchronize();
      expect(api.calls.length, requests + 2);
      controller.dispose();
    },
  );

  test('concurrent hints share one follow-up and only manual refresh shows progress', () async {
    final api = FakeSchoolApi();
    final controller = ConnectedSchoolController(
      api,
      FakeSessionStore(savedSession()),
    );
    addTearDown(controller.dispose);
    await controller.restore();
    api.calls.clear();
    final delayed = Completer<Map<String, dynamic>>();
    api.handler = (call) =>
        call.path == '/api/devices/me' && api.calls.length == 1
        ? delayed.future
        : api.defaults(call);
    final first = controller.refresh(manual: false);
    expect(controller.refreshing, isFalse);
    for (var i = 0; i < 20; i++) {
      unawaited(controller.refresh(manual: false));
    }
    final manual = controller.refresh();
    expect(controller.refreshing, isTrue);
    delayed.complete(
      api.defaults(ApiCall('GET', '/api/devices/me', null, testToken)),
    );
    await Future.wait([first, manual]);
    expect(
      api.calls.where((call) => call.path == '/api/devices/me'),
      hasLength(2),
    );
    expect(controller.refreshing, isFalse);
  });

  testWidgets(
    'a queued manual refresh recovers after the automatic request fails',
    (tester) async {
      final api = FakeSchoolApi();
      final controller = ConnectedSchoolController(
        api,
        FakeSessionStore(savedSession()),
        now: tester.binding.clock.now,
        retryJitter: () => 0,
      );
      await controller.restore();
      var attempts = 0;
      final delayed = Completer<Map<String, dynamic>>();
      api.handler = (call) {
        if (call.path == '/api/devices/me' && ++attempts == 1) {
          return delayed.future;
        }
        return api.defaults(call);
      };
      final automatic = controller.refresh(manual: false);
      final manual = controller.refresh();
      delayed.completeError(const ApiFailure('offline'));
      await Future.wait([automatic, manual]);
      await tester.pump();
      controller.dispose();

      expect(attempts, 2);
      expect(controller.online, isTrue);
      expect(controller.error, isNull);
      expect(controller.refreshing, isFalse);
    },
  );

  testWidgets(
    'a queued manual refresh makes only one immediate followup on persistent failure',
    (tester) async {
      final api = FakeSchoolApi();
      final controller = ConnectedSchoolController(
        api,
        FakeSessionStore(savedSession()),
        now: tester.binding.clock.now,
        retryJitter: () => 0,
      );
      await controller.restore();
      var attempts = 0;
      final delayed = Completer<Map<String, dynamic>>();
      api.handler = (call) {
        if (call.path == '/api/devices/me') {
          attempts++;
          if (attempts == 1) return delayed.future;
          throw const ApiFailure('still offline');
        }
        return api.defaults(call);
      };
      final automatic = controller.refresh(manual: false);
      final manual = controller.refresh();
      delayed.completeError(const ApiFailure('offline'));
      await Future.wait([automatic, manual]);
      await tester.pump();
      controller.dispose();

      expect(attempts, 2);
      expect(controller.online, isFalse);
      expect(controller.error, 'still offline');
      expect(controller.refreshing, isFalse);
    },
  );

  testWidgets(
    'a slow queued manual refresh replaces the old automatic retry timer',
    (tester) async {
      final api = FakeSchoolApi();
      final controller = ConnectedSchoolController(
        api,
        FakeSessionStore(savedSession()),
        now: tester.binding.clock.now,
        retryJitter: () => 0,
      );
      await controller.restore();
      var attempts = 0;
      final first = Completer<Map<String, dynamic>>();
      final followup = Completer<Map<String, dynamic>>();
      api.handler = (call) {
        if (call.path == '/api/devices/me') {
          attempts++;
          if (attempts == 1) return first.future;
          if (attempts == 2) return followup.future;
          throw const ApiFailure('still offline');
        }
        return api.defaults(call);
      };
      final automatic = controller.refresh(manual: false);
      final manual = controller.refresh();
      first.completeError(const ApiFailure('offline'));
      await tester.pump();
      expect(attempts, 2);
      await tester.pump(const Duration(seconds: 3));
      followup.completeError(const ApiFailure('still offline'));
      await Future.wait([automatic, manual]);
      await tester.pump();
      controller.dispose();

      expect(attempts, 2);
      expect(controller.online, isFalse);
      expect(controller.refreshing, isFalse);
    },
  );

  testWidgets(
    'a queued manual refresh respects Retry-After before its real followup',
    (tester) async {
      final api = FakeSchoolApi();
      final controller = ConnectedSchoolController(
        api,
        FakeSessionStore(savedSession()),
        now: tester.binding.clock.now,
        retryJitter: () => 0,
      );
      await controller.restore();
      var attempts = 0;
      final delayed = Completer<Map<String, dynamic>>();
      api.handler = (call) {
        if (call.path == '/api/devices/me' && ++attempts == 1) {
          return delayed.future;
        }
        return api.defaults(call);
      };
      final automatic = controller.refresh(manual: false);
      final manual = controller.refresh();
      delayed.completeError(
        const ApiFailure(
          'limited',
          status: 429,
          retryAfter: Duration(seconds: 10),
        ),
      );
      await Future.wait([automatic, manual]);
      expect(attempts, 1);
      await tester.pump(const Duration(seconds: 9));
      expect(attempts, 1);
      await tester.pump(const Duration(seconds: 1));
      controller.dispose();

      expect(attempts, 2);
      expect(controller.online, isTrue);
      expect(controller.error, isNull);
      expect(controller.refreshing, isFalse);
    },
  );

  testWidgets(
    'failed sync retries exponentially, stops at the bound and restarts on an event',
    (tester) async {
      final api = FakeSchoolApi();
      final controller = ConnectedSchoolController(
        api,
        FakeSessionStore(savedSession()),
        now: tester.binding.clock.now,
        retryJitter: () => 0,
      );
      await controller.restore();
      api.calls.clear();
      api.handler = (_) => throw const ApiFailure('offline');
      await controller.refresh(manual: false);
      expect(api.calls, hasLength(1));
      await tester.pump(const Duration(seconds: 1));
      expect(api.calls, hasLength(1));
      await tester.pump(const Duration(seconds: 1));
      expect(api.calls, hasLength(2));
      for (final seconds in [4, 8, 16, 32, 60]) {
        await tester.pump(Duration(seconds: seconds));
      }
      expect(api.calls, hasLength(7));
      await tester.pump(const Duration(hours: 1));
      expect(api.calls, hasLength(7));
      api.handler = null;
      await controller.synchronize();
      expect(controller.online, isTrue);
      final requests = api.calls.length;
      await tester.pump(const Duration(minutes: 5));
      expect(api.calls.length, requests);
      controller.dispose();
    },
  );

  testWidgets(
    'Retry-After and paused lifecycle delay pending work without polling',
    (tester) async {
      final api = FakeSchoolApi();
      final controller = ConnectedSchoolController(
        api,
        FakeSessionStore(savedSession()),
        now: tester.binding.clock.now,
        retryJitter: () => 0,
      );
      await controller.restore();
      api.calls.clear();
      api.handler = (_) => throw const ApiFailure(
        'limited',
        status: 429,
        retryAfter: Duration(seconds: 20),
      );
      await controller.refresh(manual: false);
      await tester.pump(const Duration(seconds: 19));
      expect(api.calls, hasLength(1));
      controller.setActive(false);
      await tester.pump(const Duration(minutes: 2));
      expect(api.calls, hasLength(1));
      api.handler = null;
      controller.setActive(true);
      await controller.synchronize();
      expect(api.calls, hasLength(3));
      controller.dispose();
      await tester.pump(const Duration(minutes: 5));
      expect(api.calls, hasLength(3));
    },
  );

  testWidgets(
    'pending join automatically retries the same durable request and then becomes idle',
    (tester) async {
      final api = FakeSchoolApi();
      final store = FakeSessionStore();
      final controller = ConnectedSchoolController(
        api,
        store,
        now: tester.binding.clock.now,
        retryJitter: () => 0,
      );
      await controller.restore();
      await controller.preview(testCode);
      var offline = true;
      api.handler = (call) {
        if (call.path == '/api/devices/join' && offline) {
          throw const ApiFailure('offline');
        }
        return api.defaults(call);
      };
      await controller.join(
        const SchoolMembership(
          schoolName: 'Szkoła testowa',
          role: SchoolRole.student,
        ),
      );
      final request = api.calls.last.body;
      expect(controller.pendingJoin, isTrue);
      offline = false;
      await tester.pump(const Duration(seconds: 2));
      await tester.pump();
      expect(controller.hasSession, isTrue);
      expect(controller.pendingJoin, isFalse);
      expect(
        api.calls.where((call) => call.path == '/api/devices/join').last.body,
        request,
      );
      final requests = api.calls.length;
      await tester.pump(const Duration(minutes: 5));
      expect(api.calls.length, requests);
      controller.dispose();
    },
  );

  testWidgets('received self test stops all status checks permanently', (
    tester,
  ) async {
    final api = FakeSchoolApi();
    final store = FakeSessionStore(savedSession());
    final controller = ConnectedSchoolController(
      api,
      store,
      now: tester.binding.clock.now,
    );
    await controller.restore();
    const status = PushStatus(
      supported: true,
      enabled: true,
      registered: true,
      deviceToken: 'test-route',
    );
    await controller.syncPush(status);
    await controller.sendSelfTest();
    await controller.syncPush(
      const PushStatus(
        supported: true,
        enabled: true,
        registered: true,
        deviceToken: 'test-route',
        lastReceivedEventId: testEventId,
        lastDeliveryResult: 'displayed',
      ),
    );
    final requests = api.calls.length;
    await tester.pump(const Duration(minutes: 5));
    await controller.pollTest();
    expect(api.calls.length, requests);
    expect(store.saved!['pendingSelfTest'], isNull);
    controller.dispose();
  });

  testWidgets('self test status checks stop after terminal failure or expiry', (
    tester,
  ) async {
    final api = FakeSchoolApi();
    final controller = ConnectedSchoolController(
      api,
      FakeSessionStore(savedSession()),
      now: tester.binding.clock.now,
    );
    await controller.restore();
    await controller.syncPush(
      const PushStatus(
        supported: true,
        enabled: true,
        registered: true,
        deviceToken: 'test-route',
      ),
    );
    await controller.sendSelfTest();
    api.handler = (call) => call.path.endsWith('/$testEventId')
        ? {'status': 'FAILED'}
        : api.defaults(call);
    await tester.pump(const Duration(seconds: 5));
    expect(controller.testMessage, contains('nie została dostarczona'));
    var requests = api.calls.length;
    await tester.pump(const Duration(minutes: 3));
    expect(api.calls.length, requests);
    await controller.sendSelfTest();
    api.handler = (call) => call.path.endsWith('/$testEventId')
        ? {'status': 'SENT'}
        : api.defaults(call);
    await tester.pump(const Duration(minutes: 3));
    expect(controller.testMessage, contains('Upłynął czas'));
    requests = api.calls.length;
    await tester.pump(const Duration(minutes: 3));
    expect(api.calls.length, requests);
    controller.dispose();
  });
}
