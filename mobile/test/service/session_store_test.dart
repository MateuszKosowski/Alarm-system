import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/service/session_store.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel('pl.schoolalarm.mobile/session');
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
  const store = NativeSessionStore();

  tearDown(() => messenger.setMockMethodCallHandler(channel, null));

  test('pending native registration is set and cleared with its guarded request ID', () async {
    final calls = <MethodCall>[];
    messenger.setMockMethodCallHandler(channel, (call) async {
      calls.add(call);
      return null;
    });
    const requestId = '12345678-1234-4234-8234-123456789abc';
    await store.setPushRegistration({
      'requestId': requestId,
      'token': 'routing-address',
    });
    await store.clearPushRegistration(requestId: requestId);
    await store.clearPushRegistration();
    expect(calls.map((call) => call.method), [
      'setPushRegistration',
      'clearPushRegistration',
      'clearPushRegistration',
    ]);
    expect(calls[0].arguments, {
      'requestId': requestId,
      'token': 'routing-address',
    });
    expect(calls[1].arguments, {'requestId': requestId});
    expect(calls[2].arguments, isEmpty);
  });
}
