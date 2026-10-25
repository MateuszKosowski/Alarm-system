import 'dart:async';
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/config/app_theme.dart';
import 'package:mobile/controller/notification_setup_controller.dart';
import 'package:mobile/controller/push_connection_controller.dart';
import 'package:mobile/model/notification_settings.dart';
import 'package:mobile/model/push_status.dart';
import 'package:mobile/model/remote_alarm_audio.dart';
import 'package:mobile/screens/notification_setup_screen.dart';
import 'package:mobile/service/notification_service.dart';
import 'package:mobile/service/push_notification_service.dart';
import 'package:mobile/service/remote_alarm_audio_service.dart';
import 'package:mobile/widgets/setup_status_line.dart';

void main() {
  testWidgets(
    'Display settings are reachable without changing sound settings',
    (tester) async {
      final service = _FakeNotificationService(_settings());
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await _pumpScreen(tester, controller);
      await _tap(tester, 'notification-visual-settings-button');
      expect(service.visualChannelCalls, 1);
      expect(service.channelCalls, 0);
      await _openDiagnostics(tester);
      expect(find.text('Dźwięk i wibracje alarmu'), findsOneWidget);
      await _tap(tester, 'notification-channel-settings-button');
      expect(service.channelCalls, 1);
      await _tap(tester, 'notification-visual-channel-settings-button');
      expect(service.visualChannelCalls, 2);
    },
  );

  for (final visualEnabled in [false, null]) {
    testWidgets(
      'Disabled trial opens the matching settings: visual=$visualEnabled',
      (tester) async {
        final service = _FakeNotificationService(
          _settings(channelEnabled: false, visualChannelEnabled: visualEnabled),
        );
        final controller = NotificationSetupController(service);
        addTearDown(controller.dispose);
        await _pumpScreen(tester, controller);
        expect(_enabled(tester, 'notification-test-button'), isFalse);
        expect(
        find.text('Powiadomienia: Wyłączone dla alarmów', findRichText: true),
          visualEnabled == false ? findsOneWidget : findsNothing,
        );
        expect(
          find.byKey(const Key('notification-permission-button')),
          findsNothing,
        );
        await _tap(tester, 'notification-test-settings-button');
        expect(service.visualChannelCalls, visualEnabled == false ? 1 : 0);
        expect(service.channelCalls, visualEnabled == false ? 0 : 1);
        expect(service.showCalls, 0);
      },
    );
  }

  testWidgets('Test stays disabled until notifications are enabled', (
    tester,
  ) async {
    final service = _FakeNotificationService(_settings(enabled: false));
    final controller = NotificationSetupController(service);
    addTearDown(controller.dispose);
    await _pumpScreen(tester, controller);

    expect(find.text('Ustaw alarmy szkolne'), findsOneWidget);
    expect(find.text('1. Pokaż alarm na ekranie'), findsOneWidget);
    expect(find.text('2. Usłysz alarm'), findsOneWidget);
    expect(find.text('3. Sprawdź alarm'), findsOneWidget);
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
        find.text('Ustawienia sprawdzone. Wypróbuj alarm poniżej.'),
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
      expect(find.text('3. Sprawdź alarm'), findsOneWidget);
      expect(controller.configured, isTrue);
      expect(controller.testSent, isFalse);
      expect(service.showCalls, 0);
    },
  );

  testWidgets(
    'Main setup uses plain language and reveals technical details on request',
    (tester) async {
      final service = _FakeNotificationService(_settings());
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await _pumpScreen(tester, controller);

      expect(find.text('Ustaw alarmy szkolne'), findsOneWidget);
      expect(find.text('Sprawdź ustawienia wyciszenia'), findsOneWidget);
      expect(find.text('Nie widzę tej opcji'), findsOneWidget);
      expect(find.text('Pomoc i diagnostyka'), findsOneWidget);
      expect(
        find.textContaining(
          RegExp(
            r'\bDND\b|kanał|strumie|polityk|\bFGS\b',
            caseSensitive: false,
          ),
          findRichText: true,
        ),
        findsNothing,
      );
      for (final key in [
        'notification-dnd-current-status',
        'notification-policy-button',
        'notification-channel-settings-button',
        'notification-copy-diagnostics-button',
        'notification-sound-guidance',
        'notification-bypass-settings-button',
      ]) {
        expect(find.byKey(Key(key)), findsNothing, reason: key);
      }

      await _openDiagnostics(tester);

      expect(find.text('Sprawdź sam dźwięk'), findsNothing);
      expect(find.byKey(const Key('alarm-audio-test-section')), findsNothing);

      for (final key in [
        'notification-dnd-current-status',
        'notification-policy-button',
        'notification-channel-settings-button',
        'notification-copy-diagnostics-button',
        'notification-sound-guidance',
      ]) {
        expect(find.byKey(Key(key)), findsOneWidget, reason: key);
      }
      expect(
        find.textContaining(
          'Wyjątek DND zapisany w kanale',
          findRichText: true,
        ),
        findsOneWidget,
      );
      expect(service.policyCalls, 0);
      expect(service.channelCalls, 0);

      // The alternate system screen is also an explicit choice, not a new
      // mandatory setting that appears when diagnostics are expanded.
      expect(
        find.byKey(const Key('notification-bypass-settings-button')),
        findsNothing,
      );
      await _tap(tester, 'notification-bypass-settings-button');
      expect(service.channelCalls, 1);
      expect(service.policyCalls, 0);
    },
  );

  testWidgets(
    'Returning from Android settings refreshes the automatic status',
    (tester) async {
      final service = _FakeNotificationService(_settings(enabled: false));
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
      service.settings = _settings(enabled: false);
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
    await _openDiagnostics(tester);
    await _openSoundHelp(tester);
    for (final key in [
      'notification-policy-button',
      'notification-dnd-exceptions-button',
      'notification-bypass-settings-button',
      'notification-channel-settings-button',
      'notification-sound-settings-button',
    ]) {
      expect(_enabled(tester, key), isTrue, reason: key);
    }
    await _tap(tester, 'notification-dnd-exceptions-button');
    expect(service.dndExceptionCalls, 1);
  });

  testWidgets('Refreshing unchanged settings keeps cards in place', (
    tester,
  ) async {
    final service = _FakeNotificationService(_settings());
    final controller = NotificationSetupController(service);
    addTearDown(controller.dispose);
    await _pumpScreen(tester, controller);

    final permissionTitle = find.text('1. Pokaż alarm na ekranie');
    final policyTitle = find.text('2. Usłysz alarm');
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
    expect(
      find.text(
        'Telefon spróbuje odtworzyć dźwięk i zawibrować przez kilka sekund.',
      ),
      findsOneWidget,
    );
    expect(find.text('Uruchom próbę'), findsOneWidget);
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
    'DND and channel shortcuts stay available without special policy access',
    (tester) async {
      final service = _FakeNotificationService(
        _settings(policyAccessGranted: false, channelBypassesDnd: false),
      );
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await _pumpScreen(tester, controller);

      await _openDiagnostics(tester);
      await _openSoundHelp(tester);
      for (final key in [
        'notification-policy-button',
        'notification-bypass-settings-button',
        'notification-dnd-exceptions-button',
      ]) {
        expect(_enabled(tester, key), isTrue, reason: key);
      }
      expect(_enabled(tester, 'notification-test-button'), isTrue);
      await _tap(tester, 'notification-policy-button');
      expect(service.policyCalls, 1);
      expect(service.channelCalls, 0);

      // Granting policy access alone does not enable the channel's exception.
      service.settings = _settings(channelBypassesDnd: false);
      await controller.refresh();
      await tester.pumpAndSettle();
      expect(
        find.text(
          'Specjalny dostęp do ustawień DND: Przyznany',
          findRichText: true,
        ),
        findsOneWidget,
      );
      expect(
        find.text(
          'Wyjątek DND zapisany w kanale: Wyłączone',
          findRichText: true,
        ),
        findsOneWidget,
      );
      expect(_enabled(tester, 'notification-test-button'), isTrue);
      await _tap(tester, 'notification-bypass-settings-button');
      expect(service.channelCalls, 1);
      expect(service.policyCalls, 1);
      expect(controller.settings!.channelBypassesDnd, isFalse);
      expect(_enabled(tester, 'notification-test-button'), isTrue);

      await _tap(tester, 'notification-dnd-exceptions-button');
      expect(service.dndExceptionCalls, 1);
      expect(service.channelCalls, 1);
      expect(service.policyCalls, 1);
      expect(controller.settings!.channelBypassesDnd, isFalse);
      expect(_enabled(tester, 'notification-test-button'), isTrue);

      // Read back Android's actual state instead of assuming the settings tap worked.
      service.settings = _settings();
      await controller.refresh();
      await tester.pumpAndSettle();
      expect(_enabled(tester, 'notification-policy-button'), isTrue);
      expect(_enabled(tester, 'notification-bypass-settings-button'), isTrue);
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
      expect(_enabled(tester, 'notification-policy-button'), isTrue);
      expect(_enabled(tester, 'notification-test-button'), isTrue);
      expect(service.showCalls, 0);
    },
  );

  for (final bypassesDnd in [false, true]) {
    testWidgets(
      'Disabled sound and vibration open app settings independently of DND bypass $bypassesDnd',
      (tester) async {
        final service = _FakeNotificationService(
          _settings(
            policyAccessGranted: false,
            channelBypassesDnd: bypassesDnd,
            soundEnabled: false,
            soundUsage: null,
            vibrationEnabled: false,
            alarmVolume: 7,
          ),
        );
        final controller = NotificationSetupController(service);
        addTearDown(controller.dispose);
        await _pumpScreen(tester, controller);

        expect(
          find.text('Telefon ma wyłączony dźwięk i wibracje alarmów.'),
          findsOneWidget,
        );
        expect(find.text('Włącz dźwięk i wibracje'), findsOneWidget);
        expect(
          find.text('Głośność alarmu: 100%', findRichText: true),
          findsOneWidget,
        );
        expect(_enabled(tester, 'notification-test-button'), isTrue);
        expect(_enabled(tester, 'notification-dnd-exceptions-button'), isTrue);
        expect(controller.configured, isFalse);
        expect(
          find.byKey(const Key('notification-policy-button')),
          findsNothing,
        );

        await _tap(tester, 'notification-app-sound-settings-button');

        expect(service.appSettingsCalls, 1);
        expect(service.channelCalls, 0);
        expect(service.dndExceptionCalls, 0);
        expect(service.policyCalls, 0);
        expect(service.soundCalls, 0);
        expect(find.text('Włącz dźwięk i wibracje'), findsOneWidget);
        expect(controller.settings!.soundEnabled, isFalse);
        expect(controller.settings!.vibrationEnabled, isFalse);
        expect(controller.configured, isFalse);

        await _openSoundHelp(tester);
        expect(
          find.textContaining('sprawdź „Dzwonek” i „Wibracja”'),
          findsOneWidget,
        );

        // Opening system settings does not grant anything. Only Android's
        // updated state after returning removes the repair action.
        tester.binding.handleAppLifecycleStateChanged(
          AppLifecycleState.inactive,
        );
        service.settings = _settings(
          policyAccessGranted: false,
          channelBypassesDnd: bypassesDnd,
        );
        tester.binding.handleAppLifecycleStateChanged(
          AppLifecycleState.resumed,
        );
        await tester.pumpAndSettle();

        expect(
          find.byKey(const Key('notification-app-sound-settings-button')),
          findsNothing,
        );
        expect(controller.configured, isTrue);
        expect(_enabled(tester, 'notification-test-button'), isTrue);
        expect(
          find.textContaining('Poszukaj AlarmSystem w wyjątkach'),
          findsOneWidget,
        );
      },
    );
  }

  for (final (soundEnabled, vibrationEnabled, repairLabel) in [
    (false, true, 'Włącz dźwięk'),
    (true, false, 'Włącz wibracje'),
  ]) {
    testWidgets('App repair targets only the disabled signal: $repairLabel', (
      tester,
    ) async {
      final service = _FakeNotificationService(
        _settings(
          soundEnabled: soundEnabled,
          vibrationEnabled: vibrationEnabled,
        ),
      );
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await _pumpScreen(tester, controller);

      expect(find.text(repairLabel), findsOneWidget);
      expect(find.text('Włącz dźwięk i wibracje'), findsNothing);
      expect(_enabled(tester, 'notification-test-button'), isTrue);

      await _tap(tester, 'notification-app-sound-settings-button');

      expect(service.appSettingsCalls, 1);
      expect(service.dndExceptionCalls, 0);
      expect(service.policyCalls, 0);
    });
  }

  testWidgets('Unknown settings and absent vibrator do not request a repair', (
    tester,
  ) async {
    final service = _FakeNotificationService(
      _settings(
        soundEnabled: false,
        vibrationEnabled: false,
        readErrors: const ['channel'],
      ),
    );
    final controller = NotificationSetupController(service);
    addTearDown(controller.dispose);
    await _pumpScreen(tester, controller);

    expect(
      find.byKey(const Key('notification-app-sound-settings-button')),
      findsNothing,
    );
    expect(
      find.byKey(const Key('notification-signal-repair-status')),
      findsNothing,
    );

    service.settings = _settings(vibrationEnabled: false, hasVibrator: false);
    await controller.refresh();
    await tester.pumpAndSettle();

    expect(
      find.byKey(const Key('notification-app-sound-settings-button')),
      findsNothing,
    );
    expect(find.text('Włącz wibracje'), findsNothing);
    expect(_enabled(tester, 'notification-test-button'), isTrue);
  });

  testWidgets(
    'Partial audio configuration still permits a bounded local test',
    (tester) async {
      final service = _FakeNotificationService(
        _settings(
          policyAccessGranted: false,
          channelBypassesDnd: false,
          soundEnabled: false,
          vibrationEnabled: false,
          hasVibrator: false,
          alarmVolume: 0,
          alarmStreamMuted: true,
          dndAllowance: AlarmAllowance.blocked,
        ),
      );
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await _pumpScreen(tester, controller);

      expect(controller.configured, isFalse);
      expect(_enabled(tester, 'notification-test-button'), isTrue);
      await _openDiagnostics(tester);
      expect(
        find.textContaining('Nieprzyznany — opcjonalny', findRichText: true),
        findsOneWidget,
      );
      await _tap(tester, 'notification-test-button');
      expect(
        find.text(
          'Telefon spróbuje odtworzyć dźwięk i zawibrować przez kilka sekund.',
        ),
        findsOneWidget,
      );
      await _tap(tester, 'confirm-notification-test-button');

      expect(service.showCalls, 1);
      expect(controller.testSent, isTrue);
      expect(controller.configured, isFalse);
      expect(
        find.byKey(const Key('notification-test-posted-status')),
        findsOneWidget,
      );
      expect(
        find.text(
          'Wysłano próbę. Sprawdź, czy słychać dźwięk i czuć wibracje.',
        ),
        findsOneWidget,
      );
      expect(
        find.byKey(const Key('notification-configured-status')),
        findsNothing,
      );
      await _tap(tester, 'cancel-notification-test-button');
      expect(service.cancelCalls, 1);
    },
  );

  testWidgets('Current DND status distinguishes allowed blocked and unknown', (
    tester,
  ) async {
    final service = _FakeNotificationService(_settings());
    final controller = NotificationSetupController(service);
    addTearDown(controller.dispose);
    await _pumpScreen(tester, controller);
    await _openDiagnostics(tester);

    for (final allowance in AlarmAllowance.values) {
      service.settings = _settings(dndAllowance: allowance);
      await controller.refresh();
      await tester.pumpAndSettle();
      final status = tester.widget<SetupStatusLine>(
        find.byKey(const Key('notification-dnd-current-status')),
      );
      expect(status.enabled, switch (allowance) {
        AlarmAllowance.allowed => true,
        AlarmAllowance.blocked => false,
        AlarmAllowance.unknown => null,
      });
      expect(_enabled(tester, 'notification-test-button'), isTrue);
    }
    expect(controller.configured, isFalse);
  });

  testWidgets('Unread settings are not displayed as rejected permissions', (
    tester,
  ) async {
    final service = _FakeNotificationService(
      _settings(
        policyAccessGranted: false,
        readErrors: const ['policyAccessGranted', 'channel'],
      ),
    );
    final controller = NotificationSetupController(service);
    addTearDown(controller.dispose);
    await _pumpScreen(tester, controller);
    await _openDiagnostics(tester);

    expect(
      find.text(
        'Specjalny dostęp do ustawień DND: Nieustalone',
        findRichText: true,
      ),
      findsOneWidget,
    );
    expect(
      find.text(
        'Wyjątek DND zapisany w kanale: Nieustalone',
        findRichText: true,
      ),
      findsOneWidget,
    );
    expect(
      find.textContaining('Nieprzyznany — opcjonalny', findRichText: true),
      findsNothing,
    );
    expect(_enabled(tester, 'notification-dnd-exceptions-button'), isTrue);
    expect(_enabled(tester, 'notification-channel-settings-button'), isTrue);
    expect(_enabled(tester, 'notification-test-button'), isFalse);
  });

  testWidgets(
    'Default channel importance supports audio and volume is a percentage',
    (tester) async {
      final service = _FakeNotificationService(_settings(channelImportance: 3));
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await _pumpScreen(tester, controller);

      expect(controller.configured, isTrue);
      expect(
        find.text('Głośność alarmu: 71%', findRichText: true),
        findsOneWidget,
      );
      await _openDiagnostics(tester);
      expect(
        find.text('Alarmy aplikacji: Włączone', findRichText: true),
        findsOneWidget,
      );
      expect(
        find.text(
          'Wyciszenie strumienia alarmów: Niewyciszony',
          findRichText: true,
        ),
        findsOneWidget,
      );
      service.settings = _settings(alarmStreamMuted: null);
      await controller.refresh();
      await tester.pumpAndSettle();
      expect(
        find.text(
          'Wyciszenie strumienia alarmów: Nieustalone',
          findRichText: true,
        ),
        findsOneWidget,
      );
      expect(controller.configured, isFalse);
      expect(_enabled(tester, 'notification-test-button'), isTrue);
    },
  );

  testWidgets(
    'Volume guidance describes the shared player independently of channel attributes',
    (tester) async {
      final service = _FakeNotificationService(_settings(soundUsage: 5));
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await _pumpScreen(tester, controller);
      await _openDiagnostics(tester);

      String guidance() => tester
          .widget<Text>(find.byKey(const Key('notification-sound-guidance')))
          .data!;
      expect(guidance(), 'Dźwięk korzysta z głośności alarmów.');
      expect(controller.configured, isTrue);
      expect(_enabled(tester, 'notification-channel-settings-button'), isTrue);
      expect(_enabled(tester, 'notification-test-button'), isTrue);

      service.settings = _settings(soundUsage: null);
      await controller.refresh();
      await tester.pumpAndSettle();
      expect(guidance(), 'Dźwięk korzysta z głośności alarmów.');
      expect(controller.configured, isTrue);

      service.settings = _settings(
        soundUsage: 4,
        readErrors: const ['channel'],
      );
      await controller.refresh();
      await tester.pumpAndSettle();
      expect(guidance(), 'Dźwięk korzysta z głośności alarmów.');
      expect(controller.configured, isFalse);
    },
  );

  testWidgets('Copying diagnostics refreshes state and excludes push secrets', (
    tester,
  ) async {
    String? copied;
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
      SystemChannels.platform,
      (call) async {
        if (call.method == 'Clipboard.setData') {
          copied = (call.arguments as Map)['text'] as String;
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
    final service = _FakeNotificationService(_settings(appVersion: 'old'));
    final controller = NotificationSetupController(service);
    final pushController = PushConnectionController(
      _FakePushNotificationService(
        const PushStatus(
          supported: true,
          enabled: true,
          registered: true,
          foregroundServiceEnabled: true,
          deviceToken: 'secret-pushy-token',
          revokedApiBaseUrl: 'https://secret.example',
          revokedDeviceId: 'private-device-id',
          schoolAlarms: [
            {'person': 'Private Person'},
          ],
        ),
      ),
    );
    addTearDown(controller.dispose);
    addTearDown(pushController.dispose);
    await _pumpScreen(tester, controller, pushController: pushController);
    expect(find.text('4. Sprawdź alarm'), findsOneWidget);
    expect(find.text('3. Sprawdź alarm'), findsNothing);
    final readsBefore = service.statusCalls;
    service.settings = _settings(appVersion: 'fresh');

    await _tap(tester, 'notification-copy-diagnostics-button');

    expect(service.statusCalls, greaterThan(readsBefore));
    final report = jsonDecode(copied!) as Map<String, dynamic>;
    expect((report['device'] as Map)['appVersion'], 'fresh');
    expect(report['remoteAudio'], {
      'status': 'unknown',
      'statusAvailable': false,
    });
    expect(copied, contains('foregroundServiceEnabled'));
    expect(copied, isNot(contains('secret-pushy-token')));
    expect(copied, isNot(contains('secret.example')));
    expect(copied, isNot(contains('private-device-id')));
    expect(copied, isNot(contains('Private Person')));
    expect(copied, isNot(contains('deviceToken')));
    expect(
      find.text('Skopiowano aktualną diagnostykę telefonu.'),
      findsOneWidget,
    );
  });

  testWidgets('Copy reads remote history without starting playback on entry', (
    tester,
  ) async {
    String? copied;
    final messenger = tester.binding.defaultBinaryMessenger;
    messenger.setMockMethodCallHandler(SystemChannels.platform, (call) async {
      if (call.method == 'Clipboard.setData') {
        copied = (call.arguments as Map)['text'] as String;
      }
      return null;
    });
    addTearDown(
      () => messenger.setMockMethodCallHandler(SystemChannels.platform, null),
    );
    final controller = NotificationSetupController(
      _FakeNotificationService(_settings()),
    );
    final remote = _FakeRemoteAlarmAudioService();
    addTearDown(controller.dispose);
    await _pumpScreen(tester, controller, remoteAlarmAudioService: remote);
    expect(remote.reads, 0);

    await _tap(tester, 'notification-copy-diagnostics-button');

    expect(remote.reads, 1);
    final report = jsonDecode(copied!) as Map<String, dynamic>;
    expect(report['remoteAudio']['status'], 'completed');
    expect(report['remoteAudio']['requestedAt'], '2026-10-23T11:00:00.000Z');
    expect(report['remoteAudio']['statusAvailable'], isTrue);
    expect(report['schemaVersion'], 5);
    expect(report, isNot(contains('audioTest')));
    expect(report['localTest']['status'], 'not_run');
    expect(report['remoteAudio'], isNot(contains('heard')));
    expect(copied, isNot(contains('private-')));
  });

  testWidgets(
    'A failed refresh cannot copy an earlier snapshot as current diagnostics',
    (tester) async {
      var copyCalls = 0;
      tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        SystemChannels.platform,
        (call) async {
          if (call.method == 'Clipboard.setData') copyCalls++;
          return null;
        },
      );
      addTearDown(
        () => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
          SystemChannels.platform,
          null,
        ),
      );
      final service = _FakeNotificationService(_settings());
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await _pumpScreen(tester, controller);
      service.statusError = StateError('Read failed');

      await _tap(tester, 'notification-copy-diagnostics-button');

      expect(copyCalls, 0);
      expect(
        find.textContaining('Diagnostyka nie została skopiowana.'),
        findsOneWidget,
      );
      expect(_enabled(tester, 'notification-dnd-exceptions-button'), isTrue);
      expect(_enabled(tester, 'notification-test-button'), isFalse);
    },
  );

  testWidgets(
    'A stale copy callback cannot export while the refresh is still pending',
    (tester) async {
      var copyCalls = 0;
      tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        SystemChannels.platform,
        (call) async {
          if (call.method == 'Clipboard.setData') copyCalls++;
          return null;
        },
      );
      addTearDown(
        () => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
          SystemChannels.platform,
          null,
        ),
      );
      final service = _FakeNotificationService(_settings(appVersion: 'old'));
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await _pumpScreen(tester, controller);
      await _openDiagnostics(tester);
      final copyCallback = tester
          .widget<OutlinedButton>(
            find.byKey(const Key('notification-copy-diagnostics-button')),
          )
          .onPressed!;
      final pendingStatus = Completer<NotificationSettings>();
      service.statusResult = pendingStatus.future;
      final refresh = controller.refresh();
      await tester.pump();
      expect(controller.busy, isTrue);

      copyCallback();
      await tester.pump();

      expect(copyCalls, 0);
      expect(
        find.textContaining('Diagnostyka nie została skopiowana.'),
        findsOneWidget,
      );
      pendingStatus.complete(_settings(appVersion: 'fresh'));
      await refresh;
      await tester.pumpAndSettle();
      expect(copyCalls, 0);
      expect(controller.busy, isFalse);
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
  NotificationSetupController controller, {
  PushConnectionController? pushController,
  RemoteAlarmAudioService remoteAlarmAudioService =
      const _UnavailableRemoteAlarmAudioService(),
}) async {
  await tester.pumpWidget(
    MaterialApp(
      theme: buildAppTheme(),
      home: NotificationSetupScreen(
        controller: controller,
        remoteAlarmAudioService: remoteAlarmAudioService,
        pushController: pushController,
        onBack: () {},
      ),
    ),
  );
  await tester.pumpAndSettle();
}

class _FakeRemoteAlarmAudioService implements RemoteAlarmAudioService {
  int reads = 0;

  @override
  Future<RemoteAlarmAudioSnapshot> getStatus() async {
    reads++;
    return RemoteAlarmAudioSnapshot.fromMap({
      'status': 'completed',
      'focusResult': 'granted',
      'foregroundServiceStarted': true,
      'requestedAt': '2026-10-23T11:00:00Z',
      'stopReason': 'completed',
      'alarmId': 'private-alarm',
    });
  }
}

class _UnavailableRemoteAlarmAudioService implements RemoteAlarmAudioService {
  const _UnavailableRemoteAlarmAudioService();

  @override
  Future<RemoteAlarmAudioSnapshot> getStatus() async =>
      throw const RemoteAlarmAudioUnavailable();
}

Future<void> _tap(WidgetTester tester, String key) async {
  if (find.byKey(Key(key)).evaluate().isEmpty) {
    if (const {
      'notification-policy-button',
      'notification-channel-settings-button',
      'notification-copy-diagnostics-button',
    }.contains(key)) {
      await _openDiagnostics(tester);
    } else if (key == 'notification-bypass-settings-button') {
      await _openSoundHelp(tester);
    }
  }
  final finder = find.byKey(Key(key));
  await tester.ensureVisible(finder);
  await tester.tap(finder);
  await tester.pumpAndSettle();
}

Future<void> _openDiagnostics(WidgetTester tester) async {
  if (find
      .byKey(const Key('notification-policy-button'))
      .evaluate()
      .isNotEmpty) {
    return;
  }
  final title = find.descendant(
    of: find.byKey(const Key('notification-diagnostics-section')),
    matching: find.text('Pomoc i diagnostyka'),
  );
  await tester.ensureVisible(title);
  await tester.tap(title);
  await tester.pumpAndSettle();
}

Future<void> _openSoundHelp(WidgetTester tester) async {
  if (find
      .byKey(const Key('notification-bypass-settings-button'))
      .evaluate()
      .isNotEmpty) {
    return;
  }
  final help = find.byKey(const Key('notification-sound-help-button'));
  await tester.ensureVisible(help);
  await tester.tap(help);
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
  bool channelEnabled = true,
  bool? visualChannelCreated,
  bool? visualChannelEnabled,
  bool soundEnabled = true,
  int? soundUsage = 4,
  bool vibrationEnabled = true,
  bool hasVibrator = true,
  int alarmVolume = 5,
  bool? alarmStreamMuted = false,
  int channelImportance = 4,
  AlarmAllowance dndAllowance = AlarmAllowance.allowed,
  List<String> readErrors = const [],
  String? appVersion,
}) => NotificationSettings(
  supported: true,
  notificationsEnabled: enabled,
  policyAccessGranted: policyAccessGranted,
  channelCreated: true,
  channelEnabled: channelEnabled,
  visualChannelCreated: visualChannelCreated,
  visualChannelEnabled: visualChannelEnabled,
  channelBypassesDnd: channelBypassesDnd,
  soundEnabled: soundEnabled,
  soundUsage: soundUsage,
  vibrationEnabled: vibrationEnabled,
  hasVibrator: hasVibrator,
  alarmVolume: alarmVolume,
  alarmVolumeMax: 7,
  interruptionFilter: 1,
  channelImportance: channelImportance,
  alarmStreamMuted: alarmStreamMuted,
  dndAllowance: dndAllowance,
  readErrors: readErrors,
  appVersion: appVersion,
);

