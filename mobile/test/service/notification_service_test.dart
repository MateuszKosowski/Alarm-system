import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/service/notification_service.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel('pl.schoolalarm.mobile/alarm_notifications');
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;

  setUp(() => debugDefaultTargetPlatformOverride = TargetPlatform.android);
  tearDown(() {
    messenger.setMockMethodCallHandler(channel, null);
    debugDefaultTargetPlatformOverride = null;
  });

  test(
    'DND exception navigation is distinct from special policy access',
    () async {
      final methods = <String>[];
      messenger.setMockMethodCallHandler(channel, (call) async {
        methods.add(call.method);
        return null;
      });
      const service = AndroidNotificationService();

      await service.openDndExceptionSettings();
      await service.openPolicySettings();

      expect(methods, ['openDndExceptionSettings', 'openPolicySettings']);
    },
  );

  test(
    'Visual notification settings are distinct from sound consent settings',
    () async {
      final methods = <String>[];
      messenger.setMockMethodCallHandler(channel, (call) async {
        methods.add(call.method);
        return null;
      });
      const service = AndroidNotificationService();

      await service.openVisualChannelSettings();
      await service.openChannelSettings();

      expect(methods, ['openVisualChannelSettings', 'openChannelSettings']);
    },
  );

  test(
    'Unsupported DND settings screens return a safe actionable error',
    () async {
      messenger.setMockMethodCallHandler(channel, (_) async {
        throw PlatformException(
          code: 'settings_unavailable',
          message: 'internal platform details',
        );
      });

      await expectLater(
        const AndroidNotificationService().openDndExceptionSettings(),
        throwsA(
          isA<NotificationFailure>().having(
            (failure) => failure.message,
            'message',
            'Nie można otworzyć tego ekranu. Sprawdź ustawienia AlarmSystem ręcznie w ustawieniach telefonu.',
          ),
        ),
      );
    },
  );
}
