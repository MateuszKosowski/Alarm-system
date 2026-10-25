import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/app.dart';
import 'package:mobile/model/notification_settings.dart';
import 'package:mobile/model/push_status.dart';
import 'package:mobile/model/school_membership.dart';
import 'package:mobile/model/school_role.dart';
import 'package:mobile/repository/membership_repository.dart';
import 'package:mobile/screens/notification_setup_screen.dart';
import 'package:mobile/screens/school_home_screen.dart';
import 'package:mobile/service/notification_service.dart';
import 'package:mobile/service/push_notification_service.dart';
import 'package:mobile/widgets/onboarding_layout.dart';

void main() {
  testWidgets(
    'Restoring membership and opening unified setup only read status',
    (tester) async {
      final context = _TestContext();
      await context.open(tester);

      expect(find.byType(SchoolHomeScreen), findsOneWidget);
      expect(context.push.calls, ['status']);
      await _tap(tester, 'configure-notifications-button');

      expect(find.byType(NotificationSetupScreen), findsOneWidget);
      expect(find.byKey(const Key('configure-push-button')), findsNothing);
      expect(context.push.calls, ['status', 'status']);
      expect(context.storage.saveCalls, 0);
      expect(context.storage.clearCalls, 0);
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

    expect(find.byType(SchoolHomeScreen), findsOneWidget);
    expect(find.byType(NotificationSetupScreen), findsNothing);
    expect(context.push.status.enabled, isTrue);
    expect(context.push.calls.every((call) => call == 'status'), isTrue);
    expect(context.storage.clearCalls, 0);
    expect(context.notifications.showCalls, 0);
  });

  testWidgets(
    'Confirmed school departure stops native receiving before clearing membership',
    (tester) async {
      final context = _TestContext();
      await context.open(tester);
      await _tap(tester, 'leave-school-button');
      final confirm = find.byKey(const Key('confirm-leave-school-button'));
      expect(tester.widget<ButtonStyleButton>(confirm).onPressed, isNull);
      expect(context.push.calls, ['status']);
      expect(context.storage.clearCalls, 0);

      await tester.pump(const Duration(seconds: 5));
      await tester.pump();
      expect(tester.widget<ButtonStyleButton>(confirm).onPressed, isNotNull);
      await tester.tap(confirm);
      await tester.pumpAndSettle();

      expect(context.push.status.enabled, isFalse);
      expect(context.push.calls, ['status', 'status', 'disconnect']);
      expect(context.storage.clearCalls, 1);
      expect(context.storage.membership, isNull);
      expect(
        context.events.indexOf('disconnect'),
        lessThan(context.events.indexOf('clear')),
      );
      expect(find.byType(SchoolHomeScreen), findsNothing);
      expect(find.byKey(const Key('scan-qr-button')), findsOneWidget);
      expect(context.notifications.showCalls, 0);
    },
  );

  testWidgets(
    'A failed native stop keeps the school and reports departure failure',
    (tester) async {
      final context = _TestContext()
        ..push.disconnectFailure = const PushNotificationFailure(
          'Nie udało się wyłączyć odbiornika.',
        );
      await context.open(tester);
      await _confirmDeparture(tester);

      expect(find.byType(SchoolHomeScreen), findsOneWidget);
      expect(find.text(_membership.schoolName), findsOneWidget);
      expect(context.storage.membership, same(_membership));
      expect(context.storage.clearCalls, 0);
      expect(context.push.status.enabled, isTrue);
      expect(context.events, contains('disconnect'));
      expect(context.events, isNot(contains('clear')));
      expect(
        find.byWidgetPredicate(
          (widget) => widget is InfoMessage && widget.isError,
        ),
        findsOneWidget,
      );
      expect(
        find.text(
          'Nie udało się wyłączyć odbiornika powiadomień. Spróbuj ponownie.',
        ),
        findsOneWidget,
      );
      expect(context.notifications.showCalls, 0);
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

      expect(find.byType(SchoolHomeScreen), findsOneWidget);
      expect(find.byType(NotificationSetupScreen), findsNothing);
      expect(context.push.calls.every((call) => call == 'status'), isTrue);
      expect(context.push.status.enabled, isTrue);
      expect(context.storage.clearCalls, 0);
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

      expect(find.byType(SchoolHomeScreen), findsOneWidget);
      expect(context.notifications.stopCalls, 1);
      expect(context.push.status.enabled, isTrue);
      expect(context.push.calls.every((call) => call == 'status'), isTrue);
      expect(context.storage.clearCalls, 0);
    },
  );
}

const _membership = SchoolMembership(
  schoolName: 'Szkoła Podstawowa nr 7',
  role: SchoolRole.student,
);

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
  final events = <String>[];
  late final storage = _FakeMembershipRepository(events);
  late final push = _FakePushService(events);
  final notifications = _FakeNotificationService();

  Future<void> open(WidgetTester tester) async {
    await tester.pumpWidget(
      AlarmSystemApp(
        demoMode: true,
        membershipRepository: storage,
        notificationService: notifications,
        pushNotificationService: push,
      ),
    );
    await tester.pumpAndSettle();
  }
}

class _FakeMembershipRepository implements MembershipRepository {
  _FakeMembershipRepository(this.events);

  final List<String> events;
  SchoolMembership? membership = _membership;
  int saveCalls = 0;
  int clearCalls = 0;

  @override
  Future<SchoolMembership?> load() async => membership;

  @override
  Future<void> save(SchoolMembership value) async {
    saveCalls++;
    membership = value;
  }

  @override
  Future<void> clear() async {
    events.add('clear');
    clearCalls++;
    membership = null;
  }
}

class _FakePushService implements PushNotificationService {
  _FakePushService(this.events);

  final List<String> events;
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
    events.add('connect');
    status = _registered;
    return status;
  }

  @override
  Future<PushStatus> disconnect() async {
    calls.add('disconnect');
    events.add('disconnect');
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
