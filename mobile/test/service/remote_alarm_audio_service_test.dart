import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/model/remote_alarm_audio.dart';
import 'package:mobile/service/remote_alarm_audio_service.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel('pl.schoolalarm.mobile/alarm_notifications');
  const service = AndroidRemoteAlarmAudioService();
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;

  setUp(() => debugDefaultTargetPlatformOverride = TargetPlatform.android);
  tearDown(() {
    debugDefaultTargetPlatformOverride = null;
    messenger.setMockMethodCallHandler(channel, null);
  });

  test(
    'only reads native persisted status without starting another alarm',
    () async {
      final calls = <MethodCall>[];
      messenger.setMockMethodCallHandler(channel, (call) async {
        calls.add(call);
        return {
          'status': 'completed',
          'focusResult': 'granted',
          'foregroundServiceStarted': true,
        };
      });

      final snapshot = await service.getStatus();

      expect(calls.map((call) => call.method), ['getRemoteAlarmAudioStatus']);
      expect(calls.single.arguments, isNull);
      expect(snapshot.status, RemoteAlarmAudioStatus.completed);
    },
  );

  test(
    'missing plugin, raw platform error and malformed replies are unavailable',
    () async {
      for (final reply in <Object?>[null, 'private-reply', 11]) {
        messenger.setMockMethodCallHandler(channel, (_) async => reply);
        await expectLater(
          service.getStatus(),
          throwsA(isA<RemoteAlarmAudioUnavailable>()),
        );
      }
      messenger.setMockMethodCallHandler(channel, (_) async {
        throw PlatformException(
          code: 'private-code',
          message: 'private-token at content://private-sound',
        );
      });
      await expectLater(
        service.getStatus(),
        throwsA(
          isA<RemoteAlarmAudioUnavailable>().having(
            (error) => error.toString(),
            'safe error',
            isNot(contains('private')),
          ),
        ),
      );
      messenger.setMockMethodCallHandler(channel, null);
      await expectLater(
        service.getStatus(),
        throwsA(isA<RemoteAlarmAudioUnavailable>()),
      );
    },
  );

  test('unsupported platforms do not invoke Android', () async {
    var calls = 0;
    debugDefaultTargetPlatformOverride = TargetPlatform.iOS;
    messenger.setMockMethodCallHandler(channel, (_) async {
      calls++;
      return {'status': 'not_run'};
    });

    await expectLater(
      service.getStatus(),
      throwsA(isA<RemoteAlarmAudioUnavailable>()),
    );
    expect(calls, 0);
  });

  testWidgets(
    'a missing native response cannot hold diagnostics indefinitely',
    (tester) async {
      try {
        final pending = Completer<Object?>();
        messenger.setMockMethodCallHandler(channel, (_) => pending.future);
        final unavailable = expectLater(
          service.getStatus(),
          throwsA(isA<RemoteAlarmAudioUnavailable>()),
        );

        await tester.pump(const Duration(seconds: 2));
        await unavailable;
      } finally {
        // Widget-test invariants run before the enclosing unit-test tearDown.
        debugDefaultTargetPlatformOverride = null;
      }
    },
  );
}
