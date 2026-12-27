import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/app.dart';
import 'package:mobile/model/notification_settings.dart';
import 'package:mobile/model/push_status.dart';
import 'package:mobile/screens/notification_setup_screen.dart';
import 'package:mobile/service/notification_service.dart';
import 'package:mobile/service/push_notification_service.dart';
import 'package:mobile/service/school_api.dart';
import 'package:mobile/widgets/onboarding_layout.dart';

import 'support/connected_fakes.dart';

void main() {
  testWidgets(
    'Restoring verified push and opening setup do not register or send',
    (tester) async {
      final context = _TestContext();
      await context.open(tester);

      expect(find.byKey(const Key('school-alarm-card')), findsOneWidget);
      expect(
        find.text('Telefon jest przypisany do odbioru powiadomień.'),
        findsOneWidget,
      );
      expect(context.push.calls, ['status']);
      final writesAfterRestore = context.storage.writes;
      await _tap(tester, 'configure-notifications-button');

      expect(find.byType(NotificationSetupScreen), findsOneWidget);
      expect(find.byKey(const Key('configure-push-button')), findsNothing);
      expect(context.push.calls, ['status', 'status']);
      expect(context.api.calls.map((call) => call.method), ['GET', 'GET']);
      expect(context.storage.writes, writesAfterRestore);
      expect(context.storage.clears, 0);
      expect(find.byKey(const Key('remote-push-test-button')), findsOneWidget);
      expect(context.notifications.showCalls, 0);
    },
  );

  testWidgets('Returning from unified setup preserves native opt-in', (
    tester,
  ) async {
    final context = _TestContext();
    await context.open(tester);
    await _tap(tester, 'configure-notifications-button');
    expect(find.text('Odbieranie włączone'), findsOneWidget);

    await _back(tester);

    expect(find.byKey(const Key('school-alarm-card')), findsOneWidget);
    expect(find.byType(NotificationSetupScreen), findsNothing);
    expect(context.push.status.enabled, isTrue);
    expect(context.push.calls.every((call) => call == 'status'), isTrue);
    expect(context.storage.clears, 0);
    expect(context.notifications.showCalls, 0);
  });

  testWidgets(
    'Departure requires confirmation and revokes routing before server deletion',
    (tester) async {
      final context = _TestContext();
      await context.open(tester);
      final deletion = Completer<Map<String, dynamic>>();
      context.api.handler = (call) => call.method == 'DELETE'
          ? deletion.future
          : context.api.defaults(call);
      await _tap(tester, 'leave-school-button');
      final confirm = find.byKey(const Key('confirm-leave-school-button'));
      expect(tester.widget<ButtonStyleButton>(confirm).onPressed, isNull);
      expect(context.push.calls, ['status']);
      expect(context.storage.clears, 0);
      expect(context.storage.nativeMembership, isNotNull);
      expect(
        context.api.calls.where((call) => call.method == 'DELETE'),
        isEmpty,
      );

      await tester.pump(const Duration(seconds: 5));
      await tester.pump();
      expect(tester.widget<ButtonStyleButton>(confirm).onPressed, isNotNull);
      await tester.tap(confirm);
      // The progress indicator keeps animating while the DELETE is pending.
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 400));
      final request = context.api.calls.last;
      expect(request.method, 'DELETE');
      expect(request.path, '/api/devices/me');
      expect(request.token, testToken);
      expect(context.storage.nativeMembership, isNull);
      expect(context.storage.saved!['pendingLeave'], isTrue);
      expect(context.storage.clears, 0);
      expect(context.push.calls, ['status']);

      deletion.complete({});
      await tester.pumpAndSettle();

      expect(context.push.status.enabled, isFalse);
      expect(context.push.calls, ['status', 'disconnect']);
      expect(context.storage.clears, 1);
      expect(context.storage.saved, isNull);
      expect(find.byKey(const Key('school-alarm-card')), findsNothing);
      expect(find.byKey(const Key('scan-qr-button')), findsOneWidget);
      expect(context.notifications.showCalls, 0);
    },
  );

  testWidgets(
    'DELETE 401 completes departure with one cleanup and one native stop',
    (tester) async {
      final context = _TestContext();
      await context.open(tester);
      context.api.handler = (call) {
        if (call.method == 'DELETE' && call.path == '/api/devices/me') {
          throw const ApiFailure('Already removed', status: 401);
        }
        return context.api.defaults(call);
      };
      await _confirmDeparture(tester);

      expect(context.api.calls.last.method, 'DELETE');
      expect(context.storage.saved, isNull);
      expect(context.storage.nativeMembership, isNull);
      expect(context.storage.clears, 1);
      expect(context.push.calls, ['status', 'disconnect']);
      expect(find.byKey(const Key('scan-qr-button')), findsOneWidget);
      expect(find.textContaining('Dostęp tego telefonu'), findsNothing);
    },
  );

  testWidgets(
    'A failed native stop cannot restore a revoked server membership',
    (tester) async {
      final context = _TestContext()
        ..push.disconnectFailure = const PushNotificationFailure(
          'Nie udało się wyłączyć odbiornika.',
        );
      await context.open(tester);
      await _confirmDeparture(tester);

      expect(context.api.calls.last.method, 'DELETE');
      expect(context.push.calls, ['status', 'disconnect']);
      expect(context.push.status.enabled, isTrue);
      expect(context.storage.saved, isNull);
      expect(context.storage.nativeMembership, isNull);
      expect(find.byKey(const Key('scan-qr-button')), findsOneWidget);
      expect(context.notifications.showCalls, 0);
    },
  );

  testWidgets(
    'If pending departure cannot be saved, keep the school and receiver',
    (tester) async {
      final context = _TestContext();
      await context.open(tester);
      context.storage.failSave = true;
      await _confirmDeparture(tester);

      expect(
        context.api.calls.where((call) => call.method == 'DELETE'),
        isEmpty,
      );
      expect(context.push.calls, ['status']);
      expect(context.storage.nativeMembership, isNotNull);
      expect(context.storage.saved!['pendingLeave'], isNull);
      expect(context.storage.clears, 0);
      expect(find.byKey(const Key('school-alarm-card')), findsOneWidget);
      expect(
        find.byWidgetPredicate(
          (widget) => widget is InfoMessage && widget.isError,
        ),
        findsOneWidget,
      );
      expect(
        find.textContaining('Nie udało się dokończyć opuszczania szkoły.'),
        findsOneWidget,
      );
      expect(context.notifications.showCalls, 0);
    },
  );

  testWidgets(
    'Offline departure stops receiving and retries deletion with the saved session',
    (tester) async {
      final context = _TestContext();
      await context.open(tester);
      context.api.handler = (call) {
        if (call.method == 'DELETE') throw const ApiFailure('Brak sieci');
        return context.api.defaults(call);
      };
      await _confirmDeparture(tester);

      expect(context.push.status.enabled, isFalse);
      expect(context.storage.nativeMembership, isNull);
      expect(context.storage.saved!['pendingLeave'], isTrue);
      expect(context.storage.saved!['apiToken'], testToken);
      expect(find.text('Kończenie opuszczania szkoły'), findsOneWidget);
      expect(find.textContaining('Brak sieci'), findsOneWidget);
      expect(find.byKey(const Key('scan-qr-button')), findsNothing);
      context.api.handler = null;
      await tester.tap(find.text('Ponów połączenie'));
      await tester.pumpAndSettle();

      final deletions = context.api.calls.where(
        (call) => call.method == 'DELETE',
      );
      expect(deletions.map((call) => call.token), [testToken, testToken]);
      expect(context.storage.saved, isNull);
      expect(context.push.calls, ['status', 'disconnect']);
      expect(find.byKey(const Key('scan-qr-button')), findsOneWidget);
    },
  );

  testWidgets(
    'Permission and background settings share one route and one return to school',
    (tester) async {
      final context = _TestContext()
        ..notifications.status = const NotificationSettings(supported: true)
        ..push.status = const PushStatus(
          supported: true,
          enabled: true,
          registered: true,
          deviceToken: 'private-routing-token',
          foregroundServiceEnabled: true,
        );
      await context.open(tester);
      await _tap(tester, 'configure-notifications-button');

      expect(find.byType(NotificationSetupScreen), findsOneWidget);
      expect(
        find.byKey(const Key('notification-permission-button')),
        findsOneWidget,
      );
      expect(
        find.byKey(const Key('push-battery-settings-button')),
        findsOneWidget,
      );
      expect(
        find.byKey(const Key('push-notification-settings-button')),
        findsNothing,
      );

      await _back(tester);

      expect(find.byKey(const Key('school-alarm-card')), findsOneWidget);
      expect(find.byType(NotificationSetupScreen), findsNothing);
      expect(context.push.calls.every((call) => call == 'status'), isTrue);
      expect(context.push.status.enabled, isTrue);
      expect(context.storage.clears, 0);
      expect(context.notifications.showCalls, 0);
    },
  );

  testWidgets(
    'Local test needs explicit confirmation and leaving setup stops vibration without disconnecting push',
    (tester) async {
      final context = _TestContext();
      await context.open(tester);
      await _tap(tester, 'configure-notifications-button');
      await _tap(tester, 'notification-test-button');

      expect(find.text('Uruchomić alarm testowy?'), findsOneWidget);
      expect(context.notifications.showCalls, 0);
      await tester.tap(find.text('Wróć'));
      await tester.pumpAndSettle();
      expect(context.notifications.showCalls, 0);

      await _tap(tester, 'notification-test-button');
      await _tap(tester, 'confirm-notification-test-button');
      expect(context.notifications.showCalls, 1);
      await _back(tester);

      expect(find.byKey(const Key('school-alarm-card')), findsOneWidget);
      expect(context.notifications.stopCalls, 1);
      expect(context.push.status.enabled, isTrue);
      expect(context.push.calls.every((call) => call == 'status'), isTrue);
      expect(context.storage.clears, 0);
    },
  );
}

