import 'dart:async';
import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/controller/alarm_audio_test_controller.dart';
import 'package:mobile/model/alarm_audio_test.dart';
import 'package:mobile/service/alarm_audio_test_service.dart';

void main() {
  test('construction and unused refresh never call the platform', () async {
    final service = _FakeService();
    final controller = AlarmAudioTestController(service);

    await controller.refresh();
    final report = await controller.captureForDiagnostics();
    controller.dispose();

    expect(service.startCalls, 0);
    expect(service.readCalls, 0);
    expect(service.stopAttempts, isEmpty);
    expect(controller.attempted, isFalse);
    expect(report['status'], 'not_run');
  });

  test('denied focus does not become an audible success', () async {
    final service = _FakeService()
      ..startResult = _snapshot(
        status: 'failed',
        focus: 'denied',
        reason: 'audio_focus_denied',
        started: false,
      );
    final controller = AlarmAudioTestController(service);
    addTearDown(controller.dispose);

    await controller.start(configurationFingerprint: 'private-fingerprint');
    controller.markHeard(true);

    expect(controller.busy, isFalse);
    expect(controller.active, isFalse);
    expect(controller.statusUnavailable, isFalse);
    expect(controller.snapshot!.stopReason, 'audio_focus_denied');
    expect(controller.heard, isNull);
    expect(
      jsonEncode(controller.diagnosticSnapshot),
      isNot(contains('private-fingerprint')),
    );
  });

  test('manual listening result belongs only to the current attempt', () async {
    final service = _FakeService()
      ..startResult = _snapshot(status: 'completed');
    final controller = AlarmAudioTestController(service);
    addTearDown(controller.dispose);

    await controller.start(configurationFingerprint: 'first-config');
    expect(controller.heard, isNull);
    controller.markHeard(true);
    expect(controller.heard, isTrue);
    expect(controller.observedAt, isNotNull);

    service.startResult = _snapshot(id: 2, status: 'completed');
    await controller.start(configurationFingerprint: 'second-config');

    expect(controller.heard, isNull);
    expect(controller.observedAt, isNull);
    expect(controller.configurationFingerprint, 'second-config');
    controller.markHeard(false);
    expect(controller.diagnosticSnapshot['manualObservation'], {
      'heard': false,
      'observedAt': controller.observedAt!.toUtc().toIso8601String(),
    });
  });

  testWidgets('polling stops when native playback completes', (tester) async {
    final service = _FakeService()
      ..startResult = _snapshot(status: 'playing')
      ..readResult = _snapshot(status: 'completed');
    final controller = AlarmAudioTestController(service);
    addTearDown(controller.dispose);

    await controller.start();
    expect(controller.active, isTrue);
    await tester.pump(const Duration(milliseconds: 250));
    expect(controller.snapshot!.status, AlarmAudioTestStatus.completed);
    expect(controller.active, isFalse);
    expect(service.readCalls, 1);
    await tester.pump(const Duration(seconds: 1));
    expect(service.readCalls, 1);
    expect(controller.heard, isNull);
  });

  test(
    'a late start after exit is stopped without notifying the closed UI',
    () async {
      final pending = Completer<AlarmAudioTestSnapshot>();
      final service = _FakeService()..onStart = () => pending.future;
      final controller = AlarmAudioTestController(service);
      addTearDown(controller.dispose);
      var notifications = 0;
      controller.addListener(() => notifications++);

      final starting = controller.start();
      await Future<void>.delayed(Duration.zero);
      await controller.stopOnExit();
      final beforeReply = notifications;
      pending.complete(_snapshot(id: 17, status: 'playing'));
      await starting;

      expect(service.stopAttempts, [null, 17]);
      expect(notifications, beforeReply);
      expect(controller.snapshot, isNull);
      expect(controller.busy, isFalse);
    },
  );

  testWidgets('an old start reply cannot stop a newer attempt', (tester) async {
    final pending = Completer<AlarmAudioTestSnapshot>();
    final service = _FakeService()..onStart = () => pending.future;
    final controller = AlarmAudioTestController(service);
    addTearDown(controller.dispose);

    final oldStart = controller.start();
    await tester.pump();
    await controller.stopOnExit();
    service.onStart = null;
    service.startResult = _snapshot(id: 2, status: 'playing');
    controller.resume();
    await tester.pump();
    await controller.start();
    pending.complete(_snapshot(id: 1, status: 'playing'));
    await oldStart;

    expect(controller.snapshot!.attemptId, 2);
    expect(controller.active, isTrue);
    expect(service.stopAttempts, [null, 1]);
    controller.dispose();
  });

  test(
    'a failed read marks retained history unavailable and hides raw errors',
    () async {
      final service = _FakeService()
        ..startResult = _snapshot(status: 'completed');
      final controller = AlarmAudioTestController(service);
      addTearDown(controller.dispose);
      await controller.start();
      controller.markHeard(true);
      service.onRead = () => Future.error('private-token');

      final report = await controller.captureForDiagnostics();

      expect(controller.statusUnavailable, isTrue);
      expect(controller.snapshot!.status, AlarmAudioTestStatus.completed);
      expect(report['statusAvailable'], isFalse);
      expect(controller.error, isNot(contains('private')));
      expect(jsonEncode(report), isNot(contains('private')));
    },
  );

  testWidgets('a stale read cannot replace a newer native attempt', (
    tester,
  ) async {
    final pendingRead = Completer<AlarmAudioTestSnapshot>();
    final service = _FakeService()
      ..startResult = _snapshot(status: 'playing')
      ..onRead = () => pendingRead.future;
    final controller = AlarmAudioTestController(service);
    addTearDown(controller.dispose);
    await controller.start();
    final reading = controller.refresh();
    await controller.stop();
    service.startResult = _snapshot(id: 2, status: 'playing');
    await controller.start();
    pendingRead.complete(_snapshot(id: 1, status: 'completed'));
    await reading;

    expect(controller.snapshot!.attemptId, 2);
    expect(controller.snapshot!.status, AlarmAudioTestStatus.playing);
    expect(controller.statusUnavailable, isFalse);
    controller.dispose();
  });
}

AlarmAudioTestSnapshot _snapshot({
  int id = 1,
  String status = 'completed',
  String focus = 'granted',
  String? reason,
  bool started = true,
}) => AlarmAudioTestSnapshot.fromMap({
  'attemptId': id,
  'status': status,
  'focusResult': focus,
  'stopReason': reason,
  'requestedAt': '2026-10-23T12:00:00Z',
  'startedAt': started ? '2026-10-23T12:00:00.100Z' : null,
  'finishedAt': status == 'completed' ? '2026-10-23T12:00:04Z' : null,
});

class _FakeService implements AlarmAudioTestService {
  AlarmAudioTestSnapshot startResult = _snapshot();
  AlarmAudioTestSnapshot readResult = _snapshot();
  Future<AlarmAudioTestSnapshot> Function()? onStart;
  Future<AlarmAudioTestSnapshot> Function()? onRead;
  int startCalls = 0;
  int readCalls = 0;
  final stopAttempts = <int?>[];

  @override
  Future<AlarmAudioTestSnapshot> start() async {
    startCalls++;
    return onStart == null ? startResult : onStart!();
  }

  @override
  Future<AlarmAudioTestSnapshot> getStatus() async {
    readCalls++;
    return onRead == null ? readResult : onRead!();
  }

  @override
  Future<AlarmAudioTestSnapshot> stop({
    int? attemptId,
    String reason = 'user_stopped',
  }) async {
    stopAttempts.add(attemptId);
    return _snapshot(id: attemptId ?? 1, status: 'stopped');
  }
}
