import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/model/alarm_audio_test.dart';
import 'package:mobile/service/alarm_audio_test_service.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel('pl.schoolalarm.mobile/alarm_notifications');
  const service = AndroidAlarmAudioTestService();
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;

  setUp(() => debugDefaultTargetPlatformOverride = TargetPlatform.android);
  tearDown(() {
    debugDefaultTargetPlatformOverride = null;
    messenger.setMockMethodCallHandler(channel, null);
  });

  test(
    'uses native experiment methods and scopes a late stop by attempt',
    () async {
      final calls = <MethodCall>[];
      messenger.setMockMethodCallHandler(channel, (call) async {
        calls.add(call);
        return {'attemptId': 42, 'status': 'playing', 'focusResult': 'granted'};
      });

      final started = await service.start();
      await service.getStatus();
      await service.stop(attemptId: started.attemptId);

      expect(started.status, AlarmAudioTestStatus.playing);
      expect(calls.map((call) => call.method), [
        'startAlarmAudioTest',
        'getAlarmAudioTestStatus',
        'stopAlarmAudioTest',
      ]);
      expect(calls.last.arguments, {'attemptId': 42, 'reason': 'user_stopped'});
    },
  );

  test('does not forward private platform errors to the UI', () async {
    messenger.setMockMethodCallHandler(channel, (_) async {
      throw PlatformException(
        code: 'private-code',
        message: 'private-token at content://private-sound',
      );
    });

    await expectLater(
      service.start(),
      throwsA(
        isA<AlarmAudioTestFailure>().having(
          (failure) => failure.message,
          'message',
          isNot(contains('private')),
        ),
      ),
    );
  });
}