const _registered = PushStatus(
  supported: true,
  enabled: true,
  registered: true,
  deviceToken: 'private-routing-token',
  notificationsEnabled: true,
  batteryOptimizationIgnored: true,
  foregroundServiceEnabled: true,
);

const _ready = NotificationSettings(
  supported: true,
  notificationsEnabled: true,
  policyAccessGranted: true,
  channelCreated: true,
  channelEnabled: true,
  channelBypassesDnd: true,
  soundEnabled: true,
  vibrationEnabled: true,
  hasVibrator: true,
  alarmVolume: 5,
  alarmVolumeMax: 7,
  interruptionFilter: 1,
  channelImportance: 4,
  soundUsage: 4,
  alarmStreamMuted: false,
);

Future<void> _tap(WidgetTester tester, String key) async {
  final finder = find.byKey(Key(key));
  await tester.ensureVisible(finder);
  await tester.tap(finder);
  await tester.pumpAndSettle();
}

Future<void> _back(WidgetTester tester) async {
  final finder = find.byTooltip('Wstecz');
  await tester.ensureVisible(finder);
  await tester.tap(finder);
  await tester.pumpAndSettle();
}

Future<void> _confirmDeparture(WidgetTester tester) async {
  await _tap(tester, 'leave-school-button');
  await tester.pump(const Duration(seconds: 5));
  await tester.pump();
  await tester.tap(find.byKey(const Key('confirm-leave-school-button')));
  await tester.pumpAndSettle();
}

