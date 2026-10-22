import 'dart:async';

import 'package:flutter/foundation.dart';

import '../model/alarm_audio_test.dart';
import '../service/alarm_audio_test_service.dart';

/// Keeps native playback progress separate from the user's listening result.
class AlarmAudioTestController extends ChangeNotifier {
  AlarmAudioTestController(this._service);

  final AlarmAudioTestService _service;
  AlarmAudioTestSnapshot? snapshot;
  bool busy = false;
  bool attempted = false;
  bool statusUnavailable = true;
  String? error;
  bool? heard;
  DateTime? observedAt;
  String? configurationFingerprint;
  bool _disposed = false;
  bool _foreground = true;
  int _generation = 0;
  Timer? _pollTimer;
  Future<void>? _refreshOperation;
  Future<void>? _exitStop;

  bool get active => !statusUnavailable && snapshot?.status.isActive == true;

  Map<String, Object?> get diagnosticSnapshot => {
    if (snapshot != null) ...snapshot!.diagnosticSnapshot,
    if (snapshot == null) 'status': 'not_run',
    'statusAvailable': !statusUnavailable,
    'manualObservation': {
      'heard': heard,
      'observedAt': observedAt?.toUtc().toIso8601String(),
    },
  };

  bool _isCurrent(int generation) =>
      !_disposed && _foreground && generation == _generation;

  void _notify() {
    if (!_disposed && _foreground) notifyListeners();
  }

  void _accept(AlarmAudioTestSnapshot value) {
    if (snapshot != null && snapshot!.attemptId != value.attemptId) {
      heard = null;
      observedAt = null;
      configurationFingerprint = null;
    }
    snapshot = value;
    statusUnavailable = value.status == AlarmAudioTestStatus.unknown;
    if (statusUnavailable) {
      error = 'Nie udało się odczytać wyniku próby. Spróbuj ponownie.';
    }
  }

  Future<void> start({String? configurationFingerprint}) async {
    if (_disposed || !_foreground || busy || active) return;
    final generation = ++_generation;
    _pollTimer?.cancel();
    busy = true;
    attempted = true;
    error = null;
    heard = null;
    observedAt = null;
    this.configurationFingerprint = configurationFingerprint;
    // An earlier result must not be attributed to the attempt being started.
    snapshot = null;
    statusUnavailable = true;
    _notify();
    try {
      await _exitStop;
      if (!_isCurrent(generation)) return;
      final value = await _service.start();
      if (!_isCurrent(generation)) {
        // Never stop a newer attempt when an old platform reply arrives late.
        await _stopQuietly(
          attemptId: value.attemptId,
          reason: _foreground ? 'restarted' : 'screen_hidden',
        );
        return;
      }
      _accept(value);
    } catch (_) {
      if (_isCurrent(generation)) {
        statusUnavailable = true;
        error = 'Nie udało się uruchomić próby. Spróbuj ponownie.';
        await _stopQuietly(reason: 'user_stopped');
      }
    } finally {
      if (_isCurrent(generation)) {
        busy = false;
        _notify();
        _schedulePoll();
      }
    }
  }

  void _schedulePoll() {
    _pollTimer?.cancel();
    if (_disposed || !_foreground || busy || !active) return;
    _pollTimer = Timer(const Duration(milliseconds: 250), () {
      unawaited(refresh());
    });
  }

  /// Does not touch the platform until this controller has started an attempt.
  Future<void> refresh() {
    if (_disposed || !_foreground || !attempted || busy) {
      return Future<void>.value();
    }
    return _refreshOperation ??= _readStatus().whenComplete(() {
      _refreshOperation = null;
      _schedulePoll();
    });
  }

  Future<void> _readStatus() async {
    final generation = _generation;
    try {
      final value = await _service.getStatus();
      if (!_isCurrent(generation)) return;
      error = null;
      _accept(value);
    } catch (_) {
      if (!_isCurrent(generation)) return;
      // Keep the old snapshot as history, explicitly marked unavailable.
      statusUnavailable = true;
      error = 'Nie udało się odczytać wyniku próby. Spróbuj ponownie.';
    }
    if (_isCurrent(generation)) {
      _notify();
      _schedulePoll();
    }
  }

  Future<void> stop() async {
    if (_disposed || !_foreground || !attempted) return;
    final generation = ++_generation;
    _pollTimer?.cancel();
    busy = true;
    error = null;
    _notify();
    try {
      final value = await _service.stop();
      if (_isCurrent(generation)) _accept(value);
    } catch (_) {
      if (_isCurrent(generation)) {
        statusUnavailable = true;
        error = 'Nie udało się potwierdzić zatrzymania próby.';
      }
    } finally {
      if (_isCurrent(generation)) {
        busy = false;
        _notify();
      }
    }
  }

  void markHeard(bool value) {
    if (_disposed || !_foreground || statusUnavailable) return;
    final current = snapshot;
    if (current == null || current.startedAt == null) return;
    heard = value;
    observedAt = DateTime.now().toUtc();
    _notify();
  }

  Future<Map<String, Object?>> captureForDiagnostics() async {
    await refresh();
    return diagnosticSnapshot;
  }

  void resume() {
    if (_disposed) return;
    _foreground = true;
    unawaited(refresh());
  }

  Future<void> _stopQuietly({
    int? attemptId,
    String reason = 'screen_hidden',
  }) async {
    try {
      await _service.stop(attemptId: attemptId, reason: reason);
    } catch (_) {
      // Native playback also has a finite timeout and lifecycle cleanup.
    }
  }

  Future<void> stopOnExit() {
    if (_disposed || !_foreground) {
      return _exitStop ?? Future<void>.value();
    }
    _foreground = false;
    _generation++;
    busy = false;
    _pollTimer?.cancel();
    if (attempted) _exitStop = _stopQuietly();
    return _exitStop ?? Future<void>.value();
  }

  @override
  void dispose() {
    if (_disposed) return;
    unawaited(stopOnExit());
    _disposed = true;
    _pollTimer?.cancel();
    super.dispose();
  }
}
