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
      await tester.pump(const Duration(seconds: 2));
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
      find.text('Tryb testowy · brak połączenia z serwerem'),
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
    expect(find.text('Powiadomienia i uprawnienia'), findsOneWidget);
    api.handler = (_) =>
        throw const ApiFailure('Dostęp zakończony', status: 401);
    await tester.pump(const Duration(seconds: 16));
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('scan-qr-button')), findsOneWidget);
    expect(find.text('Powiadomienia i uprawnienia'), findsNothing);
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
      await tester.pump(const Duration(seconds: 2));
      await tester.pumpAndSettle();
      expect(find.byKey(const Key('scan-qr-button')), findsOneWidget);
      expect(find.text('Powiadomienia i uprawnienia'), findsNothing);
      expect(store.saved, isNull);
      expect(push.disconnectCalls, 1);
      await tester.pumpWidget(const SizedBox.shrink());
    },
  );
}

class _Push implements PushNotificationService {
  PushStatus status = const PushStatus();
  int disconnectCalls = 0;
  @override
  Future<PushStatus> getStatus() async => status;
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
  Future<void> openSoundSettings() async {}
  @override
  Future<NotificationSettings> showTest() async =>
      const NotificationSettings(supported: false);
  @override
  Future<void> stopTestVibration() async {}
  @override
  Future<void> cancelTest() async {}
}