class _FakeNotificationService implements NotificationService {
  _FakeNotificationService(this.settings);

  NotificationSettings settings;
  Future<NotificationSettings>? statusResult;
  Object? statusError;
  bool grantOnPermission = false;
  int showCalls = 0;
  int permissionCalls = 0;
  int appSettingsCalls = 0;
  int policyCalls = 0;
  int dndExceptionCalls = 0;
  int channelCalls = 0;
  int visualChannelCalls = 0;
  int soundCalls = 0;
  int cancelCalls = 0;
  int vibrationStopCalls = 0;
  int statusCalls = 0;

  @override
  Future<NotificationSettings> getStatus() async {
    statusCalls++;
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
  Future<void> openAppNotificationSettings() async {
    appSettingsCalls++;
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
  Future<void> openVisualChannelSettings() async {
    visualChannelCalls++;
  }

  @override
  Future<void> openSoundSettings() async {
    soundCalls++;
  }
}

class _FakePushNotificationService implements PushNotificationService {
  _FakePushNotificationService(this.status);

  final PushStatus status;

  @override
  Future<PushStatus> getStatus() async => status;

  @override
  Future<PushStatus> connect() async => status;

  @override
  Future<PushStatus> disconnect() async => status;

  @override
  Future<void> openBatterySettings() async {}
}
