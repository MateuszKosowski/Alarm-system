import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/model/notification_settings.dart';

void main() {
  Map<Object?, Object?> snapshot() => {
    'supported': true,
    'notificationsEnabled': true,
    'policyAccessGranted': false,
    'channelCreated': true,
    'channelEnabled': true,
    'channelImportance': 3,
    'channelBypassesDnd': false,
    'soundEnabled': true,
    'soundUsage': 4,
    'alarmVolume': 3,
    'alarmVolumeMax': 7,
    'alarmStreamMuted': false,
    'interruptionFilter': 2,
    'dndAllowance': 'allowed',
    'dndReason': 'alarms_allowed',
  };

  test(
    'Allowed alarm category needs neither policy access nor channel bypass',
    () {
      final settings = NotificationSettings.fromMap(snapshot());

      expect(settings.ready, isTrue);
      expect(settings.canRunTest, isTrue);
      expect(settings.hasVibrator, isFalse);
      expect(settings.alarmVolumePercent, 43);
    },
  );

  test('Unknown DND remains unknown even with a legacy unblocked flag', () {
    final settings = NotificationSettings.fromMap(
      snapshot()
        ..['dndAllowance'] = 'unknown'
        ..['dndBlocksAlarm'] = false,
    );

    expect(settings.dndAllowance, AlarmAllowance.unknown);
    expect(settings.canRunTest, isTrue);
    expect(settings.ready, isFalse);
  });

  test('Missing policy data must not treat priority mode as allowed', () {
    final settings = NotificationSettings.fromMap(
      snapshot()
        ..remove('dndAllowance')
        ..remove('dndReason'),
    );

    expect(settings.dndAllowance, AlarmAllowance.unknown);
    expect(settings.ready, isFalse);
  });

  test(
    'Muted, zero and unreadable alarm volume still allow a channel test',
    () {
      for (final changes in <Map<String, Object?>>[
        {'alarmStreamMuted': true},
        {'alarmStreamMuted': null},
        {'alarmVolume': 0},
        {
          'readErrors': ['alarmVolume'],
        },
        {'dndAllowance': 'blocked'},
      ]) {
        final settings = NotificationSettings.fromMap(
          snapshot()..addAll(changes),
        );
        expect(settings.canRunTest, isTrue);
        expect(settings.ready, isFalse);
      }
    },
  );

  test(
    'Shared alarm player readiness ignores inherited channel audio usage',
    () {
      for (final usage in [5, null]) {
        final settings = NotificationSettings.fromMap(
          snapshot()..['soundUsage'] = usage,
        );
        expect(settings.ready, isTrue);
      }
    },
  );

  test('A failed DND read cannot confirm stale allowance as ready', () {
    final settings = NotificationSettings.fromMap(
      snapshot()..['readErrors'] = ['dndPolicy'],
    );
    expect(settings.canRunTest, isTrue);
    expect(settings.ready, isFalse);
  });

  test('Low importance is enabled but cannot confirm an audible channel', () {
    final settings = NotificationSettings.fromMap(
      snapshot()..['channelImportance'] = 2,
    );

    expect(settings.canRunTest, isTrue);
    expect(settings.ready, isFalse);
  });

  test('Optional fingerprint failure does not block a readable channel', () {
    final settings = NotificationSettings.fromMap(
      snapshot()..['readErrors'] = ['channelFingerprint'],
    );

    expect(settings.canRunTest, isTrue);
    expect(settings.ready, isTrue);
    expect(settings.isKnown('soundEnabled'), isTrue);
  });

  test('Audio mapping is an estimate independent of alarm readiness', () {
    final settings = NotificationSettings.fromMap(
      snapshot()..addAll({
        'soundFlags': 0,
        'soundVolumeControlStreamEstimate': 5,
        'soundStreamVolumeEstimate': 0,
        'soundStreamVolumeMaxEstimate': 15,
        'soundStreamMutedEstimate': true,
      }),
    );
    final configuration = settings.diagnosticSnapshot['configuration'] as Map;
    expect(settings.ready, isTrue);
    expect(configuration['soundVolumeControlStreamEstimate'], 5);
    expect(configuration['soundStreamVolumeEstimate'], 0);
    expect(configuration['soundStreamMutedEstimate'], true);

    final failedRead = NotificationSettings.fromMap(
      snapshot()..addAll({
        'soundFlags': 99,
        'soundStreamVolumeEstimate': 3,
        'readErrors': ['audioMapping'],
      }),
    );
    final failedConfiguration =
        failedRead.diagnosticSnapshot['configuration'] as Map;
    expect(failedRead.ready, isTrue);
    expect(failedRead.isKnown('soundFlags'), isFalse);
    expect(failedConfiguration['soundFlags'], isNull);
    expect(failedConfiguration['soundStreamVolumeEstimate'], isNull);
    expect(failedConfiguration['readErrors'], ['audioMapping']);
  });

  test('Partial channel read failures preserve unrelated known settings', () {
    final settings = NotificationSettings.fromMap(
      snapshot()
        ..['readErrors'] = ['channel', 'private error contents']
        ..['dndReason'] = 'untrusted exception contents',
    );
    final configuration = settings.diagnosticSnapshot['configuration'] as Map;

    expect(settings.isKnown('notificationsEnabled'), isTrue);
    expect(settings.isKnown('soundEnabled'), isFalse);
    expect(settings.canRunTest, isFalse);
    expect(settings.alarmVolumePercent, 43);
    expect(configuration['soundEnabled'], isNull);
    expect(configuration['readErrors'], ['channel']);
    expect(configuration['dndReason'], isNull);
  });
}
