import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/model/notification_settings.dart';
import 'package:mobile/model/push_status.dart';
import 'package:mobile/model/remote_alarm_audio.dart';
import 'package:mobile/service/notification_diagnostics.dart';

void main() {
  test(
    'exports only the allowed push snapshot without identity or secrets',
    () {
      final receivedAt = DateTime.parse('2026-10-22T08:00:00Z');
      final postedAt = DateTime.parse('2026-10-22T08:00:01Z');
      final push = PushStatus(
        enabled: true,
        registered: true,
        foregroundServiceEnabled: true,
        batteryOptimizationIgnored: true,
        lastReceivedAt: receivedAt,
        lastNotificationPostedAt: postedAt,
        lastDeliveryResult: 'displayed',
        deviceToken: 'private-pushy-token',
        lastReceivedEventId: 'private-event-id',
        lastStateChangeEventId: 'private-state-id',
        revokedDeviceId: 'private-person-device',
        revokedApiBaseUrl: 'https://private-api.invalid',
        pushRegistrationProof: const {
          'requestId': 'private-request',
          'nonce': 'private-proof',
        },
        schoolAlarms: const [
          {'schoolId': 'private-school', 'rawLog': 'private-log'},
        ],
      );

      final text = NotificationDiagnostics.format(
        settings: const NotificationSettings(),
        pushStatus: push,
        capturedAt: DateTime.utc(2026, 10, 22, 9),
      );
      final report = jsonDecode(text) as Map<String, dynamic>;

      expect(report['push'], {
        'enabled': true,
        'registered': true,
        'foregroundServiceEnabled': true,
        'batteryOptimizationIgnored': true,
        'lastReceivedAt': receivedAt.toIso8601String(),
        'lastNotificationPostedAt': postedAt.toIso8601String(),
        'lastDeliveryResult': 'displayed',
      });
      expect(text, isNot(contains('private-')));
      expect(text, isNot(contains('deviceToken')));
      expect(text, isNot(contains('schoolAlarms')));
      expect(text, isNot(contains('pushRegistrationProof')));
    },
  );

  test('rejects unrecognised delivery results instead of exporting errors', () {
    final text = NotificationDiagnostics.format(
      settings: const NotificationSettings(
        channelConfigurationFingerprint: 'private-channel-fingerprint',
      ),
      pushStatus: const PushStatus(
        lastDeliveryResult:
            'Exception: private-token at content://private-sound',
      ),
      capturedAt: DateTime.utc(2026, 10, 22),
    );
    final report = jsonDecode(text) as Map<String, dynamic>;

    expect(report['push']['lastDeliveryResult'], isNull);
    expect(text, isNot(contains('private-')));
    expect(text, isNot(contains('Exception')));
    expect(text, isNot(contains('content://')));
  });

  test('retains a safe expired delivery result without claiming posting', () {
    final report = jsonDecode(
      NotificationDiagnostics.format(
        settings: const NotificationSettings(),
        pushStatus: const PushStatus(lastDeliveryResult: 'expired'),
      ),
    ) as Map<String, dynamic>;

    expect(report['push']['lastDeliveryResult'], 'expired');
    expect(report['push']['lastNotificationPostedAt'], isNull);
    expect(report['remoteAudio']['status'], 'unknown');
  });

  test(
    'local test records posting without claiming playback or audibility',
    () {
      final requestedAt = DateTime.parse('2026-10-22T12:34:56+02:00');
      final report = jsonDecode(
        NotificationDiagnostics.format(
          settings: const NotificationSettings(),
          lastTestAt: requestedAt,
          testSent: true,
          capturedAt: DateTime.utc(2026, 10, 22, 11),
        ),
      ) as Map<String, dynamic>;

      expect(report['localTest'], {
        'lastRequestedAt': '2026-10-22T10:34:56.000Z',
        'status': 'notification_posted',
      });
      expect(report['localTest'], isNot(contains('audioStarted')));
      expect(report['localTest'], isNot(contains('heard')));
      expect(report['push'], isNull);
    },
  );

  test('uses deterministic UTC schema and represents a test not run', () {
    final text = NotificationDiagnostics.format(
      settings: const NotificationSettings(),
      capturedAt: DateTime.parse('2026-10-22T12:00:00+02:00'),
    );
    final report = jsonDecode(text) as Map<String, dynamic>;

    expect(report['schemaVersion'], 4);
    expect(report['capturedAt'], '2026-10-22T10:00:00.000Z');
    expect(report['localTest'], {'lastRequestedAt': null, 'status': 'not_run'});
    expect(report, isNot(contains('audioTest')));
    expect(report['remoteAudio'], {
      'status': 'unknown',
      'statusAvailable': false,
    });
    expect(text, contains('\n  "schemaVersion": 4,'));
    expect(text, const JsonEncoder.withIndent('  ').convert(report));
  });

  test(
    'remote playback is independent of notification delivery and local trials',
    () {
      final text = NotificationDiagnostics.format(
        settings: const NotificationSettings(),
        pushStatus: const PushStatus(lastDeliveryResult: 'displayed'),
        remoteAudio: RemoteAlarmAudioSnapshot.fromMap({
          'attemptId': 4,
          'source': 'school_alarm',
          'status': 'failed',
          'focusResult': 'denied',
          'stopReason': 'audio_focus_denied',
          'foregroundServiceStarted': true,
          'alarmId': 'private-alarm',
          'heard': true,
        }),
        remoteAudioStatusAvailable: true,
      );
      final report = jsonDecode(text) as Map<String, dynamic>;

      expect(report['push']['lastDeliveryResult'], 'displayed');
      expect(report['localTest']['status'], 'not_run');
      expect(report, isNot(contains('audioTest')));
      expect(report['remoteAudio']['status'], 'failed');
      expect(report['remoteAudio']['source'], 'school_alarm');
      expect(report['remoteAudio']['focusResult'], 'denied');
      expect(report['remoteAudio']['stopReason'], 'audio_focus_denied');
      expect(report['remoteAudio']['statusAvailable'], isTrue);
      expect(report['remoteAudio'], isNot(contains('heard')));
      expect(text, isNot(contains('private-alarm')));
    },
  );
}
