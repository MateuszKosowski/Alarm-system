import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/controller/notification_setup_controller.dart';
import 'package:mobile/model/notification_settings.dart';
import 'package:mobile/service/notification_service.dart';

void main() {
  test('Configuration is unknown until Android settings are read', () async {
    final service = _FakeNotificationService(_settings());
    final controller = NotificationSetupController(service);
    addTearDown(controller.dispose);

    expect(controller.settings, isNull);
    expect(controller.configured, isFalse);
    await controller.refresh();

    expect(controller.configured, isTrue);
    expect(controller.testSent, isFalse);
    expect(service.showCalls, 0);
  });

  test(
    'Only missing notification prerequisites prevent the local test',
    () async {
      final blocked = <NotificationSettings>[
        const NotificationSettings(),
        _settings(notificationsEnabled: false),
        _settings(channelCreated: false),
        _settings(channelEnabled: false),
      ];

      for (final settings in blocked) {
        final service = _FakeNotificationService(settings);
        final controller = NotificationSetupController(service);
        await controller.refresh();
        expect(controller.configured, isFalse);
        await controller.runTest();

        expect(service.showCalls, 0);
        expect(controller.testSent, isFalse);
        expect(controller.configured, isFalse);
        expect(controller.error, isNotNull);
        expect(controller.busy, isFalse);
        controller.dispose();
      }
    },
  );

  test(
    'Audio restrictions allow a test without confirming configuration',
    () async {
      for (final settings in [
        _settings(soundEnabled: false),
        _settings(alarmVolume: 0),
        _settings(alarmVolumeMax: 0),
        _settings(interruptionFilter: 3),
        _settings(interruptionFilter: 2),
      ]) {
        final service = _FakeNotificationService(settings);
        final controller = NotificationSetupController(service);

        await controller.runTest();

        expect(service.showCalls, 1);
        expect(controller.testSent, isTrue);
        expect(controller.lastTestAt, isNotNull);
        expect(controller.configured, isFalse);
        expect(controller.error, isNull);
        controller.dispose();
      }
    },
  );

  test(
    'Policy access, channel bypass and vibration are separate from audio',
    () async {
      final service = _FakeNotificationService(
        _settings(
          policyAccessGranted: false,
          channelBypassesDnd: false,
          vibrationEnabled: false,
          hasVibrator: false,
        ),
      );
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);

      await controller.runTest();

      expect(controller.configured, isTrue);
      expect(controller.testSent, isTrue);
      expect(service.showCalls, 1);
    },
  );

  test(
    'Permission grant, revocation and restoration update automatically',
    () async {
      final service = _FakeNotificationService(
        _settings(notificationsEnabled: false),
      );
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await controller.requestPermission();
      expect(controller.configured, isFalse);

      service.settings = _settings();
      await controller.refresh();
      expect(controller.configured, isTrue);

      service.settings = _settings(notificationsEnabled: false);
      await controller.refresh();
      expect(controller.configured, isFalse);

      service.settings = _settings();
      await controller.refresh();
      expect(controller.configured, isTrue);
      expect(service.permissionCalls, 1);
      expect(service.showCalls, 0);
    },
  );

  test(
    'Audible settings changes remain configured without another test',
    () async {
      final service = _FakeNotificationService(_settings(ringerSilent: true));
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await controller.runTest();
      expect(controller.configured, isTrue);
      expect(controller.testSent, isTrue);

      service.settings = _settings(alarmVolume: 2);
      await controller.refresh();

      expect(controller.configured, isTrue);
      expect(controller.testSent, isFalse);
      expect(service.showCalls, 1);
      expect(service.cancelCalls, 0);
    },
  );

  test(
    'Failed current settings reads invalidate the old ready snapshot',
    () async {
      final service = _FakeNotificationService(_settings());
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await controller.runTest();
      expect(controller.configured, isTrue);
      expect(controller.testSent, isTrue);

      service.statusFailure = StateError('Status unavailable.');
      await controller.refresh();
      expect(controller.settings, isNull);
      expect(controller.statusUnavailable, isTrue);
      expect(controller.configured, isFalse);
      expect(controller.testSent, isFalse);
      expect(controller.error, isNotNull);

      service.statusFailure = null;
      await controller.refresh();
      expect(controller.configured, isTrue);
      expect(controller.statusUnavailable, isFalse);
      expect(controller.error, isNull);
      expect(service.showCalls, 1);
    },
  );

  test(
    'Read failures cannot restore a snapshot carried by an exception',
    () async {
      final service = _FakeNotificationService(_settings());
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await controller.refresh();
      service.statusFailure = NotificationFailure(
        'Nie można odczytać ustawień.',
        settings: _settings(),
      );

      await controller.runTest();

      expect(controller.settings, isNull);
      expect(controller.configured, isFalse);
      expect(controller.error, 'Nie można odczytać ustawień.');
      expect(service.showCalls, 0);
    },
  );

  test(
    'A failed settings read after opening settings removes ready status',
    () async {
      final service = _FakeNotificationService(_settings());
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await controller.refresh();
      service.statusFailure = StateError('Status unavailable.');

      await controller.openChannelSettings();

      expect(controller.configured, isFalse);
      expect(controller.settings, isNull);
      expect(controller.error, isNotNull);
    },
  );

  test(
    'A fresh native check prevents testing after settings are revoked',
    () async {
      final service = _FakeNotificationService(_settings());
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await controller.refresh();
      expect(controller.configured, isTrue);

      service.settings = _settings(notificationsEnabled: false);
      await controller.runTest();

      expect(service.statusCalls, 2);
      expect(service.showCalls, 0);
      expect(controller.configured, isFalse);
      expect(controller.testSent, isFalse);
      expect(controller.error, isNotNull);
    },
  );

  test('Opening DND exceptions refreshes the real configuration', () async {
    final service = _FakeNotificationService(_settings());
    final controller = NotificationSetupController(service);
    addTearDown(controller.dispose);
    await controller.runTest();
    expect(controller.testSent, isTrue);
    final readsBefore = service.statusCalls;
    service.settings = _settings(
      channelBypassesDnd: false,
      interruptionFilter: 2,
    );

    await controller.openDndExceptionSettings();

    expect(service.dndExceptionCalls, 1);
    expect(service.statusCalls, readsBefore + 1);
    expect(controller.configured, isFalse);
    expect(controller.testSent, isFalse);
    expect(controller.error, isNull);
  });

  test(
    'A DND settings launch failure is reported without confirming readiness',
    () async {
      final service =
          _FakeNotificationService(
              _settings(channelBypassesDnd: false, interruptionFilter: 2),
            )
            ..dndExceptionFailure = const NotificationFailure(
              'Nie można otworzyć ustawień.',
            );
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await controller.refresh();
      final readsBefore = service.statusCalls;

      await controller.openDndExceptionSettings();

      expect(service.dndExceptionCalls, 1);
      expect(service.statusCalls, readsBefore);
      expect(controller.configured, isFalse);
      expect(controller.error, 'Nie można otworzyć ustawień.');
      expect(controller.busy, isFalse);
    },
  );

  test(
    'A second tap during posting cannot post a duplicate notification',
    () async {
      final posted = Completer<NotificationSettings>();
      final service = _FakeNotificationService(_settings())
        ..postResult = posted.future;
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);

      final first = controller.runTest();
      await Future<void>.delayed(Duration.zero);
      expect(service.showCalls, 1);
      await controller.runTest();
      expect(service.showCalls, 1);

      posted.complete(service.settings);
      await first;
      expect(controller.testSent, isTrue);
      expect(controller.configured, isTrue);
      expect(controller.busy, isFalse);
    },
  );

  test('A failed post retains known configuration and allows retry', () async {
    final service = _FakeNotificationService(_settings())
      ..postFailure = const NotificationFailure('Test został zablokowany.');
    final controller = NotificationSetupController(service);
    addTearDown(controller.dispose);

    await controller.runTest();
    expect(controller.testSent, isFalse);
    expect(controller.configured, isTrue);
    expect(controller.error, 'Test został zablokowany.');
    expect(controller.busy, isFalse);
    expect(service.cancelCalls, 1);
    expect(service.vibrationStopCalls, 0);

    service.postFailure = null;
    await controller.runTest();
    expect(controller.error, isNull);
    expect(controller.testSent, isTrue);
  });

  test('A failed post can report newly blocked Android settings', () async {
    final service = _FakeNotificationService(_settings())
      ..postFailure = NotificationFailure(
        'Ustawienia blokują test.',
        settings: _settings(soundEnabled: false),
      );
    final controller = NotificationSetupController(service);
    addTearDown(controller.dispose);

    await controller.runTest();

    expect(controller.configured, isFalse);
    expect(controller.settings!.soundEnabled, isFalse);
    expect(controller.error, 'Ustawienia blokują test.');
    expect(service.cancelCalls, 1);
  });

  test(
    'A posted test does not confirm audibility when sound becomes disabled',
    () async {
      final service = _FakeNotificationService(_settings())
        ..postResult = Future.value(_settings(soundEnabled: false));
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);

      await controller.runTest();

      expect(service.showCalls, 1);
      expect(controller.testSent, isTrue);
      expect(controller.configured, isFalse);
      expect(controller.error, isNull);
      expect(service.cancelCalls, 0);
      expect(service.vibrationStopCalls, 0);
    },
  );

  test(
    'A deferred native result after disposal cannot notify or post',
    () async {
      final status = Completer<NotificationSettings>();
      final service = _FakeNotificationService(_settings())
        ..statusResult = status.future;
      final controller = NotificationSetupController(service);
      var updates = 0;
      controller.addListener(() => updates++);

      final pending = controller.runTest();
      expect(updates, 1);
      controller.dispose();
      status.complete(service.settings);
      await pending;

      expect(service.showCalls, 0);
      expect(updates, 1);
    },
  );

  test('Leaving during a status check never starts the native test', () async {
    final status = Completer<NotificationSettings>();
    final service = _FakeNotificationService(_settings())
      ..statusResult = status.future;
    final controller = NotificationSetupController(service);
    addTearDown(controller.dispose);
    var updates = 0;
    controller.addListener(() => updates++);

    final pending = controller.runTest();
    await Future<void>.delayed(Duration.zero);
    expect(service.statusCalls, 1);
    await controller.stopOnExit();
    final updatesAtExit = updates;
    status.complete(service.settings);
    await pending;

    expect(service.showCalls, 0);
    expect(service.cancelCalls, 0);
    expect(service.vibrationStopCalls, 0);
    expect(controller.testSent, isFalse);
    expect(controller.configured, isFalse);
    expect(controller.error, isNull);
    expect(updates, updatesAtExit);
  });

  test('An old failed read after exit cannot erase known settings', () async {
    final service = _FakeNotificationService(_settings());
    final controller = NotificationSetupController(service);
    addTearDown(controller.dispose);
    await controller.refresh();
    final status = Completer<NotificationSettings>();
    service.statusResult = status.future;

    final pending = controller.refresh();
    await Future<void>.delayed(Duration.zero);
    await controller.stopOnExit();
    status.completeError(StateError('Late read failed.'));
    await pending;

    expect(controller.configured, isTrue);
    expect(controller.error, isNull);
  });

  test(
    'Leaving during posting stops vibration and keeps the late notification',
    () async {
      final posted = Completer<NotificationSettings>();
      final service = _FakeNotificationService(_settings())
        ..postResult = posted.future;
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      var updates = 0;
      controller.addListener(() => updates++);

      final pending = controller.runTest();
      await Future<void>.delayed(Duration.zero);
      expect(service.showCalls, 1);
      await controller.stopOnExit();
      expect(service.vibrationStopCalls, 1);
      final updatesAtExit = updates;
      await controller.stopOnExit();
      expect(service.vibrationStopCalls, 1);
      posted.complete(service.settings);
      await pending;

      expect(service.vibrationStopCalls, 2);
      expect(service.cancelCalls, 0);
      expect(controller.testSent, isFalse);
      expect(controller.configured, isTrue);
      expect(controller.busy, isFalse);
      expect(updates, updatesAtExit);
    },
  );

  test('A blocked late post is removed instead of being retained', () async {
    final posted = Completer<NotificationSettings>();
    final service = _FakeNotificationService(_settings())
      ..postResult = posted.future;
    final controller = NotificationSetupController(service);
    addTearDown(controller.dispose);

    final pending = controller.runTest();
    await Future<void>.delayed(Duration.zero);
    await controller.stopOnExit();
    posted.complete(_settings(notificationsEnabled: false));
    await pending;

    expect(service.vibrationStopCalls, 1);
    expect(service.cancelCalls, 1);
    expect(controller.testSent, isFalse);
  });

  test('Disposal stops a pending post and ignores its late receipt', () async {
    final posted = Completer<NotificationSettings>();
    final service = _FakeNotificationService(_settings())
      ..postResult = posted.future;
    final controller = NotificationSetupController(service);
    var updates = 0;
    controller.addListener(() => updates++);

    final pending = controller.runTest();
    await Future<void>.delayed(Duration.zero);
    expect(service.showCalls, 1);
    controller.dispose();
    controller.dispose();
    final updatesAtExit = updates;
    posted.complete(service.settings);
    await pending;

    expect(service.vibrationStopCalls, 2);
    expect(service.cancelCalls, 0);
    expect(controller.testSent, isFalse);
    expect(updates, updatesAtExit);
  });

  test(
    'Exit preserves configuration and notification while stopping vibration',
    () async {
      final service = _FakeNotificationService(_settings());
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await controller.runTest();
      expect(controller.configured, isTrue);

      await controller.stopOnExit();

      expect(service.vibrationStopCalls, 1);
      expect(service.cancelCalls, 0);
      expect(controller.configured, isTrue);
      expect(controller.testSent, isFalse);
      await controller.refresh();
      expect(controller.configured, isTrue);
    },
  );

  test('A reopened route waits for the old native post to settle', () async {
    final posted = Completer<NotificationSettings>();
    final service = _FakeNotificationService(_settings())
      ..postResult = posted.future;
    final controller = NotificationSetupController(service);
    addTearDown(controller.dispose);

    final pending = controller.runTest();
    await Future<void>.delayed(Duration.zero);
    await controller.stopOnExit();
    await controller.refresh();
    await controller.runTest();
    expect(service.showCalls, 1);
    posted.complete(service.settings);
    await pending;
    expect(controller.testSent, isFalse);
    expect(service.vibrationStopCalls, 2);
    expect(service.cancelCalls, 0);
    expect(controller.configured, isTrue);

    service.postResult = null;
    await controller.runTest();
    expect(service.showCalls, 2);
    expect(controller.testSent, isTrue);
  });

  test('Native vibration stop failures do not escape route disposal', () async {
    final service = _FakeNotificationService(_settings())
      ..vibrationStopFailure = StateError('Native channel is already closed.');
    final controller = NotificationSetupController(service);
    await controller.runTest();

    await controller.stopOnExit();
    controller.dispose();

    expect(service.vibrationStopCalls, 1);
    expect(service.cancelCalls, 0);
    expect(controller.testSent, isFalse);
    expect(controller.configured, isTrue);
    expect(controller.error, isNull);
  });

  test('Explicitly removing a test clears the native notification', () async {
    final service = _FakeNotificationService(_settings());
    final controller = NotificationSetupController(service);
    addTearDown(controller.dispose);
    await controller.runTest();

    await controller.cancelTest();
    await controller.stopOnExit();

    expect(service.cancelCalls, 1);
    expect(service.vibrationStopCalls, 0);
    expect(controller.configured, isTrue);
  });

  test('A refresh requested during a system prompt runs afterwards', () async {
    final permission = Completer<void>();
    final service = _FakeNotificationService(
      _settings(notificationsEnabled: false),
    )..permissionResult = permission.future;
    final controller = NotificationSetupController(service);
    addTearDown(controller.dispose);

    final request = controller.requestPermission();
    await controller.refresh();
    service.settings = _settings();
    permission.complete();
    await request;

    expect(service.statusCalls, 2);
    expect(controller.configured, isTrue);
    expect(controller.testSent, isFalse);
    expect(controller.busy, isFalse);
  });

  test(
    'Ending the preview does not revoke the Android configuration',
    () async {
      final service = _FakeNotificationService(_settings());
      final controller = NotificationSetupController(service);
      addTearDown(controller.dispose);
      await controller.runTest();

      controller.reset();

      expect(controller.configured, isTrue);
      expect(controller.testSent, isFalse);
      expect(service.cancelCalls, 0);
      expect(service.showCalls, 1);
    },
  );
}

