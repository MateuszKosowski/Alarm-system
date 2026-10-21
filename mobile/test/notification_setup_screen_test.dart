import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/config/app_theme.dart';
import 'package:mobile/controller/notification_setup_controller.dart';
import 'package:mobile/model/notification_settings.dart';
import 'package:mobile/screens/notification_setup_screen.dart';
import 'package:mobile/service/notification_service.dart';

void main() {
  testWidgets('Test stays disabled until required phone settings are ready', (
    tester,
  ) async {
    final service = _FakeNotificationService(_settings(enabled: false));
    final controller = NotificationSetupController(service);
    addTearDown(controller.dispose);
    await _pumpScreen(tester, controller);

    expect(find.text('1. Powiadomienia'), findsOneWidget);
    expect(find.text('2. Nie przeszkadzać'), findsOneWidget);
    expect(find.text('3. Dźwięk i wibracje'), findsOneWidget);
    expect(find.text('4. Alarm testowy'), findsOneWidget);
    expect(_enabled(tester, 'notification-test-button'), isFalse);
    expect(
      find.byKey(const Key('notification-configured-status')),
      findsNothing,
    );

    await _tap(tester, 'notification-permission-button');
    expect(service.permissionCalls, 1);
    expect(_enabled(tester, 'notification-test-button'), isFalse);
    expect(service.showCalls, 0);

    // The user granted the missing setting on a later attempt.
    service.grantOnPermission = true;
    await _tap(tester, 'notification-permission-button');
    expect(service.permissionCalls, 2);
    expect(_enabled(tester, 'notification-test-button'), isTrue);
    expect(
      find.byKey(const Key('notification-configured-status')),
      findsOneWidget,
    );
    expect(
      find.byKey(const Key('notification-permission-button')),
      findsNothing,
    );
    expect(service.showCalls, 0);

    // Refresh detects a revoked permission without asking Android again.
    service.settings = _settings(enabled: false);
    await controller.refresh();
    await tester.pumpAndSettle();
    expect(
      find.byKey(const Key('notification-permission-button')),
      findsOneWidget,
    );
    expect(_enabled(tester, 'notification-permission-button'), isTrue);
    expect(_enabled(tester, 'notification-test-button'), isFalse);
    expect(
      find.byKey(const Key('notification-configured-status')),
      findsNothing,
    );
    expect(service.permissionCalls, 2);
    expect(service.showCalls, 0);
  });

  testWidgets(
    'Ready phone settings configure the screen without a manual test',
    (tester) async {
      final service = _FakeNotificationService(_settings());
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await _pumpScreen(tester, controller);

      expect(
        find.text('Powiadomienia i dźwięk skonfigurowane'),
        findsOneWidget,
      );
      expect(
        find.byKey(const Key('notification-configured-status')),
        findsOneWidget,
      );
      expect(find.byType(CheckboxListTile), findsNothing);
      expect(find.byType(Checkbox), findsNothing);
      expect(find.text('Potwierdź lokalny test'), findsNothing);
      expect(find.textContaining('Lokalny test potwierdzony'), findsNothing);
      expect(
        find.textContaining('Stan konfiguracji odczytujemy'),
        findsOneWidget,
      );
      expect(find.textContaining('Opcjonalny test'), findsOneWidget);
      expect(controller.configured, isTrue);
      expect(controller.testSent, isFalse);
      expect(service.showCalls, 0);
    },
  );

  testWidgets(
    'Returning from Android settings refreshes the automatic status',
    (tester) async {
      final service = _FakeNotificationService(
        _settings(channelBypassesDnd: false),
      );
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await _pumpScreen(tester, controller);
      expect(
        find.byKey(const Key('notification-configured-status')),
        findsNothing,
      );

      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.inactive);
      service.settings = _settings();
      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
      await tester.pumpAndSettle();
      expect(
        find.byKey(const Key('notification-configured-status')),
        findsOneWidget,
      );

      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.inactive);
      service.settings = _settings(channelBypassesDnd: false);
      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
      await tester.pumpAndSettle();
      expect(
        find.byKey(const Key('notification-configured-status')),
        findsNothing,
      );
      expect(service.showCalls, 0);
      expect(service.permissionCalls, 0);
    },
  );

  testWidgets('Unknown or failed status does not report the phone configured', (
    tester,
  ) async {
    final service = _FakeNotificationService(_settings());
    final pendingStatus = Completer<NotificationSettings>();
    service.statusResult = pendingStatus.future;
    final controller = NotificationSetupController(service);
    addTearDown(controller.dispose);
    await tester.pumpWidget(
      MaterialApp(
        theme: buildAppTheme(),
        home: NotificationSetupScreen(controller: controller, onBack: () {}),
      ),
    );
    await tester.pump();
    expect(
      find.byKey(const Key('notification-configured-status')),
      findsNothing,
    );
    expect(_enabled(tester, 'notification-test-button'), isFalse);

    pendingStatus.complete(service.settings);
    await tester.pumpAndSettle();
    expect(
      find.byKey(const Key('notification-configured-status')),
      findsOneWidget,
    );

    service.statusResult = null;
    service.statusError = StateError('Status unavailable');
    await controller.refresh();
    await tester.pumpAndSettle();
    expect(
      find.byKey(const Key('notification-configured-status')),
      findsNothing,
    );
    expect(find.textContaining('Nie udało się sprawdzić'), findsOneWidget);
    expect(_enabled(tester, 'notification-test-button'), isFalse);
    expect(service.showCalls, 0);
  });

  testWidgets('Refreshing unchanged settings keeps cards in place', (
    tester,
  ) async {
    final service = _FakeNotificationService(_settings());
    final controller = NotificationSetupController(service);
    addTearDown(controller.dispose);
    await _pumpScreen(tester, controller);

    final permissionTitle = find.text('1. Powiadomienia');
    final policyTitle = find.text('2. Nie przeszkadzać');
    final permissionPosition = tester.getTopLeft(permissionTitle);
    final policyPosition = tester.getTopLeft(policyTitle);
    final pendingStatus = Completer<NotificationSettings>();
    service.statusResult = pendingStatus.future;

    final refresh = controller.refresh();
    await tester.pump();
    expect(controller.busy, isTrue);
    expect(find.byType(LinearProgressIndicator), findsOneWidget);
    expect(tester.getTopLeft(permissionTitle), permissionPosition);
    expect(tester.getTopLeft(policyTitle), policyPosition);

    pendingStatus.complete(service.settings);
    await refresh;
    await tester.pumpAndSettle();
    expect(controller.busy, isFalse);
    expect(tester.getTopLeft(permissionTitle), permissionPosition);
    expect(tester.getTopLeft(policyTitle), policyPosition);
    expect(service.permissionCalls, 0);
    expect(tester.takeException(), isNull);
  });

  testWidgets('An explicit warning must be accepted before a test can sound', (
    tester,
  ) async {
    final service = _FakeNotificationService(_settings());
    final controller = NotificationSetupController(service);
    addTearDown(controller.dispose);
    await _pumpScreen(tester, controller);

    await _tap(tester, 'notification-test-button');
    expect(find.byType(AlertDialog), findsOneWidget);
    expect(find.textContaining('Może być słyszalny'), findsOneWidget);
    expect(service.showCalls, 0);
    await tester.tap(find.widgetWithText(TextButton, 'Wróć'));
    await tester.pumpAndSettle();
    expect(service.showCalls, 0);

    await _tap(tester, 'notification-test-button');
    await _tap(tester, 'confirm-notification-test-button');
    expect(service.showCalls, 1);
    expect(
      find.byKey(const Key('notification-visible-confirmation')),
      findsNothing,
    );
    expect(find.byType(CheckboxListTile), findsNothing);
    expect(
      find.byKey(const Key('complete-notification-setup-button')),
      findsNothing,
    );
    expect(controller.configured, isTrue);
    expect(controller.testSent, isTrue);
    expect(
      find.byKey(const Key('notification-configured-status')),
      findsOneWidget,
    );
    expect(service.vibrationStopCalls, 0);
    expect(service.cancelCalls, 0);
  });

  testWidgets(
    'Settings shortcuts and test cancellation call the native service',
    (tester) async {
      final service = _FakeNotificationService(
        _settings(policyAccessGranted: false, channelBypassesDnd: false),
      );
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await _pumpScreen(tester, controller);

      await _tap(tester, 'notification-policy-button');
      await _tap(tester, 'notification-channel-settings-button');
      await _tap(tester, 'notification-sound-settings-button');
      expect(service.policyCalls, 1);
      expect(service.channelCalls, 1);
      expect(service.soundCalls, 1);

      service.settings = _settings();
      await controller.refresh();
      await tester.pumpAndSettle();
      await _tap(tester, 'notification-test-button');
      await _tap(tester, 'confirm-notification-test-button');
      await _tap(tester, 'cancel-notification-test-button');
      expect(service.cancelCalls, 1);
      expect(controller.configured, isTrue);
    },
  );

  testWidgets(
    'Policy access and channel bypass have separate settings and refresh states',
    (tester) async {
      final service = _FakeNotificationService(
        _settings(policyAccessGranted: false, channelBypassesDnd: false),
      );
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await _pumpScreen(tester, controller);

      expect(
        find.byKey(const Key('notification-policy-button')),
        findsOneWidget,
      );
      expect(
        find.byKey(const Key('notification-bypass-settings-button')),
        findsNothing,
      );
      expect(_enabled(tester, 'notification-test-button'), isFalse);
      await _tap(tester, 'notification-policy-button');
      expect(service.policyCalls, 1);
      expect(service.channelCalls, 0);

      // Granting policy access alone does not enable the channel's exception.
      service.settings = _settings(channelBypassesDnd: false);
      await controller.refresh();
      await tester.pumpAndSettle();
      expect(
        find.text(
          'Dostęp do ustawień „Nie przeszkadzać”: Przyznany',
          findRichText: true,
        ),
        findsOneWidget,
      );
      expect(
        find.text(
          'Omijanie „Nie przeszkadzać” dla alarmów: Wyłączone',
          findRichText: true,
        ),
        findsOneWidget,
      );
      expect(find.byKey(const Key('notification-policy-button')), findsNothing);
      expect(
        find.textContaining(
          'Pozwól na powiadomienia w trybie Nie przeszkadzać',
        ),
        findsOneWidget,
      );
      expect(_enabled(tester, 'notification-test-button'), isFalse);
      await _tap(tester, 'notification-bypass-settings-button');
      expect(service.channelCalls, 1);
      expect(service.policyCalls, 1);
      expect(controller.settings!.channelBypassesDnd, isFalse);
      expect(_enabled(tester, 'notification-test-button'), isFalse);

      expect(find.textContaining('„Aplikacje” lub „Wyjątki”'), findsOneWidget);
      await _tap(tester, 'notification-dnd-exceptions-button');
      expect(service.dndExceptionCalls, 1);
      expect(service.channelCalls, 1);
      expect(service.policyCalls, 1);
      expect(controller.settings!.channelBypassesDnd, isFalse);
      expect(_enabled(tester, 'notification-test-button'), isFalse);

      // Read back Android's actual state instead of assuming the settings tap worked.
      service.settings = _settings();
      await controller.refresh();
      await tester.pumpAndSettle();
      expect(find.byKey(const Key('notification-policy-button')), findsNothing);
      expect(
        find.byKey(const Key('notification-bypass-settings-button')),
        findsNothing,
      );
      expect(
        find.textContaining(
          'Pozwól na powiadomienia w trybie Nie przeszkadzać',
        ),
        findsNothing,
      );
      expect(_enabled(tester, 'notification-test-button'), isTrue);
      // The system exception editor stays reachable for changing an existing exception.
      expect(
        find.byKey(const Key('notification-dnd-exceptions-button')),
        findsOneWidget,
      );

      service.settings = _settings(channelBypassesDnd: false);
      await controller.refresh();
      await tester.pumpAndSettle();
      expect(
        find.byKey(const Key('notification-bypass-settings-button')),
        findsOneWidget,
      );
      expect(find.byKey(const Key('notification-policy-button')), findsNothing);
      expect(_enabled(tester, 'notification-test-button'), isFalse);
      expect(service.showCalls, 0);
    },
  );

  testWidgets('Leaving notification setup stops its active local test', (
    tester,
  ) async {
    final service = _FakeNotificationService(_settings());
    final controller = NotificationSetupController(service);
    addTearDown(controller.dispose);
    await tester.pumpWidget(
      MaterialApp(
        theme: buildAppTheme(),
        home: Builder(
          builder: (context) => Scaffold(
            body: FilledButton(
              key: const Key('open-notification-setup'),
              onPressed: () => Navigator.of(context).push<void>(
                MaterialPageRoute(
                  builder: (_) =>
                      NotificationSetupScreen(controller: controller),
                ),
              ),
              child: const Text('Konfiguracja'),
            ),
          ),
        ),
      ),
    );
    await _tap(tester, 'open-notification-setup');
    await _tap(tester, 'notification-test-button');
    await _tap(tester, 'confirm-notification-test-button');
    expect(service.showCalls, 1);
    expect(service.cancelCalls, 0);

    Navigator.of(tester.element(find.byType(NotificationSetupScreen))).pop();
    await tester.pumpAndSettle();

    expect(find.byType(NotificationSetupScreen), findsNothing);
    expect(service.vibrationStopCalls, 1);
    expect(service.cancelCalls, 0);
    expect(service.showCalls, 1);
    expect(tester.takeException(), isNull);
  });

  testWidgets(
    'Configuration and optional test fit a small screen at twice text size',
    (tester) async {
      tester.view.physicalSize = const Size(320, 568);
      tester.view.devicePixelRatio = 1;
      tester.platformDispatcher.textScaleFactorTestValue = 2;
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);
      addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);

      final service = _FakeNotificationService(_settings());
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await _pumpScreen(tester, controller);

      await _tap(tester, 'notification-test-button');
      expect(find.byType(AlertDialog), findsOneWidget);
      await _tap(tester, 'confirm-notification-test-button');
      await _tap(tester, 'cancel-notification-test-button');

      expect(controller.configured, isTrue);
      expect(
        find.byKey(const Key('notification-configured-status')),
        findsOneWidget,
      );
      expect(find.byType(CheckboxListTile), findsNothing);
      expect(service.showCalls, 1);
      expect(tester.takeException(), isNull);
    },
  );
}

