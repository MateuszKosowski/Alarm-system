import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/controller/push_connection_controller.dart';
import 'package:mobile/model/push_status.dart';
import 'package:mobile/service/push_notification_service.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('Reading status never opts in or registers the phone', () async {
    final service = _FakePushService();
    final controller = PushConnectionController(service);
    addTearDown(controller.dispose);

    expect(controller.status, isNull);
    await controller.refresh();

    expect(controller.status, same(_disabled));
    expect(service.calls, ['status']);
    expect(controller.busy, isFalse);
  });

  test('Duplicate registration requests call the SDK only once', () async {
    final registered = Completer<PushStatus>();
    final service = _FakePushService()..connectResult = registered.future;
    final controller = PushConnectionController(service);
    addTearDown(controller.dispose);

    final first = controller.connect();
    final second = controller.connect();
    await _flush();
    expect(service.calls, ['connect']);
    expect(controller.busy, isTrue);
    expect(controller.operation, PushConnectionOperation.connecting);

    registered.complete(_registered);
    await Future.wait([first, second]);
    expect(controller.status, same(_registered));
    expect(controller.busy, isFalse);
    expect(controller.error, isNull);
  });

  test(
    'An explicit stop waits for registration and discards its late result',
    () async {
      final registered = Completer<PushStatus>();
      final stopped = Completer<PushStatus>();
      final service = _FakePushService()
        ..connectResult = registered.future
        ..disconnectResult = stopped.future;
      final controller = PushConnectionController(service);
      addTearDown(controller.dispose);

      final connecting = controller.connect();
      await _flush();
      final disconnecting = controller.disconnect();
      final duplicate = controller.disconnect();
      expect(controller.status, isNull);
      expect(controller.operation, PushConnectionOperation.disconnecting);
      expect(service.calls, ['connect']);

      registered.complete(_registered);
      await _flush();
      expect(service.calls, ['connect', 'disconnect']);
      expect(controller.status, isNull);
      expect(controller.busy, isTrue);

      stopped.complete(_disabled);
      await Future.wait([connecting, disconnecting, duplicate]);
      expect(controller.status, same(_disabled));
      expect(controller.busy, isFalse);
    },
  );

  test(
    'Resume refreshes during registration are coalesced into one read',
    () async {
      final registered = Completer<PushStatus>();
      final service = _FakePushService()
        ..status = _registered
        ..connectResult = registered.future;
      final controller = PushConnectionController(service);
      addTearDown(controller.dispose);

      final connecting = controller.connect();
      unawaited(controller.refresh());
      unawaited(controller.refresh());
      await _flush();
      expect(service.calls, ['connect']);

      registered.complete(_registered);
      await connecting;
      await _flush();
      expect(service.calls, ['connect', 'status']);
      expect(controller.status, same(_registered));
      expect(controller.busy, isFalse);
    },
  );

  test(
    'A delayed status read cannot restore enabled status after a stop',
    () async {
      final oldRead = Completer<PushStatus>();
      final service = _FakePushService()..statusResult = oldRead.future;
      final controller = PushConnectionController(service);
      addTearDown(controller.dispose);

      final reading = controller.refresh();
      await _flush();
      final stopping = controller.disconnect();
      oldRead.complete(_registered);
      await Future.wait([reading, stopping]);

      expect(controller.status, same(_disabled));
      expect(service.calls, ['status', 'disconnect']);
    },
  );

  test('A failed status read clears an old affirmative snapshot', () async {
    final service = _FakePushService()..status = _registered;
    final controller = PushConnectionController(service);
    addTearDown(controller.dispose);
    await controller.refresh();
    expect(controller.status, same(_registered));

    service.statusFailure = StateError('private SDK diagnostics');
    await controller.refresh();
    expect(controller.status, isNull);
    expect(
      controller.error,
      'Nie udało się sprawdzić odbioru powiadomień. Spróbuj ponownie.',
    );
    expect(controller.error, isNot(contains('private')));

    service.statusFailure = null;
    await controller.refresh();
    expect(controller.status, same(_registered));
    expect(controller.error, isNull);
  });

  test(
    'Registration failures are recoverable and do not report registration',
    () async {
      final service = _FakePushService()
        ..connectFailure = const PushNotificationFailure(
          'Sprawdź połączenie z internetem.',
        );
      final controller = PushConnectionController(service);
      addTearDown(controller.dispose);
      await controller.connect();
      expect(controller.status, isNull);
      expect(controller.error, 'Sprawdź połączenie z internetem.');
      expect(controller.busy, isFalse);

      service.connectFailure = null;
      await controller.connect();
      expect(controller.status, same(_registered));
      expect(controller.error, isNull);
    },
  );

  test('Opening battery settings reads status without registering', () async {
    final service = _FakePushService();
    final controller = PushConnectionController(service);
    addTearDown(controller.dispose);
    await controller.openBatterySettings();

    expect(service.calls, ['battery', 'status']);
    expect(controller.status, same(_disabled));
  });

  test(
    'Disposal ignores late registration and keeps native receiving active',
    () async {
      final registered = Completer<PushStatus>();
      final service = _FakePushService()..connectResult = registered.future;
      final controller = PushConnectionController(service);
      var notifications = 0;
      controller.addListener(() => notifications++);
      final connecting = controller.connect();
      await _flush();
      controller.dispose();
      final before = notifications;

      registered.complete(_registered);
      await connecting;
      await controller.refresh();
      await controller.connect();
      await controller.disconnect();
      await controller.openBatterySettings();

      expect(notifications, before);
      expect(controller.status, isNull);
      expect(service.calls, ['connect']);
    },
  );

  group('Native bridge', () {
    const channel = MethodChannel('pl.schoolalarm.mobile/push_notifications');
    final messenger =
        TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;

    setUp(() => debugDefaultTargetPlatformOverride = TargetPlatform.android);
    tearDown(() {
      messenger.setMockMethodCallHandler(channel, null);
      debugDefaultTargetPlatformOverride = null;
    });

    test('SDK errors cannot expose native messages or details', () async {
      messenger.setMockMethodCallHandler(channel, (_) async {
        throw PlatformException(
          code: 'registration_failed',
          message: 'secret-value',
          details: 'another-secret',
        );
      });

      await expectLater(
        const AndroidPushNotificationService().connect(),
        throwsA(
          isA<PushNotificationFailure>().having(
            (error) => error.message,
            'safe message',
            'Nie udało się zarejestrować telefonu. Sprawdź internet i spróbuj ponownie.',
          ),
        ),
      );
    });

    test(
      'An absent plugin is a graceful unsupported status on reads',
      () async {
        final status = await const AndroidPushNotificationService().getStatus();
        expect(status.supported, isFalse);
        expect(status.deviceToken, isNull);
        await expectLater(
          const AndroidPushNotificationService().connect(),
          throwsA(isA<PushNotificationFailure>()),
        );
      },
    );

    test('Native registration and receipt fields are parsed without claiming connectivity', () async {
      messenger.setMockMethodCallHandler(
        channel,
        (call) async => {
          'supported': true,
          'enabled': true,
          'registered': true,
          'deviceToken': 'private-routing-token',
          'notificationsEnabled': true,
          'batteryOptimizationIgnored': true,
          'foregroundServiceEnabled': true,
          'lastReceivedAtMillis': 1792323000000,
          'lastNotificationPostedAtMillis': 1792323000100,
          'lastDeliveryResult': 'displayed',
        },
      );
      final status = await const AndroidPushNotificationService().getStatus();
      expect(status.registered, isTrue);
      expect(status.hasDeviceToken, isTrue);
      expect(
        status.lastReceivedAt,
        DateTime.fromMillisecondsSinceEpoch(1792323000000, isUtc: true),
      );
      expect(
        status.lastNotificationPostedAt,
        DateTime.fromMillisecondsSinceEpoch(1792323000100, isUtc: true),
      );
      expect(status.lastDeliveryResult, 'displayed');
    });

    test('Malformed optional fields cannot invent a token or receipt', () {
      final status = PushStatus.fromMap({
        'deviceToken': '   ',
        'lastReceivedAtMillis': double.nan,
        'lastNotificationPostedAtMillis': -1,
        'lastDeliveryResult': 'untrusted SDK diagnostic',
      });
      expect(status.deviceToken, isNull);
      expect(status.lastReceivedAt, isNull);
      expect(status.lastNotificationPostedAt, isNull);
      expect(status.lastDeliveryResult, isNull);
      expect(status.supported, isFalse);
    });
  });
}

const _disabled = PushStatus(supported: true, notificationsEnabled: true);
const _registered = PushStatus(
  supported: true,
  enabled: true,
  registered: true,
  deviceToken: 'private-routing-token',
  notificationsEnabled: true,
  foregroundServiceEnabled: true,
);

Future<void> _flush() => Future<void>.delayed(Duration.zero);

class _FakePushService implements PushNotificationService {
  final calls = <String>[];
  PushStatus status = _disabled;
  Future<PushStatus>? statusResult;
  Future<PushStatus>? connectResult;
  Future<PushStatus>? disconnectResult;
  Object? statusFailure;
  Object? connectFailure;

  @override
  Future<PushStatus> getStatus() async {
    calls.add('status');
    if (statusFailure != null) throw statusFailure!;
    return statusResult == null ? status : await statusResult!;
  }

  @override
  Future<PushStatus> connect() async {
    calls.add('connect');
    if (connectFailure != null) throw connectFailure!;
    return connectResult == null ? _registered : await connectResult!;
  }

  @override
  Future<PushStatus> disconnect() async {
    calls.add('disconnect');
    return disconnectResult == null ? _disabled : await disconnectResult!;
  }

  @override
  Future<void> openBatterySettings() async => calls.add('battery');
}
