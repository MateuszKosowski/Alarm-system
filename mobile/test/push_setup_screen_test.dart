import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/config/app_theme.dart';
import 'package:mobile/controller/notification_setup_controller.dart';
import 'package:mobile/controller/push_connection_controller.dart';
import 'package:mobile/model/notification_settings.dart';
import 'package:mobile/model/push_status.dart';
import 'package:mobile/screens/notification_setup_screen.dart';
import 'package:mobile/service/notification_service.dart';
import 'package:mobile/service/push_notification_service.dart';
import 'package:mobile/widgets/onboarding_layout.dart';
import 'package:mobile/widgets/push_setup_section.dart';

void main() {
  testWidgets(
    'The receiver card explains the next step without technical rows',
    (tester) async {
      final service = _FakePushService();
      final controller = PushConnectionController(service);
      addTearDown(controller.dispose);
      await _open(tester, controller);

      final card = find.byType(PushSetupSection);
      expect(
        find.descendant(
          of: card,
          matching: find.text('3. Odbieraj przy zablokowanym ekranie'),
        ),
        findsOneWidget,
      );
      expect(
        find.descendant(
          of: card,
          matching: find.text('Włącz odbieranie alarmów'),
        ),
        findsOneWidget,
      );
      expect(
        find.descendant(of: card, matching: find.text('Pozwól działać w tle')),
        findsOneWidget,
      );
      expect(
        find.descendant(
          of: card,
          matching: find.textContaining('optymalizacji baterii'),
        ),
        findsNothing,
      );
      expect(
        find.descendant(
          of: card,
          matching: find.textContaining('Usługa odbioru'),
        ),
        findsNothing,
      );
      expect(
        find.descendant(
          of: card,
          matching: find.textContaining('zarejestrowane'),
        ),
        findsNothing,
      );
    },
  );

  for (final registered in [false, true]) {
    testWidgets(
      'An opted-in phone can explicitly retry when ${registered ? 'its service stopped' : 'registration is missing'}',
      (tester) async {
        final service = _FakePushService()
          ..status = PushStatus(
            supported: true,
            enabled: true,
            registered: registered,
            deviceToken: registered ? 'private-routing-token' : null,
            notificationsEnabled: true,
            foregroundServiceEnabled: !registered,
          );
        final controller = PushConnectionController(service);
        addTearDown(controller.dispose);
        await _open(tester, controller);

        expect(find.text('Spróbuj ponownie'), findsOneWidget);
        expect(find.text('Wymaga sprawdzenia'), findsOneWidget);
        expect(find.byKey(const Key('push-disconnect-button')), findsOneWidget);
        expect(service.calls, ['status']);
        await _tap(tester, 'push-reconnect-button');

        expect(service.calls, ['status', 'connect']);
        expect(find.text('Odbieranie włączone'), findsOneWidget);
        expect(find.byKey(const Key('push-reconnect-button')), findsNothing);
        expect(find.byKey(const Key('push-disconnect-button')), findsOneWidget);
      },
    );
  }

  testWidgets(
    'Opening the screen reads state without registering or starting a test',
    (tester) async {
      final service = _FakePushService();
      final controller = PushConnectionController(service);
      addTearDown(controller.dispose);
      await _open(tester, controller);

      expect(find.text('Odbieranie wyłączone'), findsOneWidget);
      expect(service.calls, ['status']);
      expect(find.byKey(const Key('push-connect-button')), findsOneWidget);
      expect(find.byKey(const Key('push-device-token')), findsNothing);
      expect(find.byKey(const Key('push-copy-token-button')), findsNothing);
      expect(find.byKey(const Key('notification-test-button')), findsOneWidget);
    },
  );

  testWidgets('A registered device never claims that school alarms are ready', (
    tester,
  ) async {
    final service = _FakePushService()..status = _registered;
    final controller = PushConnectionController(service);
    addTearDown(controller.dispose);
    await _open(tester, controller);
    await _openDiagnostics(tester);

    expect(find.text('Odbieranie włączone'), findsOneWidget);
    expect(find.text('Token ukryty'), findsOneWidget);
    expect(
      find.textContaining('nie potwierdzają dostarczenia alarmu.'),
      findsOneWidget,
    );
    expect(
      find.textContaining('Ten test nie łączy urządzenia ze szkołą.'),
      findsOneWidget,
    );
    expect(find.textContaining('private-routing-token'), findsNothing);
    expect(find.text('Połączono'), findsNothing);
  });

  testWidgets(
    'Token requires explicit reveal before copy and hides in background',
    (tester) async {
      final service = _FakePushService()..status = _registered;
      final controller = PushConnectionController(service);
      addTearDown(controller.dispose);
      final copied = <String>[];
      tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        SystemChannels.platform,
        (call) async {
          if (call.method == 'Clipboard.setData') {
            copied.add((call.arguments as Map)['text'] as String);
          }
          return null;
        },
      );
      addTearDown(
        () => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
          SystemChannels.platform,
          null,
        ),
      );
      await _open(tester, controller);
      await _openDiagnostics(tester);

      expect(find.byKey(const Key('push-copy-token-button')), findsNothing);
      await _tap(tester, 'push-reveal-token-button');
      expect(find.text('private-routing-token'), findsOneWidget);
      await _tap(tester, 'push-copy-token-button');
      expect(copied, ['private-routing-token']);

      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.inactive);
      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.hidden);
      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.paused);
      await tester.pumpAndSettle();
      expect(find.text('private-routing-token'), findsNothing);
      expect(find.byKey(const Key('push-copy-token-button')), findsNothing);

      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.hidden);
      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.inactive);
      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
      await tester.pumpAndSettle();
      expect(find.text('private-routing-token'), findsNothing);
      expect(service.calls, ['status', 'status']);
    },
  );

  testWidgets(
    'Missing notification permission prevents registration beside the permission control',
    (tester) async {
      final service = _FakePushService()
        ..status = const PushStatus(supported: true);
      final controller = PushConnectionController(service);
      addTearDown(controller.dispose);
      final notifications = _FakeNotificationService()
        ..status = const NotificationSettings(supported: true);
      await _open(tester, controller, notifications: notifications);

      final button = tester.widget<ActionButton>(
        find.byKey(const Key('push-connect-button')),
      );
      expect(button.onPressed, isNull);
      expect(
        find.byKey(const Key('notification-permission-button')),
        findsOneWidget,
      );
      expect(
        find.byKey(const Key('push-notification-settings-button')),
        findsNothing,
      );
      expect(
        find.descendant(
          of: find.byType(PushSetupSection),
          matching: find.text('Najpierw włącz powiadomienia powyżej.'),
        ),
        findsOneWidget,
      );
      await _tap(tester, 'notification-permission-button');
      expect(notifications.permissionCalls, 1);
      expect(service.calls, ['status', 'status']);
    },
  );

  testWidgets(
    'Granting notification permission enables explicit registration without leaving the view',
    (tester) async {
      final service = _FakePushService()
        ..status = const PushStatus(supported: true);
      final notifications = _FakeNotificationService()
        ..status = const NotificationSettings(supported: true);
      notifications.onPermission = () {
        notifications.status = _ready;
        service.status = _disabled;
      };
      final controller = PushConnectionController(service);
      addTearDown(controller.dispose);
      await _open(tester, controller, notifications: notifications);

      expect(
        tester
            .widget<ActionButton>(find.byKey(const Key('push-connect-button')))
            .onPressed,
        isNull,
      );
      await _tap(tester, 'notification-permission-button');

      expect(
        find.byKey(const Key('notification-permission-button')),
        findsNothing,
      );
      expect(
        tester
            .widget<ActionButton>(find.byKey(const Key('push-connect-button')))
            .onPressed,
        isNotNull,
      );
      expect(service.calls, ['status', 'status']);
      await _tap(tester, 'push-connect-button');
      expect(service.calls, ['status', 'status', 'connect']);
    },
  );

  testWidgets(
    'Registration is explicit and stops only through an explicit stop',
    (tester) async {
      final service = _FakePushService();
      final controller = PushConnectionController(service);
      addTearDown(controller.dispose);
      await _open(tester, controller);
      await _tap(tester, 'push-connect-button');
      expect(service.calls, ['status', 'connect']);
      expect(find.text('Odbieranie włączone'), findsOneWidget);

      await _tap(tester, 'push-disconnect-button');
      expect(service.calls, ['status', 'connect', 'disconnect']);
      expect(find.text('Odbieranie wyłączone'), findsOneWidget);
    },
  );

  testWidgets(
    'Returning from system settings refreshes permission and battery state once without registering',
    (tester) async {
      final service = _FakePushService()
        ..status = const PushStatus(supported: true);
      final notifications = _FakeNotificationService()
        ..status = const NotificationSettings(supported: true);
      final controller = PushConnectionController(service);
      addTearDown(controller.dispose);
      await _open(tester, controller, notifications: notifications);

      expect(
        find.byKey(const Key('notification-permission-button')),
        findsOneWidget,
      );
      expect(
        find.byKey(const Key('push-battery-settings-button')),
        findsOneWidget,
      );
      await _tap(tester, 'push-battery-settings-button');
      expect(service.calls, ['status', 'battery', 'status']);

      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.inactive);
      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.hidden);
      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.paused);
      notifications.status = _ready;
      service.status = const PushStatus(
        supported: true,
        notificationsEnabled: true,
        batteryOptimizationIgnored: true,
      );
      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.hidden);
      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.inactive);
      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
      await tester.pumpAndSettle();

      expect(notifications.statusCalls, 2);
      expect(service.calls, ['status', 'battery', 'status', 'status']);
      expect(
        find.byKey(const Key('notification-permission-button')),
        findsNothing,
      );
      expect(
        find.byKey(const Key('push-battery-settings-button')),
        findsNothing,
      );
      expect(find.text('Odbieranie wyłączone'), findsOneWidget);
    },
  );

  testWidgets(
    'Closing the route does not disconnect or dispose the shared controller',
    (tester) async {
      final service = _FakePushService()..status = _registered;
      final controller = PushConnectionController(service);
      addTearDown(controller.dispose);
      await _open(tester, controller);
      await tester.pumpWidget(const SizedBox.shrink());
      await tester.pumpAndSettle();

      expect(service.calls, ['status']);
      await controller.refresh();
      expect(service.calls, ['status', 'status']);
      expect(controller.status?.enabled, isTrue);
    },
  );

  testWidgets(
    'Failed status removes registered status and safely reports an error',
    (tester) async {
      final service = _FakePushService()..status = _registered;
      final controller = PushConnectionController(service);
      addTearDown(controller.dispose);
      await _open(tester, controller);
      service.failure = StateError('sensitive SDK diagnostics');
      await controller.refresh();
      await tester.pumpAndSettle();

      expect(find.text('Odbieranie włączone'), findsNothing);
      expect(find.text('Wymaga sprawdzenia'), findsOneWidget);
      expect(find.textContaining('sensitive'), findsNothing);
      expect(
        find.byWidgetPredicate(
          (widget) => widget is InfoMessage && widget.isError,
        ),
        findsOneWidget,
      );
      expect(find.byKey(const Key('push-copy-token-button')), findsNothing);

      service.failure = null;
      await _tap(tester, 'push-reconnect-button');
      expect(service.calls, ['status', 'status', 'status']);
      expect(find.text('Odbieranie włączone'), findsOneWidget);
    },
  );

  testWidgets(
    'Receipt and notification posting remain separate from audible confirmation',
    (tester) async {
      final service = _FakePushService()
        ..status = PushStatus(
          supported: true,
          enabled: true,
          registered: true,
          deviceToken: 'private-routing-token',
          lastReceivedAt: DateTime.utc(2026, 10, 18, 12),
          lastNotificationPostedAt: DateTime.utc(2026, 10, 18, 12, 0, 1),
          lastDeliveryResult: 'sound_blocked',
        );
      final controller = PushConnectionController(service);
      addTearDown(controller.dispose);
      await _open(tester, controller);
      await _openDiagnostics(tester);

      expect(
        find.textContaining('Odebrano wiadomość:', findRichText: true),
        findsOneWidget,
      );
      expect(
        find.textContaining(
          'Powiadomienie przekazane Androidowi:',
          findRichText: true,
        ),
        findsOneWidget,
      );
      expect(
        find.text('Ustawienia telefonu ograniczają sygnał alarmowy.'),
        findsOneWidget,
      );
      expect(
        find.textContaining('nie potwierdzają dostarczenia alarmu.'),
        findsOneWidget,
      );
    },
  );

  testWidgets('A pending registration shows busy and disables duplicate taps', (
    tester,
  ) async {
    final registration = Completer<PushStatus>();
    final service = _FakePushService()..connectResult = registration.future;
    final controller = PushConnectionController(service);
    addTearDown(controller.dispose);
    await _open(tester, controller);
    await tester.ensureVisible(find.byKey(const Key('push-connect-button')));
    await tester.tap(find.byKey(const Key('push-connect-button')));
    await tester.pump();

    expect(find.text('Włączanie…'), findsNWidgets(2));
    expect(
      tester
          .widget<ActionButton>(find.byKey(const Key('push-connect-button')))
          .onPressed,
      isNull,
    );
    expect(service.calls, ['status', 'connect']);
    registration.complete(_registered);
    await tester.pumpAndSettle();
    expect(find.text('Odbieranie włączone'), findsOneWidget);
  });
}