Future<void> _pumpScreen(
  WidgetTester tester,
  NotificationSetupController controller,
) async {
  await tester.pumpWidget(
    MaterialApp(
      theme: buildAppTheme(),
      home: NotificationSetupScreen(controller: controller, onBack: () {}),
    ),
  );
  await tester.pumpAndSettle();
}

Future<void> _tap(WidgetTester tester, String key) async {
  final finder = find.byKey(Key(key));
  await tester.ensureVisible(finder);
  await tester.tap(finder);
  await tester.pumpAndSettle();
}

bool _enabled(WidgetTester tester, String key) {
  final finder = find.byKey(Key(key));
  final widget = tester.widget(finder);
  if (widget is ButtonStyleButton) return widget.onPressed != null;
  final button = find.descendant(
    of: finder,
    matching: find.byWidgetPredicate((widget) => widget is ButtonStyleButton),
  );
  return tester.widget<ButtonStyleButton>(button).onPressed != null;
}

NotificationSettings _settings({
  bool enabled = true,
  bool policyAccessGranted = true,
  bool channelBypassesDnd = true,
}) => NotificationSettings(
  supported: true,
  notificationsEnabled: enabled,
  policyAccessGranted: policyAccessGranted,
  channelCreated: true,
  channelEnabled: true,
  channelBypassesDnd: channelBypassesDnd,
  soundEnabled: true,
  vibrationEnabled: true,
  hasVibrator: true,
  alarmVolume: 5,
  alarmVolumeMax: 7,
  interruptionFilter: 1,
);

