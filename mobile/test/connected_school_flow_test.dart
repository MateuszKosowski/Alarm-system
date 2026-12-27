import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/app.dart';
import 'package:mobile/model/notification_settings.dart';
import 'package:mobile/model/push_status.dart';
import 'package:mobile/service/notification_service.dart';
import 'package:mobile/service/push_notification_service.dart';
import 'package:mobile/service/school_api.dart';

import 'support/connected_fakes.dart';

void main() {
  testWidgets('idle foreground has no API or native snapshot polling', (
    tester,
  ) async {
    final api = FakeSchoolApi();
    final push = _Push();
    await tester.pumpWidget(
      AlarmSystemApp(
        demoMode: false,
        api: api,
        sessionStore: FakeSessionStore(savedSession()),
        notificationService: _Notifications(),
        pushNotificationService: push,
      ),
    );
    await tester.pumpAndSettle();
    final requests = api.calls.length;
    final reads = push.reads;
    expect(requests, 2);
    push.emit(const PushEvent('network_available', initial: true));
    await tester.pump(const Duration(minutes: 5));
    await tester.pumpAndSettle();
    expect(api.calls.length, requests);
    expect(push.reads, reads);
    expect(find.text('Odświeżanie…'), findsNothing);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('alarm and cancellation events update an open view quietly', (
    tester,
  ) async {
    final api = FakeSchoolApi();
    final push = _Push();
    await tester.pumpWidget(
      AlarmSystemApp(
        demoMode: false,
        api: api,
        sessionStore: FakeSessionStore(savedSession()),
        notificationService: _Notifications(),
        pushNotificationService: push,
      ),
    );
    await tester.pumpAndSettle();
    final delayed = Completer<Map<String, dynamic>>();
    api.handler = (call) =>
        call.path == '/api/devices/me' ? delayed.future : api.defaults(call);
    push.status = PushStatus(
      supported: true,
      lastReceivedEventId: testEventId,
      schoolAlarms: [alarmData()],
    );
    push.emit();
    await tester.pumpAndSettle();
    expect(find.text('Alarm testowy'), findsOneWidget);
    expect(find.text('Odświeżanie…'), findsNothing);
    delayed.complete(
      api.defaults(ApiCall('GET', '/api/devices/me', null, testToken)),
    );
    await tester.pumpAndSettle();
    api.handler = null;
    api.alarms = [alarmData(status: 'CANCELLED', revision: 2)];
    push.status = PushStatus(
      supported: true,
      lastReceivedEventId: 'cancel-event',
      schoolAlarms: api.alarms,
    );
    push.emit();
    await tester.pumpAndSettle();
    expect(find.text('Alarm odwołany'), findsOneWidget);
    final requests = api.calls.length;
    push.emit(); // Native snapshot writes may emit another identical hint.
    await tester.pumpAndSettle();
    expect(api.calls.length, requests);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets(
    'network recovery and resume synchronize and stop background observers',
    (tester) async {
      final api = FakeSchoolApi();
      final push = _Push();
      await tester.pumpWidget(
        AlarmSystemApp(
          demoMode: false,
          api: api,
          sessionStore: FakeSessionStore(savedSession()),
          notificationService: _Notifications(),
          pushNotificationService: push,
        ),
      );
      await tester.pumpAndSettle();
      expect(push.hasListener, isTrue);
      final baseline = api.calls.length;
      push.emit(const PushEvent('network_lost'));
      await tester.pumpAndSettle();
      push.emit(const PushEvent('network_available'));
      await tester.pumpAndSettle();
      expect(api.calls.length, baseline + 2);
      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.paused);
      await tester.pump();
      expect(push.hasListener, isFalse);
      final beforePause = api.calls.length;
      await tester.pump(const Duration(minutes: 2));
      expect(api.calls.length, beforePause);
      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
      await tester.pumpAndSettle();
      expect(push.hasListener, isTrue);
      expect(api.calls.length, beforePause + 2);
      push.emit(const PushEvent('network_available', initial: true));
      await tester.pumpAndSettle();
      expect(api.calls.length, beforePause + 2);
      await tester.pumpWidget(const SizedBox.shrink());
    },
  );

  testWidgets(
    'a control hint during initial restore is checked after its first snapshot',
    (tester) async {
      final api = FakeSchoolApi();
      final push = _Push();
      final firstMe = Completer<Map<String, dynamic>>();
      var meRequests = 0;
      api.handler = (call) {
        if (call.path == '/api/devices/me') {
          if (++meRequests == 1) return firstMe.future;
          throw const ApiFailure('Dostęp zakończony', status: 401);
        }
        return api.defaults(call);
      };
      await tester.pumpWidget(
        AlarmSystemApp(
          demoMode: false,
          api: api,
          sessionStore: FakeSessionStore(savedSession()),
          notificationService: _Notifications(),
          pushNotificationService: push,
        ),
      );
      await tester.pump();
      push.status = const PushStatus(
        lastStateChangeEventId: 'deleted-during-restore',
      );
      push.emit();
      firstMe.complete(
        api.defaults(ApiCall('GET', '/api/devices/me', null, testToken)),
      );
      await tester.pumpAndSettle();
      expect(meRequests, 2);
      expect(find.byKey(const Key('scan-qr-button')), findsOneWidget);
      await tester.pumpWidget(const SizedBox.shrink());
    },
  );

  testWidgets(
    'silent binding shows progress and becomes linked after native proof',
    (tester) async {
      final api = FakeSchoolApi();
      final store = FakeSessionStore(savedSession());
      final push = _Push()
        ..status = const PushStatus(
          supported: true,
          enabled: true,
          registered: true,
          deviceToken: 'routing-address',
        );
      api.handler = (call) {
        if (call.method == 'PUT' && call.path.endsWith('/push-endpoint')) {
          return {
            'provider': 'PUSHY',
            'requestId': call.body!['requestId'],
            'status': 'PENDING',
            'active': false,
            'expiresAt': DateTime.now()
                .toUtc()
                .add(const Duration(minutes: 2))
                .toIso8601String(),
            'retryAfterSeconds': 30,
          };
        }
        return api.defaults(call);
      };
      await tester.pumpWidget(
        AlarmSystemApp(
          demoMode: false,
          api: api,
          sessionStore: store,
          notificationService: _Notifications(),
          pushNotificationService: push,
        ),
      );
      await tester.pumpAndSettle();
      expect(find.text('Sprawdzamy odbiór powiadomień…'), findsOneWidget);
      expect(
        find.text('Telefon jest przypisany do odbioru powiadomień.'),
        findsNothing,
      );
      expect(
        api.calls.where((call) => call.path.endsWith('/push-tests')),
        isEmpty,
      );
      final id = store.nativePushRegistration!['requestId'] as String;
      push.status = PushStatus(
        supported: true,
        enabled: true,
        registered: true,
        deviceToken: 'routing-address',
        pushRegistrationProof: {
          'requestId': id,
          'nonce': List.filled(43, 'n').join(),
        },
      );
      push.emit();
      await tester.pump();
      await tester.pumpAndSettle();
      expect(find.text('Sprawdzamy odbiór powiadomień…'), findsNothing);
      expect(
        find.text('Telefon jest przypisany do odbioru powiadomień.'),
        findsOneWidget,
      );
      expect(store.saved!['pushVerified'], isTrue);
      expect(
        api.calls.where((call) => call.path.endsWith('/push-tests')),
        isEmpty,
      );
      await tester.pumpWidget(const SizedBox.shrink());
    },
  );

  testWidgets('real fresh installation offers scanning without demo actions', (
    tester,
  ) async {
    final api = FakeSchoolApi();
    await tester.pumpWidget(
      AlarmSystemApp(
        demoMode: false,
        api: api,
        sessionStore: FakeSessionStore(),
        notificationService: _Notifications(),
        pushNotificationService: _Push(),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('scan-qr-button')), findsOneWidget);
    expect(find.byKey(const Key('demo-invitations-button')), findsNothing);
    expect(
      find.text('Demo offline · tylko na tym telefonie'),
      findsNothing,
    );
    expect(api.calls, isEmpty);
    await tester.pumpWidget(const SizedBox.shrink());
  });
  testWidgets(
    'student sees current and cancelled school state without management buttons',
    (tester) async {
      final api = FakeSchoolApi()..alarms = [alarmData()];
      await tester.pumpWidget(
        AlarmSystemApp(
          demoMode: false,
          api: api,
          sessionStore: FakeSessionStore(savedSession()),
          notificationService: _Notifications(),
          pushNotificationService: _Push(),
        ),
      );
      await tester.pumpAndSettle();
      expect(find.text('Alarm testowy'), findsOneWidget);
      expect(find.byKey(const Key('school-start-alarm-button')), findsNothing);
      api.alarms = [alarmData(status: 'CANCELLED', revision: 2)];
      await tester.ensureVisible(
        find.byKey(const Key('refresh-school-button')),
      );
      await tester.tap(find.byKey(const Key('refresh-school-button')));
      await tester.pumpAndSettle();
      expect(find.text('Alarm odwołany'), findsOneWidget);
      await tester.pumpWidget(const SizedBox.shrink());
    },
  );
  testWidgets('teacher confirms broadcast then can cancel the active alarm', (
    tester,
  ) async {
    final api = FakeSchoolApi(teacher: true);
    api.handler = (call) {
      if (call.path == '/api/alarms/test') {
        api.alarms = [alarmData()];
        return {'queuedRecipients': 0};
      }
      if (call.path.endsWith('/cancel')) {
        api.alarms = [alarmData(status: 'CANCELLED', revision: 2)];
        return {'queuedRecipients': 2};
      }
      return api.defaults(call);
    };
    await tester.pumpWidget(
      AlarmSystemApp(
        demoMode: false,
        api: api,
        sessionStore: FakeSessionStore(savedSession(teacher: true)),
        notificationService: _Notifications(),
        pushNotificationService: _Push(),
      ),
    );
    await tester.pumpAndSettle();
    final start = find.byKey(const Key('school-start-alarm-button'));
    final cancel = find.byKey(const Key('school-cancel-alarm-button'));
    expect(tester.widget<OutlinedButton>(cancel).onPressed, isNull);
    await tester.ensureVisible(start);
    await tester.tap(start);
    await tester.pumpAndSettle();
    expect(api.calls.where((call) => call.path == '/api/alarms/test'), isEmpty);
    await tester.tap(find.byKey(const Key('confirm-school-alarm-button')));
    await tester.pumpAndSettle();
    expect(find.text('Alarm testowy'), findsOneWidget);
    expect(find.textContaining('nie ma aktywnych odbiorców'), findsOneWidget);
    expect(tester.widget<OutlinedButton>(cancel).onPressed, isNotNull);
    await tester.ensureVisible(cancel);
    await tester.tap(cancel);
    await tester.pumpAndSettle();
    expect(find.text('Alarm odwołany'), findsOneWidget);
    expect(
      api.calls.where((call) => call.path.endsWith('/cancel')),
      hasLength(1),
    );
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('removed membership closes settings and returns to scanning', (
    tester,
  ) async {
    final api = FakeSchoolApi();
    final store = FakeSessionStore(savedSession());
    final push = _Push();
    await tester.pumpWidget(
      AlarmSystemApp(
        demoMode: false,
        api: api,
        sessionStore: store,
        notificationService: _Notifications(),
        pushNotificationService: push,
      ),
    );
    await tester.pumpAndSettle();
    final configure = find.byKey(const Key('configure-notifications-button'));
    await tester.ensureVisible(configure);
    await tester.tap(configure);
    await tester.pumpAndSettle();
    expect(find.text('Ustaw alarmy szkolne'), findsOneWidget);
    api.handler = (_) =>
        throw const ApiFailure('Dostęp zakończony', status: 401);
    push.status = const PushStatus(
      lastStateChangeEventId: 'removed-membership',
    );
    push.emit();
    await tester.pump();
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('scan-qr-button')), findsOneWidget);
    expect(find.text('Ustaw alarmy szkolne'), findsNothing);
    expect(store.saved, isNull);
    expect(store.nativeMembership, isNull);
    expect(push.disconnectCalls, 1);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets(
    'native revocation closes settings while the API is not being polled',
    (tester) async {
      final api = FakeSchoolApi();
      final store = FakeSessionStore(savedSession());
      final push = _Push();
      await tester.pumpWidget(
        AlarmSystemApp(
          demoMode: false,
          api: api,
          sessionStore: store,
          notificationService: _Notifications(),
          pushNotificationService: push,
        ),
      );
      await tester.pumpAndSettle();
      final configure = find.byKey(const Key('configure-notifications-button'));
      await tester.ensureVisible(configure);
      await tester.tap(configure);
      await tester.pumpAndSettle();
      push.status = const PushStatus(
        revokedDeviceId: testDeviceId,
        revokedApiBaseUrl: testOrigin,
      );
      push.emit();
      await tester.pump();
      await tester.pumpAndSettle();
      expect(find.byKey(const Key('scan-qr-button')), findsOneWidget);
      expect(find.text('Ustaw alarmy szkolne'), findsNothing);
      expect(store.saved, isNull);
      expect(push.disconnectCalls, 1);
      await tester.pumpWidget(const SizedBox.shrink());
    },
  );
}

class _Push implements PushNotificationService, PushEventSource {
  PushStatus status = const PushStatus();
  final _events = StreamController<PushEvent>.broadcast(sync: true);
  @override
  Stream<PushEvent> get events => _events.stream;
  void emit([PushEvent event = const PushEvent('push_changed')]) =>
      _events.add(event);
  bool get hasListener => _events.hasListener;
  int reads = 0;
  int disconnectCalls = 0;
  @override
  Future<PushStatus> getStatus() async {
    reads++;
    return status;
  }

  @override
  Future<PushStatus> connect() async => const PushStatus();
  @override
  Future<PushStatus> disconnect() async {
    disconnectCalls++;
    return status = const PushStatus();
  }

  @override
  Future<void> openBatterySettings() async {}
}

class _Notifications implements NotificationService {
  @override
  Future<NotificationSettings> getStatus() async =>
      const NotificationSettings(supported: false);
  @override
  Future<void> requestPermission() async {}
  @override
  Future<void> openPolicySettings() async {}
  @override
  Future<void> openDndExceptionSettings() async {}
  @override
  Future<void> openChannelSettings() async {}
  @override
  Future<void> openVisualChannelSettings() async {}
  @override
  Future<void> openAppNotificationSettings() async {}
  @override
  Future<void> openSoundSettings() async {}
  @override
  Future<NotificationSettings> showTest() async =>
      const NotificationSettings(supported: false);
  @override
  Future<void> stopTestVibration() async {}
  @override
  Future<void> cancelTest() async {}
}
