import 'dart:async';

import 'package:flutter/foundation.dart';

import '../model/push_status.dart';
import '../service/push_notification_service.dart';

enum PushConnectionOperation {
  refreshing,
  connecting,
  disconnecting,
  batterySettings,
}

class PushConnectionController extends ChangeNotifier {
  PushConnectionController(this._service);

  final PushNotificationService _service;
  PushStatus? status;
  String? error;
  PushConnectionOperation? operation;
  bool _disposed = false;
  bool _refreshPending = false;
  int _pendingOperations = 0;
  int _generation = 0;
  Future<void> _tail = Future<void>.value();

  bool get busy => _pendingOperations > 0;

  bool _current(int generation) => !_disposed && generation == _generation;

  Future<void> _schedule(
    PushConnectionOperation next,
    Future<PushStatus> Function() action,
  ) {
    if (_disposed) return Future<void>.value();
    final generation = ++_generation;
    _pendingOperations++;
    operation = next;
    error = null;
    if (next == PushConnectionOperation.disconnecting) status = null;
    notifyListeners();

    final work = _tail.then((_) async {
      if (_disposed) return;
      try {
        final result = await action();
        if (_current(generation)) status = result;
      } catch (failure) {
        if (_current(generation)) {
          // A failed read or mutation cannot confirm a previous enabled state.
          status = null;
          error = failure is PushNotificationFailure ? failure.message : 'Nie udało się sprawdzić odbioru powiadomień. Spróbuj ponownie.';
        }
      }
    });
    final completed = work.whenComplete(() {
      _pendingOperations--;
      if (_disposed || busy) return;
      operation = null;
      notifyListeners();
      if (_refreshPending) {
        _refreshPending = false;
        scheduleMicrotask(() {
          if (!_disposed) unawaited(refresh());
        });
      }
    });
    _tail = completed;
    return completed;
  }

  Future<void> refresh() {
    if (_disposed) return Future<void>.value();
    if (busy) {
      _refreshPending = true;
      return _tail;
    }
    return _schedule(PushConnectionOperation.refreshing, _service.getStatus);
  }

  Future<void> connect() {
    if (_disposed) return Future<void>.value();
    if (busy) return _tail;
    return _schedule(PushConnectionOperation.connecting, _service.connect);
  }

  Future<void> disconnect() {
    if (_disposed) return Future<void>.value();
    if (operation == PushConnectionOperation.disconnecting) return _tail;
    _refreshPending = false;
    // Serialize an explicit stop after an in-flight registration. Its late
    // response is invalidated immediately and cannot re-enable the UI.
    return _schedule(
      PushConnectionOperation.disconnecting,
      _service.disconnect,
    );
  }

  Future<void> openBatterySettings() {
    if (_disposed) return Future<void>.value();
    if (busy) return _tail;
    return _schedule(PushConnectionOperation.batterySettings, () async {
      await _service.openBatterySettings();
      return _service.getStatus();
    });
  }

  @override
  void dispose() {
    if (_disposed) return;
    _disposed = true;
    ++_generation;
    // The native receiver must survive closing the screen or Flutter activity.
    super.dispose();
  }
}
