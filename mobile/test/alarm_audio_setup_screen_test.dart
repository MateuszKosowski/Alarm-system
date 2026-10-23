import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/config/app_theme.dart';
import 'package:mobile/controller/alarm_audio_test_controller.dart';
import 'package:mobile/controller/notification_setup_controller.dart';
import 'package:mobile/model/alarm_audio_test.dart';
import 'package:mobile/model/notification_settings.dart';
import 'package:mobile/model/remote_alarm_audio.dart';
import 'package:mobile/screens/notification_setup_screen.dart';
import 'package:mobile/service/alarm_audio_test_service.dart';
import 'package:mobile/service/notification_service.dart';
import 'package:mobile/service/remote_alarm_audio_service.dart';

void main() {
  testWidgets(
    'player experiment stays collapsed and cancellation never starts it',
    (tester) async {
      final audioService = _AudioService();
      final (notifications, audio) = _controllers(audioService);
      addTearDown(notifications.dispose);
      addTearDown(audio.dispose);
      await _pumpScreen(tester, notifications, audio);

      expect(find.byKey(const Key('alarm-audio-test-button')), findsNothing);
      expect(audioService.startCalls, 0);
      expect(audioService.readCalls, 0);
      await _openDiagnostics(tester);
      await _tap(tester, 'alarm-audio-test-button');
      expect(find.text('Sprawdzić sam dźwięk?'), findsOneWidget);
      expect(audioService.startCalls, 0);
      await tester.tap(find.text('Wróć'));
      await tester.pumpAndSettle();

      expect(audioService.startCalls, 0);
      expect(audio.attempted, isFalse);
      expect(find.text('Czy było słychać dźwięk?'), findsNothing);
    },
  );

  testWidgets(
    'completed playback asks the listener and copies their negative answer',
    (tester) async {
      String? copied;
      final messenger = tester.binding.defaultBinaryMessenger;
      messenger.setMockMethodCallHandler(SystemChannels.platform, (call) async {
        if (call.method == 'Clipboard.setData') {
          copied = (call.arguments as Map)['text'] as String?;
        }
        return null;
      });
      addTearDown(() {
        messenger.setMockMethodCallHandler(SystemChannels.platform, null);
      });
      final audioService = _AudioService();
      final (notifications, audio) = _controllers(audioService);
      addTearDown(notifications.dispose);
      addTearDown(audio.dispose);
      await _pumpScreen(tester, notifications, audio);
      await _openDiagnostics(tester);
      await _tap(tester, 'alarm-audio-test-button');
      await _tap(tester, 'confirm-alarm-audio-test-button');

      expect(audioService.startCalls, 1);
      expect(find.text('Próba zakończona.'), findsOneWidget);
      expect(find.text('Czy było słychać dźwięk?'), findsOneWidget);
      expect(audio.heard, isNull);
      await _tap(tester, 'alarm-audio-test-heard-no');
      expect(audio.heard, isFalse);
      await _tap(tester, 'notification-copy-diagnostics-button');

      final report = jsonDecode(copied!) as Map<String, dynamic>;
      expect(report['audioTest']['status'], 'completed');
      expect(report['audioTest']['statusAvailable'], isTrue);
      expect(report['audioTest']['settingsChangedSinceAttempt'], isFalse);
      expect(report['audioTest']['manualObservation']['heard'], isFalse);
      expect(report['audioTest']['manualObservation']['observedAt'], isNotNull);
      expect(report['localTest']['status'], 'not_run');
      expect(copied, isNot(contains('private-')));
    },
  );

  testWidgets('leaving the screen stops an active player attempt', (
    tester,
  ) async {
    final audioService = _AudioService()..status = 'playing';
    final (notifications, audio) = _controllers(audioService);
    addTearDown(notifications.dispose);
    addTearDown(audio.dispose);
    await _pumpScreen(tester, notifications, audio);
    await _openDiagnostics(tester);
    await _tap(tester, 'alarm-audio-test-button');
    await _tap(tester, 'confirm-alarm-audio-test-button', settle: false);
    expect(audio.active, isTrue);
    expect(
      find.byKey(const Key('stop-alarm-audio-test-button')),
      findsOneWidget,
    );
    expect(find.text('Czy było słychać dźwięk?'), findsNothing);

    await tester.pumpWidget(const MaterialApp(home: SizedBox()));
    await tester.pump();

    expect(audioService.stopCalls, 1);
    expect(tester.takeException(), isNull);
    final readsAfterExit = audioService.readCalls;
    await tester.pump(const Duration(seconds: 1));
    expect(audioService.readCalls, readsAfterExit);
  });

  testWidgets(
    'audio experiment and listening controls fit narrow enlarged text',
    (tester) async {
      tester.view.physicalSize = const Size(320, 568);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);
      final audioService = _AudioService();
      final (notifications, audio) = _controllers(audioService);
      addTearDown(notifications.dispose);
      addTearDown(audio.dispose);
      await _pumpScreen(tester, notifications, audio, textScale: 2);
      await _openDiagnostics(tester);
      expect(tester.takeException(), isNull);
      await _tap(tester, 'alarm-audio-test-button');
      expect(tester.takeException(), isNull);
      await _tap(tester, 'confirm-alarm-audio-test-button');
      await _tap(tester, 'alarm-audio-test-heard-no');

      expect(audio.heard, isFalse);
      expect(tester.takeException(), isNull);
    },
  );
}