const _disabled = PushStatus(supported: true, notificationsEnabled: true);
const _registered = PushStatus(
  supported: true,
  enabled: true,
  registered: true,
  deviceToken: 'private-routing-token',
  notificationsEnabled: true,
  foregroundServiceEnabled: true,
);

Future<void> _open(
  WidgetTester tester,
  PushConnectionController controller, {
  _FakeNotificationService? notifications,
}) async {
  final notificationController = NotificationSetupController(
    notifications ?? _FakeNotificationService(),
  );
  addTearDown(notificationController.dispose);
  await tester.pumpWidget(
    MaterialApp(
      theme: buildAppTheme(),
      home: NotificationSetupScreen(
        controller: notificationController,
        pushController: controller,
        onBack: () {},
      ),
    ),
  );
  await tester.pumpAndSettle();
}

Future<void> _openDiagnostics(WidgetTester tester) async {
  if (find.byKey(const Key('push-diagnostics-section')).evaluate().isEmpty &&
      find
          .byKey(const Key('notification-diagnostics-section'))
          .evaluate()
          .isNotEmpty) {
    await _tap(tester, 'notification-diagnostics-section');
  }
  await _tap(tester, 'push-diagnostics-section');
}

Future<void> _tap(WidgetTester tester, String key) async {
  final finder = find.byKey(Key(key));
  await tester.ensureVisible(finder);
  await tester.tap(finder);
  await tester.pumpAndSettle();
}

class _FakePushService implements PushNotificationService {
  PushStatus status = _disabled;
  Future<PushStatus>? connectResult;
  Object? failure;
  final calls = <String>[];

  @override
  Future<PushStatus> getStatus() async {
    calls.add('status');
    if (failure != null) throw failure!;
    return status;
  }

  @override
  Future<PushStatus> connect() async {
    calls.add('connect');
    status = connectResult == null ? _registered : await connectResult!;
    return status;
  }

  @override
  Future<PushStatus> disconnect() async {
    calls.add('disconnect');
    status = _disabled;
    return status;
  }

  @override
  Future<void> openBatterySettings() async => calls.add('battery');
}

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

class _FakeNotificationService implements NotificationService {
  NotificationSettings status = _ready;
  int permissionCalls = 0;
  int statusCalls = 0;
  VoidCallback? onPermission;

  @override
  Future<NotificationSettings> getStatus() async {
    statusCalls++;
    return status;
  }

  @override
  Future<void> requestPermission() async {
    permissionCalls++;
    onPermission?.call();
  }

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
  Future<NotificationSettings> showTest() async => status;

  @override
  Future<void> stopTestVibration() async {}

  @override
  Future<void> cancelTest() async {}
}
