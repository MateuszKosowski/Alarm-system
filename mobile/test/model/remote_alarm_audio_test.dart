import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/model/remote_alarm_audio.dart';

void main() {
  test('exports only remote player stages and safe UTC metadata', () {
    final snapshot = RemoteAlarmAudioSnapshot.fromMap({
      'attemptId': 11,
      'source': 'school_alarm',
      'requestedAt': '2026-10-23T13:00:00+02:00',
      'startedAt': '2026-10-23T11:00:00.100Z',
      'finishedAt': '2026-10-23T11:00:04.100Z',
      'status': 'completed',
      'focusResult': 'granted',
      'stopReason': 'completed',
      'foregroundServiceStarted': true,
      'heard': true,
      'alarmId': 'private-alarm',
      'soundUri': 'content://private-sound',
      'message': 'private-message',
      'rawError': 'private-error',
      'deviceToken': 'private-token',
    });

    expect(snapshot.status, RemoteAlarmAudioStatus.completed);
    expect(snapshot.source, 'school_alarm');
    expect(snapshot.focusResult, AlarmAudioFocusResult.granted);
    expect(snapshot.requestedAt, DateTime.utc(2026, 10, 23, 11));
    expect(snapshot.startedAt, DateTime.utc(2026, 10, 23, 11, 0, 0, 100));
    expect(snapshot.foregroundServiceStarted, isTrue);
    final exported = snapshot.diagnosticSnapshot;
    expect(exported['requestedAt'], '2026-10-23T11:00:00.000Z');
    expect(exported, isNot(contains('heard')));
    expect(jsonEncode(exported), isNot(contains('private-')));
  });

  test('accepted launch never implies playback or granted focus', () {
    final snapshot = RemoteAlarmAudioSnapshot.fromMap({
      'status': 'accepted',
      'focusResult': 'not_requested',
      'foregroundServiceStarted': false,
    });

    expect(snapshot.status, RemoteAlarmAudioStatus.accepted);
    expect(snapshot.focusResult, AlarmAudioFocusResult.notRequested);
    expect(snapshot.startedAt, isNull);
    expect(snapshot.foregroundServiceStarted, isFalse);
  });

  test('malformed and unrecognised values remain unknown without errors', () {
    final snapshot = RemoteAlarmAudioSnapshot.fromMap({
      'attemptId': -1,
      'source': 'private-source',
      'requestedAt': 'private-date',
      'startedAt': 123,
      'finishedAt': 'private-error',
      'status': 'private-status',
      'focusResult': 'private-focus',
      'stopReason': 'Exception: private-token',
      'foregroundServiceStarted': 'private-boolean',
    });

    expect(snapshot.attemptId, isNull);
    expect(snapshot.source, isNull);
    expect(snapshot.requestedAt, isNull);
    expect(snapshot.startedAt, isNull);
    expect(snapshot.finishedAt, isNull);
    expect(snapshot.status, RemoteAlarmAudioStatus.unknown);
    expect(snapshot.focusResult, AlarmAudioFocusResult.unknown);
    expect(snapshot.stopReason, isNull);
    expect(snapshot.foregroundServiceStarted, isNull);
    expect(jsonEncode(snapshot.diagnosticSnapshot), isNot(contains('private')));
  });

  test('preserves a recovered interruption separately from never run', () {
    final snapshot = RemoteAlarmAudioSnapshot.fromMap({
      'status': 'stopped',
      'stopReason': 'process_restarted',
      'focusResult': 'granted',
    });

    expect(snapshot.status, RemoteAlarmAudioStatus.stopped);
    expect(snapshot.stopReason, 'process_restarted');
  });

  test(
    'preserves controlled notification and overlap interruption reasons',
    () {
      for (final reason in [
        'notification_post_failed',
        'another_alarm_active',
      ]) {
        final snapshot = RemoteAlarmAudioSnapshot.fromMap({
          'status': 'stopped',
          'stopReason': reason,
        });

        expect(snapshot.stopReason, reason);
      }
    },
  );

  test(
    'identifies each supported alarm route without exporting event keys',
    () {
      for (final source in [
        'local_test',
        'push_test',
        'school_alarm',
        'school_alarm_cancel',
      ]) {
        final snapshot = RemoteAlarmAudioSnapshot.fromMap({
          'source': source,
          'status': 'completed',
          'eventKey': 'private-event',
        });

        expect(snapshot.source, source);
        expect(snapshot.diagnosticSnapshot['source'], source);
        expect(snapshot.diagnosticSnapshot, isNot(contains('eventKey')));
      }
    },
  );
}
