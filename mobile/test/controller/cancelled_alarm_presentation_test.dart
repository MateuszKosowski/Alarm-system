import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/controller/connected_school_controller.dart';
import 'package:mobile/model/push_status.dart';
import 'package:mobile/service/school_api.dart';

import '../support/connected_fakes.dart';

void main() {
  final epoch = DateTime.utc(2026, 10, 21, 12);

  testWidgets(
    'cancellation clears at the server deadline without a request or losing its revision',
    (tester) async {
      final clock = _MutableClock(epoch.add(const Duration(days: 2)));
      final api = FakeSchoolApi();
      final cancelled = _alarm(
        epoch,
        status: 'CANCELLED',
        cancelledAt: epoch.subtract(const Duration(minutes: 29)),
      );
      api.alarms = [cancelled];
      api.handler = (call) => call.path == '/api/alarms/status'
          ? _snapshot(api, epoch, 1800)
          : api.defaults(call);
      final store = FakeSessionStore(savedSession());
      final controller = ConnectedSchoolController(api, store, now: clock.now);
      try {
        await controller.restore();
        expect(controller.serverNow, epoch);
        expect(controller.currentAlarm?.status, 'CANCELLED');
        expect(store.saved!['cancelledDisplaySeconds'], 1800);
        final calls = api.calls.length;
        var notifications = 0;
        controller.addListener(() => notifications++);

        clock.advance(const Duration(seconds: 59));
        await tester.pump(const Duration(seconds: 59));
        expect(controller.currentAlarm?.status, 'CANCELLED');
        expect(notifications, 0);

        clock.advance(const Duration(seconds: 1));
        await tester.pump(const Duration(seconds: 1));
        expect(controller.currentAlarm, isNull);
        expect(notifications, 1);
        expect(api.calls.length, calls);
        expect(controller.alarms.single.status, 'CANCELLED');
        expect(store.saved!['alarms'], [cancelled]);
        expect(store.applied.single['status'], 'CANCELLED');

        await controller.syncPush(
          PushStatus(supported: true, schoolAlarms: [_alarm(epoch)]),
        );
        expect(controller.alarms.single.revision, 2);
        expect(controller.currentAlarm, isNull);
      } finally {
        controller.dispose();
      }
    },
  );

  testWidgets('offline restart preserves the policy, server clock and timer', (
    tester,
  ) async {
    final clock = _MutableClock(epoch.subtract(const Duration(hours: 4)));
    final api = FakeSchoolApi()..alarms = [_alarm(epoch, status: 'CANCELLED')];
    api.handler = (call) => call.path == '/api/alarms/status'
        ? _snapshot(api, epoch, 120)
        : api.defaults(call);
    final store = FakeSessionStore(savedSession());
    final first = ConnectedSchoolController(api, store, now: clock.now);
    await first.restore();
    expect(first.currentAlarm?.status, 'CANCELLED');
    first.dispose();

    clock.advance(const Duration(seconds: 90));
    api.handler = (_) => throw const ApiFailure('offline');
    final reopened = ConnectedSchoolController(api, store, now: clock.now);
    try {
      await reopened.restore();
      expect(reopened.online, isFalse);
      // Presentation deadlines keep running without connectivity; API recovery
      // is covered separately by the event synchronization tests.
      reopened.setNetworkAvailable(false);
      expect(reopened.serverNow, epoch.add(const Duration(seconds: 90)));
      expect(reopened.currentAlarm?.status, 'CANCELLED');
      final calls = api.calls.length;
      var notifications = 0;
      reopened.addListener(() => notifications++);

      clock.advance(const Duration(seconds: 30));
      await tester.pump(const Duration(seconds: 30));
      expect(reopened.currentAlarm, isNull);
      expect(notifications, 1);
      expect(api.calls.length, calls);
      expect(reopened.alarms.single.status, 'CANCELLED');
    } finally {
      reopened.dispose();
    }

    final afterDeadline = ConnectedSchoolController(api, store, now: clock.now);
    try {
      await afterDeadline.restore();
      expect(afterDeadline.currentAlarm, isNull);
      expect(afterDeadline.alarms.single.status, 'CANCELLED');
    } finally {
      afterDeadline.dispose();
    }
  });

  testWidgets(
    'a native cancellation uses the known policy and preserves the reporter offline',
    (tester) async {
      final clock = _MutableClock(epoch);
      final active = _alarm(epoch);
      final api = FakeSchoolApi()..alarms = [active];
      api.handler = (call) => call.path == '/api/alarms/status'
          ? _snapshot(api, clock.now(), 10)
          : api.defaults(call);
      final store = FakeSessionStore(savedSession());
      final controller = ConnectedSchoolController(api, store, now: clock.now);
      try {
        await controller.restore();
        clock.advance(const Duration(seconds: 3));
        final native = _alarm(clock.now(), status: 'CANCELLED')
          ..['startedAt'] = clock.now().toIso8601String()
          ..['message'] = 'Alarm testowy został odwołany.'
          ..remove('triggeredByName');
        api.handler = (_) => throw const ApiFailure('offline');
        await controller.syncPush(
          PushStatus(supported: true, schoolAlarms: [native]),
        );
        expect(controller.currentAlarm?.status, 'CANCELLED');
        expect(controller.currentAlarm?.triggeredByName, 'Anna Nowak');
        expect(controller.currentAlarm?.message, active['message']);
        expect(
          controller.currentAlarm?.startedAt.toIso8601String(),
          active['startedAt'],
        );
        expect((store.saved!['alarms'] as List).single['revision'], 2);
        final calls = api.calls.length;

        clock.advance(const Duration(seconds: 10));
        await tester.pump(const Duration(seconds: 10));
        expect(controller.currentAlarm, isNull);
        expect(api.calls.length, calls);
      } finally {
        controller.dispose();
      }
    },
  );

  testWidgets(
    'a still-active alarm has priority, then an elapsed newest cancellation yields no alarm',
    (tester) async {
      final clock = _MutableClock(epoch);
      final api = FakeSchoolApi()
        ..alarms = [
          _alarm(
            epoch,
            status: 'CANCELLED',
            cancelledAt: epoch.subtract(const Duration(seconds: 30)),
          ),
          _alarm(epoch)
            ..['alarmId'] = '55555555-5555-4555-8555-555555555555'
            ..['startedAt'] = epoch
                .subtract(const Duration(minutes: 2))
                .toIso8601String()
            ..['expiresAt'] = epoch
                .add(const Duration(seconds: 5))
                .toIso8601String(),
        ];
      api.handler = (call) => call.path == '/api/alarms/status'
          ? _snapshot(api, epoch, 10)
          : api.defaults(call);
      final controller = ConnectedSchoolController(
        api,
        FakeSessionStore(savedSession()),
        now: clock.now,
      );
      try {
        await controller.restore();
        expect(controller.currentAlarm?.status, 'ACTIVE');
        expect(controller.alarmActive, isTrue);
        clock.advance(const Duration(seconds: 5));
        await tester.pump(const Duration(seconds: 5));
        expect(controller.currentAlarm, isNull);
        expect(controller.alarmActive, isFalse);
        expect(controller.alarms, hasLength(2));
      } finally {
        controller.dispose();
      }
    },
  );

  test(
    'an expired latest alarm does not resurface an older cancellation',
    () async {
      final api = FakeSchoolApi()
        ..alarms = [
          _alarm(epoch)
            ..['status'] = 'EXPIRED'
            ..['startedAt'] = epoch
                .subtract(const Duration(minutes: 2))
                .toIso8601String()
            ..['expiresAt'] = epoch
                .subtract(const Duration(minutes: 1))
                .toIso8601String(),
          _alarm(epoch, status: 'CANCELLED')
            ..['alarmId'] = '55555555-5555-4555-8555-555555555555'
            ..['startedAt'] = epoch
                .subtract(const Duration(minutes: 3))
                .toIso8601String(),
        ];
      api.handler = (call) => call.path == '/api/alarms/status'
          ? _snapshot(api, epoch, 1800)
          : api.defaults(call);
      final controller = ConnectedSchoolController(
        api,
        FakeSessionStore(savedSession()),
        now: () => epoch,
      );
      addTearDown(controller.dispose);
      await controller.restore();
      expect(controller.currentAlarm, isNull);
    },
  );

  test(
    'old servers preserve cancellation display until a policy arrives',
    () async {
      final api = FakeSchoolApi()
        ..alarms = [
          _alarm(
            epoch,
            status: 'CANCELLED',
            cancelledAt: epoch.subtract(const Duration(days: 30)),
          ),
        ];
      var includePolicy = false;
      api.handler = (call) => call.path == '/api/alarms/status'
          ? (_snapshot(api, epoch, 10)..removeWhere(
              (key, _) => key == 'cancelledDisplaySeconds' && !includePolicy,
            ))
          : api.defaults(call);
      final store = FakeSessionStore(savedSession());
      final controller = ConnectedSchoolController(
        api,
        store,
        now: () => epoch,
      );
      addTearDown(controller.dispose);
      await controller.restore();
      expect(controller.currentAlarm?.status, 'CANCELLED');
      expect(store.saved!.containsKey('cancelledDisplaySeconds'), isFalse);
      includePolicy = true;
      await controller.refresh();
      expect(controller.currentAlarm, isNull);
      expect(store.saved!['cancelledDisplaySeconds'], 10);
      includePolicy = false;
      await controller.refresh();
      expect(controller.currentAlarm, isNull);
      expect(store.saved!['cancelledDisplaySeconds'], 10);
    },
  );

  for (final policy in <Object?>[null, 0, -1, 604801, 1.5, '1800', true]) {
    test(
      'malformed server display policy $policy cannot replace cached state',
      () async {
        final cancelled = _alarm(epoch, status: 'CANCELLED');
        final api = FakeSchoolApi()..alarms = [cancelled];
        var responsePolicy = <String, dynamic>{'cancelledDisplaySeconds': 1800};
        api.handler = (call) => call.path == '/api/alarms/status'
            ? {..._snapshot(api, epoch, 1800), ...responsePolicy}
            : api.defaults(call);
        final store = FakeSessionStore(savedSession());
        final controller = ConnectedSchoolController(
          api,
          store,
          now: () => epoch,
        );
        addTearDown(controller.dispose);
        await controller.restore();
        responsePolicy = {'cancelledDisplaySeconds': policy};
        api.alarms = [];
        await controller.refresh();
        expect(controller.error, contains('Nieprawidłowe dane'));
        expect(controller.currentAlarm?.status, 'CANCELLED');
        expect(store.saved!['cancelledDisplaySeconds'], 1800);
        expect(store.saved!['alarms'], [cancelled]);
      },
    );
  }

  testWidgets(
    'a policy change replaces the deadline instead of leaving a stale timer',
    (tester) async {
      final clock = _MutableClock(epoch);
      final api = FakeSchoolApi()
        ..alarms = [_alarm(epoch, status: 'CANCELLED')];
      var policy = 10;
      api.handler = (call) => call.path == '/api/alarms/status'
          ? _snapshot(api, clock.now(), policy)
          : api.defaults(call);
      final controller = ConnectedSchoolController(
        api,
        FakeSessionStore(savedSession()),
        now: clock.now,
      );
      try {
        await controller.restore();
        policy = 20;
        await controller.refresh();
        var notifications = 0;
        controller.addListener(() => notifications++);
        clock.advance(const Duration(seconds: 10));
        await tester.pump(const Duration(seconds: 10));
        expect(controller.currentAlarm?.status, 'CANCELLED');
        expect(notifications, 0);
        clock.advance(const Duration(seconds: 10));
        await tester.pump(const Duration(seconds: 10));
        expect(controller.currentAlarm, isNull);
        expect(notifications, 1);
      } finally {
        controller.dispose();
      }
    },
  );

  testWidgets('revocation cancels the pending display notification', (
    tester,
  ) async {
    final clock = _MutableClock(epoch);
    final api = FakeSchoolApi()..alarms = [_alarm(epoch, status: 'CANCELLED')];
    api.handler = (call) => call.path == '/api/alarms/status'
        ? _snapshot(api, epoch, 10)
        : api.defaults(call);
    final store = FakeSessionStore(savedSession());
    final controller = ConnectedSchoolController(api, store, now: clock.now);
    try {
      await controller.restore();
      await controller.syncPush(
        const PushStatus(
          revokedDeviceId: testDeviceId,
          revokedApiBaseUrl: testOrigin,
        ),
      );
      var notifications = 0;
      controller.addListener(() => notifications++);
      clock.advance(const Duration(minutes: 1));
      await tester.pump(const Duration(minutes: 1));
      expect(notifications, 0);
      expect(controller.currentAlarm, isNull);
      expect(store.saved, isNull);
    } finally {
      controller.dispose();
    }
  });
}

class _MutableClock {
  _MutableClock(this.value);
  DateTime value;
  DateTime now() => value;
  void advance(Duration duration) => value = value.add(duration);
}

Map<String, dynamic> _snapshot(
  FakeSchoolApi api,
  DateTime serverTime,
  int policy,
) => {
  'serverTime': serverTime.toUtc().toIso8601String(),
  'alarms': api.alarms,
  'canManageAlarms': api.teacher,
  'cancelledDisplaySeconds': policy,
};

Map<String, dynamic> _alarm(
  DateTime now, {
  String status = 'ACTIVE',
  DateTime? cancelledAt,
}) => {
  ...alarmData(status: status, revision: status == 'CANCELLED' ? 2 : 1),
  'startedAt': now.subtract(const Duration(minutes: 1)).toIso8601String(),
  'expiresAt': now.add(const Duration(minutes: 10)).toIso8601String(),
  'cancelledAt': status == 'CANCELLED'
      ? (cancelledAt ?? now).toIso8601String()
      : null,
};
