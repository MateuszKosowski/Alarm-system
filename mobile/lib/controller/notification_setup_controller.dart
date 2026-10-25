import 'dart:async';

import 'package:flutter/foundation.dart';

import '../model/notification_settings.dart';
import '../service/notification_service.dart';

class NotificationSetupController extends ChangeNotifier {
  NotificationSetupController(this._service);

  final NotificationService _service;
  NotificationSettings? settings;
  bool busy = false;
  bool testSent = false;
  bool statusUnavailable = true;
  DateTime? lastTestAt;
  String? error;
  bool _disposed = false;
  bool _refreshPending = false;
  bool _active = true;
  bool _testVibrationMayBeActive = false;
  int _requestId = 0;
  Future<void>? _exitVibrationStop;

  /// Reflects Android's settings, independently of running a local test.
  bool get configured => !statusUnavailable && settings?.ready == true;

  void _clearTest() {
    testSent = false;
    lastTestAt = null;
  }

  void _acceptStatus(NotificationSettings value) {
    if (_disposed) return;
    if (settings?.fingerprint != value.fingerprint) _clearTest();
    settings = value;
    statusUnavailable = false;
  }

  bool _isCurrent(int requestId) =>
      !_disposed && _active && requestId == _requestId;

  Future<void> _run(Future<void> Function(int requestId) operation) async {
    if (_disposed || !_active || busy) return;
    final requestId = _requestId;
    busy = true;
    error = null;
    notifyListeners();
    try {
      // Finish an earlier route's local signal stop before starting a new test.
      await _exitVibrationStop;
      if (_isCurrent(requestId)) await operation(requestId);
    } catch (failure) {
      if (_isCurrent(requestId)) {
        if (failure is NotificationFailure && failure.settings != null) {
          _acceptStatus(failure.settings!);
        }
        error = failure is NotificationFailure
            ? failure.message
            : 'Nie udało się sprawdzić powiadomień. Spróbuj ponownie.';
      }
    } finally {
      if (!_disposed) {
        busy = false;
        if (_isCurrent(requestId)) notifyListeners();
        if (_refreshPending && _active) {
          _refreshPending = false;
          await refresh();
        }
      }
    }
  }

  Future<NotificationSettings> _getStatus(int requestId) async {
    try {
      return await _service.getStatus();
    } catch (failure) {
      if (_isCurrent(requestId)) {
        // An old successful snapshot cannot confirm the current configuration.
        settings = null;
        statusUnavailable = true;
        _clearTest();
      }
      if (failure is NotificationFailure) {
        // A failed read has no authoritative settings snapshot to accept.
        throw NotificationFailure(failure.message);
      }
      rethrow;
    }
  }

  Future<void> refresh() async {
    if (_disposed) return;
    _active = true;
    if (busy) {
      _refreshPending = true;
      return;
    }
    await _run((requestId) async {
      final status = await _getStatus(requestId);
      if (_isCurrent(requestId)) _acceptStatus(status);
    });
  }

  Future<void> _changeSettings(Future<void> Function() open) =>
      _run((requestId) async {
        _clearTest();
        await open();
        if (!_isCurrent(requestId)) return;
        final status = await _getStatus(requestId);
        if (_isCurrent(requestId)) _acceptStatus(status);
      });

  Future<void> requestPermission() =>
      _changeSettings(_service.requestPermission);
  Future<void> openPolicySettings() =>
      _changeSettings(_service.openPolicySettings);
  Future<void> openDndExceptionSettings() =>
      _changeSettings(_service.openDndExceptionSettings);
  Future<void> openAppNotificationSettings() =>
      _changeSettings(_service.openAppNotificationSettings);
  Future<void> openChannelSettings() =>
      _changeSettings(_service.openChannelSettings);
  Future<void> openVisualChannelSettings() =>
      _changeSettings(_service.openVisualChannelSettings);
  Future<void> openTestSettings() => settings?.visualChannelNeedsRepair == true
      ? openVisualChannelSettings()
      : openChannelSettings();
  Future<void> openSoundSettings() =>
      _changeSettings(_service.openSoundSettings);

  Future<void> runTest() => _run((requestId) async {
    _clearTest();
    final status = await _getStatus(requestId);
    if (!_isCurrent(requestId)) return;
    _acceptStatus(status);
    if (settings?.canRunTest != true) {
      throw const NotificationFailure(
        'Do próby powiadomienia włącz powiadomienia aplikacji i kanał „Alarmy szkolne”.',
      );
    }
    // The native call can finish after this route has already been closed.
    _testVibrationMayBeActive = true;
    late final NotificationSettings postedStatus;
    try {
      postedStatus = await _service.showTest();
    } catch (_) {
      await _cancelQuietly();
      rethrow;
    }
    if (!_isCurrent(requestId)) {
      if (postedStatus.canRunTest) {
        await _stopVibrationQuietly();
      } else {
        await _cancelQuietly();
      }
      return;
    }
    _acceptStatus(postedStatus);
    testSent = postedStatus.canRunTest;
    if (testSent) lastTestAt = DateTime.now();
    if (!testSent) {
      await _cancelQuietly();
      throw const NotificationFailure(
        'Ustawienia zmieniły się w trakcie testu. Sprawdź je i powtórz próbę.',
      );
    }
  });

  Future<void> _cancelNativeTest() async {
    await _service.cancelTest();
    _testVibrationMayBeActive = false;
  }

  Future<void> _stopNativeVibration() async {
    await _service.stopTestVibration();
    _testVibrationMayBeActive = false;
  }

  Future<void> _cancelQuietly() async {
    try {
      await _cancelNativeTest();
    } catch (_) {
      // A failed test must not leave a misleading notification behind.
    }
  }

  Future<void> _stopVibrationQuietly() async {
    try {
      await _stopNativeVibration();
    } catch (_) {
      // Route disposal cannot report a failure; the native signal also ends.
    }
  }

  Future<void> cancelTest() => _run((_) async {
    await _cancelNativeTest();
    _clearTest();
  });

  /// Stops the local test signal on exit and keeps its notification available.
  Future<void> stopOnExit() {
    if (_disposed || !_active) {
      return _exitVibrationStop ?? Future<void>.value();
    }
    _active = false;
    _requestId++;
    _refreshPending = false;
    _clearTest();
    if (_testVibrationMayBeActive) {
      _exitVibrationStop = _stopVibrationQuietly();
    }
    return _exitVibrationStop ?? Future<void>.value();
  }

  /// Ends this in-memory preview without revoking Android's permissions.
  void reset() {
    if (_disposed || busy) return;
    _clearTest();
    error = null;
    notifyListeners();
  }

  @override
  void dispose() {
    if (_disposed) return;
    unawaited(stopOnExit());
    _disposed = true;
    super.dispose();
  }
}