(NotificationSetupController, AlarmAudioTestController) _controllers(
  _AudioService service,
) => (
  NotificationSetupController(_NotificationService()),
  AlarmAudioTestController(service),
);

Future<void> _pumpScreen(
  WidgetTester tester,
  NotificationSetupController notifications,
  AlarmAudioTestController audio, {
  double textScale = 1,
}) async {
  await tester.pumpWidget(
    MaterialApp(
      theme: buildAppTheme(),
      builder: (context, child) => MediaQuery(
        data: MediaQuery.of(context)
            .copyWith(textScaler: TextScaler.linear(textScale)),
        child: child!,
      ),
      home: NotificationSetupScreen(
        controller: notifications,
        audioTestController: audio,
        remoteAlarmAudioService: const _UnavailableRemoteAlarmAudioService(),
      ),
    ),
  );
  await tester.pumpAndSettle();
}

class _UnavailableRemoteAlarmAudioService implements RemoteAlarmAudioService {
  const _UnavailableRemoteAlarmAudioService();

  @override
  Future<RemoteAlarmAudioSnapshot> getStatus() async =>
      throw const RemoteAlarmAudioUnavailable();
}

Future<void> _openDiagnostics(WidgetTester tester) async {
  final title = find.descendant(
    of: find.byKey(const Key('notification-diagnostics-section')),
    matching: find.text('Pomoc i diagnostyka'),
  );
  await tester.ensureVisible(title);
  await tester.tap(title);
  await tester.pumpAndSettle();
}

Future<void> _tap(WidgetTester tester, String key, {bool settle = true}) async {
  final finder = find.byKey(Key(key));
  await tester.ensureVisible(finder);
  await tester.tap(finder);
  if (settle) {
    await tester.pumpAndSettle();
  } else {
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 300));
  }
}

class _AudioService implements AlarmAudioTestService {
  String status = 'completed';
  int startCalls = 0;
  int readCalls = 0;
  int stopCalls = 0;

  AlarmAudioTestSnapshot get snapshot => AlarmAudioTestSnapshot.fromMap({
    'attemptId': 1,
    'requestedAt': '2026-10-23T12:00:00Z',
    'startedAt': '2026-10-23T12:00:00.100Z',
    'finishedAt': status == 'completed' ? '2026-10-23T12:00:04Z' : null,
    'status': status,
    'focusResult': 'granted',
    'preconditions': {
      'soundUri': 'private-sound',
      'deviceToken': 'private-token',
    },
  });

  @override
  Future<AlarmAudioTestSnapshot> start() async {
    startCalls++;
    return snapshot;
  }

  @override
  Future<AlarmAudioTestSnapshot> getStatus() async {
    readCalls++;
    return snapshot;
  }

  @override
  Future<AlarmAudioTestSnapshot> stop({
    int? attemptId,
    String reason = 'user_stopped',
  }) async {
    stopCalls++;
    status = 'stopped';
    return snapshot;
  }
}

class _NotificationService implements NotificationService {
  static const settings = NotificationSettings(
    supported: true,
    notificationsEnabled: true,
    channelCreated: true,
    channelEnabled: true,
    channelImportance: 4,
    soundEnabled: true,
    soundUsage: 4,
    vibrationEnabled: true,
    hasVibrator: true,
    alarmVolume: 7,
    alarmVolumeMax: 7,
    alarmStreamMuted: false,
    ringerMode: 1,
    interruptionFilter: 1,
    dndAllowance: AlarmAllowance.allowed,
  );

  @override
  Future<NotificationSettings> getStatus() async => settings;
  @override
  Future<NotificationSettings> showTest() async => settings;
  @override
  Future<void> requestPermission() async {}
  @override
  Future<void> cancelTest() async {}
  @override
  Future<void> stopTestVibration() async {}
  @override
  Future<void> openAppNotificationSettings() async {}
  @override
  Future<void> openChannelSettings() async {}
  @override
  Future<void> openDndExceptionSettings() async {}
  @override
  Future<void> openPolicySettings() async {}
  @override
  Future<void> openSoundSettings() async {}
}