class _FakeNotificationService implements NotificationService {
  _FakeNotificationService(this.settings);

  NotificationSettings settings;
  Future<NotificationSettings>? statusResult;
  Object? statusError;
  bool grantOnPermission = false;
  int showCalls = 0;
  int permissionCalls = 0;
  int policyCalls = 0;
  int dndExceptionCalls = 0;
  int channelCalls = 0;
  int soundCalls = 0;
  int cancelCalls = 0;
  int vibrationStopCalls = 0;

  @override
  Future<NotificationSettings> getStatus() async {
    if (statusError != null) throw statusError!;
    if (statusResult != null) return statusResult!;
    return settings;
  }

  @override
  Future<void> requestPermission() async {
    permissionCalls++;
    if (grantOnPermission) settings = _settings();
  }

  @override
  Future<NotificationSettings> showTest() async {
    showCalls++;
    return settings;
  }

  @override
  Future<void> cancelTest() async {
    cancelCalls++;
  }

  @override
  Future<void> stopTestVibration() async {
    vibrationStopCalls++;
  }

  @override
  Future<void> openPolicySettings() async {
    policyCalls++;
  }

  @override
  Future<void> openDndExceptionSettings() async {
    dndExceptionCalls++;
  }

  @override
  Future<void> openChannelSettings() async {
    channelCalls++;
  }

  @override
  Future<void> openSoundSettings() async {
    soundCalls++;
  }
}
