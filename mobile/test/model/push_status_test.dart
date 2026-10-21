import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/model/push_status.dart';

void main() {
  const requestId = '12345678-1234-4234-8234-123456789abc';
  final nonce = List.filled(43, 'a').join();

  test('native silent registration proof is parsed without becoming an alarm receipt', () {
    final status = PushStatus.fromMap({
      'supported': true,
      'pushRegistrationProof': {'requestId': requestId, 'nonce': nonce},
    });
    expect(status.pushRegistrationProof, {
      'requestId': requestId,
      'nonce': nonce,
    });
    expect(status.lastReceivedEventId, isNull);
    expect(status.lastReceivedAt, isNull);
    expect(status.lastDeliveryResult, isNull);
    expect(status.schoolAlarms, isEmpty);
  });

  test(
    'malformed native proof cannot be submitted as a registration confirmation',
    () {
      for (final proof in [
        null,
        'not-a-map',
        {'requestId': 'wrong-id', 'nonce': nonce},
        {'requestId': requestId, 'nonce': 'short'},
        {'requestId': requestId, 'nonce': List.filled(43, '!').join()},
        {'requestId': 1, 'nonce': nonce},
        {'requestId': requestId},
      ]) {
        expect(
          PushStatus.fromMap({'pushRegistrationProof': proof})
              .pushRegistrationProof,
          isNull,
        );
      }
    },
  );
}