class _TestContext {
  final api = FakeSchoolApi();
  final storage = FakeSessionStore({
    ...savedSession(),
    'pushToken': _registered.deviceToken,
    'pushVerified': true,
  });
  final push = _FakePushService();
  final notifications = _FakeNotificationService();

  Future<void> open(WidgetTester tester) async {
    await tester.pumpWidget(
      AlarmSystemApp(
        demoMode: false,
        api: api,
        sessionStore: storage,
        notificationService: notifications,
        pushNotificationService: push,
      ),
    );
    await tester.pumpAndSettle();
  }
}

class _FakePushService implements PushNotificationService {
  final calls = <String>[];
  PushStatus status = _registered;
  Object? disconnectFailure;

  @override
  Future<PushStatus> getStatus() async {
    calls.add('status');
    return status;
  }

  @override
  Future<PushStatus> connect() async {
    calls.add('connect');
    status = _registered;
    return status;
  }

  @override
  Future<PushStatus> disconnect() async {
    calls.add('disconnect');
    if (disconnectFailure != null) throw disconnectFailure!;
    status = const PushStatus(supported: true, notificationsEnabled: true);
    return status;
  }

  @override
  Future<void> openBatterySettings() async => calls.add('battery');
}

class _FakeNotificationService implements NotificationService {
  NotificationSettings status = _ready;
  int statusCalls = 0;
  int showCalls = 0;
  int stopCalls = 0;

  @override
  Future<NotificationSettings> getStatus() async {
    statusCalls++;
    return status;
  }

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
  Future<NotificationSettings> showTest() async {
    showCalls++;
    return status;
  }

  @override
  Future<void> stopTestVibration() async => stopCalls++;

  @override
  Future<void> cancelTest() async {}
}