NotificationSettings _settings({
  bool notificationsEnabled = true,
  bool policyAccessGranted = true,
  bool channelBypassesDnd = true,
  bool channelCreated = true,
  bool channelEnabled = true,
  bool soundEnabled = true,
  bool vibrationEnabled = true,
  bool hasVibrator = true,
  bool ringerSilent = false,
  int alarmVolume = 5,
  int alarmVolumeMax = 7,
  int interruptionFilter = 1,
}) => NotificationSettings(
  supported: true,
  notificationsEnabled: notificationsEnabled,
  policyAccessGranted: policyAccessGranted,
  channelCreated: channelCreated,
  channelEnabled: channelEnabled,
  channelBypassesDnd: channelBypassesDnd,
  soundEnabled: soundEnabled,
  vibrationEnabled: vibrationEnabled,
  hasVibrator: hasVibrator,
  ringerSilent: ringerSilent,
  alarmVolume: alarmVolume,
  alarmVolumeMax: alarmVolumeMax,
  interruptionFilter: interruptionFilter,
  channelImportance: 4,
  soundUsage: 4,
  alarmStreamMuted: false,
);

class _FakeNotificationService implements NotificationService {
  _FakeNotificationService(this.settings);

  NotificationSettings settings;
  Future<NotificationSettings>? statusResult;
  Future<NotificationSettings>? postResult;
  Future<void>? permissionResult;
  Object? statusFailure;
  NotificationFailure? postFailure;
  Object? vibrationStopFailure;
  NotificationFailure? dndExceptionFailure;
  int statusCalls = 0;
  int showCalls = 0;
  int permissionCalls = 0;
  int cancelCalls = 0;
  int vibrationStopCalls = 0;
  int dndExceptionCalls = 0;
  int channelCalls = 0;
  int visualChannelCalls = 0;

  @override
  Future<NotificationSettings> getStatus() async {
    statusCalls++;
    if (statusFailure != null) throw statusFailure!;
    return statusResult == null ? settings : await statusResult!;
  }

  @override
  Future<void> requestPermission() async {
    permissionCalls++;
    await permissionResult;
  }

  @override
  Future<NotificationSettings> showTest() async {
    showCalls++;
    if (postFailure != null) throw postFailure!;
    return postResult == null ? settings : await postResult!;
  }

  @override
  Future<void> cancelTest() async {
    cancelCalls++;
  }

  @override
  Future<void> stopTestVibration() async {
    vibrationStopCalls++;
    if (vibrationStopFailure != null) throw vibrationStopFailure!;
  }

  @override
  Future<void> openPolicySettings() async {}

  @override
  Future<void> openDndExceptionSettings() async {
    dndExceptionCalls++;
    if (dndExceptionFailure != null) throw dndExceptionFailure!;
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
  Future<void> openAppNotificationSettings() async {}

  @override
  Future<void> openSoundSettings() async {}
}
