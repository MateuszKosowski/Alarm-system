import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/model/alarm_audio_test.dart';

void main() {
  test('exports typed player metadata without raw native values', () {
    final snapshot = AlarmAudioTestSnapshot.fromMap({
      'attemptId': 7,
      'requestedAt': '2026-10-23T14:00:00+02:00',
      'startedAt': '2026-10-23T12:00:00.100Z',
      'finishedAt': 'private-finish-value',
      'status': 'completed',
      'focusResult': 'granted',
      'stopReason': 'completed',
      'rawError': 'private-error',
      'soundUri': 'content://private-sound',
      'preconditions': {
        'supported': true,
        'soundEnabled': true,
        'ringerMode': 1,
        'alarmVolume': 11,
        'alarmVolumeMax': 15,
        'soundFlags': 0,
        'soundVolumeControlStreamEstimate': 4,
        'soundStreamVolumeEstimate': 11,
        'soundStreamVolumeMaxEstimate': 15,
        'soundStreamMutedEstimate': false,
        'dndAllowance': 'allowed',
        'dndReason': 'dnd_off',
        'readErrors': ['alarmVolume', 'private-error'],
        'soundUri': 'content://private-sound',
        'deviceToken': 'private-token',
      },
    });

    expect(snapshot.status, AlarmAudioTestStatus.completed);
    expect(snapshot.focusResult, AlarmAudioFocusResult.granted);
    expect(snapshot.requestedAt, DateTime.utc(2026, 10, 23, 12));
    expect(snapshot.finishedAt, isNull);
    expect(snapshot.preconditions['readErrors'], ['alarmVolume']);
    expect(snapshot.preconditions['soundVolumeControlStreamEstimate'], 4);
    expect(snapshot.preconditions['soundStreamMutedEstimate'], isFalse);
    final encoded = jsonEncode(snapshot.diagnosticSnapshot);
    expect(encoded, isNot(contains('private-')));
    expect(encoded, isNot(contains('soundUri')));
    expect(encoded, isNot(contains('deviceToken')));
    expect(encoded, isNot(contains('rawError')));
    expect(
      () => snapshot.preconditions['soundEnabled'] = false,
      throwsUnsupportedError,
    );
  });

  test('unrecognised or malformed fields remain unknown', () {
    final snapshot = AlarmAudioTestSnapshot.fromMap({
      'attemptId': 'private-id',
      'status': 'private-status',
      'focusResult': 'private-focus',
      'stopReason': 'Exception private-token',
      'preconditions': {
        'soundEnabled': 'private-enabled',
        'alarmVolume': -1,
        'ringerMode': 99,
        'channelImportance': 'private-importance',
        'dndAllowance': 'private-dnd',
        'dndReason': 'private-reason',
      },
    });

    expect(snapshot.attemptId, 0);
    expect(snapshot.status, AlarmAudioTestStatus.unknown);
    expect(snapshot.status.isActive, isFalse);
    expect(snapshot.focusResult, AlarmAudioFocusResult.unknown);
    expect(snapshot.stopReason, isNull);
    expect(snapshot.preconditions['soundEnabled'], isNull);
    expect(snapshot.preconditions['ringerMode'], isNull);
    expect(snapshot.preconditions['alarmVolume'], isNull);
    expect(snapshot.preconditions['dndAllowance'], 'unknown');
    expect(jsonEncode(snapshot.diagnosticSnapshot), isNot(contains('private')));
  });
}
