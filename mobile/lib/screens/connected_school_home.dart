import 'dart:async';
import 'dart:convert';

import 'package:flutter/material.dart';

import '../config/api_config.dart';
import '../controller/connected_school_controller.dart';
import '../controller/notification_setup_controller.dart';
import '../controller/push_connection_controller.dart';
import '../model/school_role.dart';
import '../service/notification_service.dart';
import '../service/push_notification_service.dart';
import '../service/school_api.dart';
import '../service/session_store.dart';
import '../widgets/leave_school_dialog.dart';
import '../widgets/onboarding_layout.dart';
import '../widgets/school_alarm_card.dart';
import '../widgets/school_identity_card.dart';
import 'manual_code_screen.dart';
import 'notification_setup_screen.dart';
import 'qr_scanner_screen.dart';
import 'restoring_membership_screen.dart';
import 'school_invitation_screen.dart';
import 'welcome_screen.dart';

class ConnectedSchoolHome extends StatefulWidget {
  const ConnectedSchoolHome({
    super.key,
    this.api,
    this.store,
    required this.notificationService,
    required this.pushService,
    this.scannerBuilder,
  });
  final SchoolApi? api;
  final SessionStore? store;
  final NotificationService notificationService;
  final PushNotificationService pushService;
  final WidgetBuilder? scannerBuilder;
  @override
  State<ConnectedSchoolHome> createState() => _ConnectedSchoolHomeState();
}

class _ConnectedSchoolHomeState extends State<ConnectedSchoolHome>
    with WidgetsBindingObserver {
  ConnectedSchoolController? _school;
  late final _notifications = NotificationSetupController(
    widget.notificationService,
  );
  late final _push = PushConnectionController(widget.pushService);
  StreamSubscription<PushEvent>? _events;
  int _eventGeneration = 0;
  Future<void>? _nativeRefreshWork;
  bool _nativeRefreshWanted = false;
  bool _active = true;
  bool _routeOpen = false;
  String? _configurationError;
  String? _lastEventId;
  String? _lastStateChangeEventId;
  String? _lastPushFingerprint;
  int _handledRevocationCount = 0;
  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    try {
      _school = ConnectedSchoolController(
        widget.api ?? HttpSchoolApi(ApiConfig.fromEnvironment()),
        widget.store ?? const NativeSessionStore(),
      );
      _school!.addListener(_changed);
      _push.addListener(_pushChanged);
      _notifications.addListener(_changed);
      unawaited(_subscribeEvents());
      unawaited(_restore());
    } catch (_) {
      _configurationError = 'Ta wersja aplikacji nie ma poprawnie ustawionego adresu serwera. Zainstaluj skonfigurowaną wersję aplikacji.';
    }
  }

  void _changed() {
    if (!mounted) return;
    setState(() {});
    final revocations = _school?.accessRevocationCount ?? 0;
    if (revocations > _handledRevocationCount) {
      _handledRevocationCount = revocations;
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted || _school?.hasSession == true) return;
        // A settings route or confirmation dialog must not cover the welcome screen.
        Navigator.of(context).popUntil((route) => route.isFirst);
        _routeOpen = false;
        _lastEventId = null;
        _lastStateChangeEventId = null;
        _lastPushFingerprint = null;
        unawaited(_push.disconnect());
      });
    }
  }

  void _pushChanged() {
    _changed();
    if (_push.busy || _school?.hasSession != true) return;
    final status = _push.status;
    if (status == null) return;
    final fingerprint = jsonEncode({
      'membershipDevice': _school!.deviceId,
      'supported': status.supported,
      'enabled': status.enabled,
      'registered': status.registered,
      'token': status.deviceToken,
      'proof': status.pushRegistrationProof,
      'revokedDevice': status.revokedDeviceId,
      'revokedOrigin': status.revokedApiBaseUrl,
      'alarmEvent': status.lastReceivedEventId,
      'stateEvent': status.lastStateChangeEventId,
      'delivery': status.lastDeliveryResult,
      'alarms': status.schoolAlarms,
    });
    if (fingerprint == _lastPushFingerprint) return;
    _lastPushFingerprint = fingerprint;
    unawaited(_school!.syncPush(status));
    final alarmEvent = status.lastReceivedEventId;
    final stateEvent = status.lastStateChangeEventId;
    // Even the first snapshot may contain a push delivered while restore's
    // HTTP request was in flight. Never discard that invalidation hint.
    final changed =
        (alarmEvent != null && alarmEvent != _lastEventId) ||
        (stateEvent != null && stateEvent != _lastStateChangeEventId);
    _lastEventId = alarmEvent;
    _lastStateChangeEventId = stateEvent;
    if (changed) unawaited(_school!.refresh(manual: false));
  }

  Future<void> _restore() async {
    await _school!.restore();
    if (!mounted || !_school!.hasSession || _school!.pendingLeave) return;
    await Future.wait([_notifications.refresh(), _refreshNative()]);
  }

  Future<void> _subscribeEvents() async {
    final generation = ++_eventGeneration;
    final previous = _events;
    _events = null;
    await previous?.cancel();
    final service = widget.pushService;
    if (!mounted ||
        !_active ||
        generation != _eventGeneration ||
        service is! PushEventSource) {
      return;
    }
    _events = (service as PushEventSource).events.listen(
      _onNativeEvent,
      onError: (Object _) {
        // Older APKs retain lifecycle and manual synchronization without polling.
      },
    );
  }

  void _onNativeEvent(PushEvent event) {
    if (!mounted) return;
    final type = event.type;
    if (type == 'network_lost') {
      _school?.setNetworkAvailable(false);
    } else if (type == 'network_available') {
      final recovered = _school?.networkAvailable == false;
      _school?.setNetworkAvailable(true);
      if (!_active) return;
      if (!event.initial || recovered) {
        unawaited(_school?.synchronize());
        unawaited(_refreshNative());
      }
    } else if (type == 'push_changed') {
      unawaited(_refreshNative());
    }
  }

  Future<void> _refreshNative() {
    _nativeRefreshWanted = true;
    if (_nativeRefreshWork != null) return _nativeRefreshWork!;
    if (!mounted ||
        !_active ||
        _school?.initialized != true ||
        _school?.hasSession != true ||
        _school!.pendingLeave) {
      return Future.value();
    }
    final completed = Completer<void>();
    _nativeRefreshWork = completed.future;
    unawaited(() async {
      try {
        while (mounted &&
            _active &&
            _nativeRefreshWanted &&
            _school?.hasSession == true &&
            !_school!.pendingLeave) {
          _nativeRefreshWanted = false;
          await _push.refresh();
        }
      } finally {
        _nativeRefreshWork = null;
        completed.complete();
      }
    }());
    return completed.future;
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _active = true;
      _school?.setActive(true);
      unawaited(_subscribeEvents());
      unawaited(_school?.synchronize());
      unawaited(_notifications.refresh());
      unawaited(_refreshNative());
    } else {
      _active = false;
      ++_eventGeneration;
      unawaited(_events?.cancel());
      _events = null;
      _school?.setActive(false);
    }
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    ++_eventGeneration;
    unawaited(_events?.cancel());
    _school?.removeListener(_changed);
    _push.removeListener(_pushChanged);
    _notifications.removeListener(_changed);
    _school?.dispose();
    _push.dispose();
    _notifications.dispose();
    if (widget.api == null) _school?.api.close();
    super.dispose();
  }

  Future<void> _scan() async {
    if (_routeOpen || _school!.busy || _school!.revoking) return;
    _routeOpen = true;
    final result = await Navigator.of(context).push<QrScanResult>(
      MaterialPageRoute(
        builder: widget.scannerBuilder ?? (_) => const QrScannerScreen(),
      ),
    );
    _routeOpen = false;
    if (!mounted || result == null) return;
    if (result.manualEntry) {
      await _manual();
    } else if (result.code != null) {
      await _school!.preview(result.code!);
    }
  }

  Future<void> _manual() async {
    if (_routeOpen || _school!.busy || _school!.revoking) return;
    _routeOpen = true;
    final result = await Navigator.of(
      context,
    ).push<String>(MaterialPageRoute(builder: (_) => const ManualCodeScreen()));
    _routeOpen = false;
    if (mounted && result != null) await _school!.preview(result);
  }

  Future<void> _configure() async {
    if (_routeOpen) return;
    _routeOpen = true;
    final route = MaterialPageRoute<void>(
      builder: (_) => NotificationSetupScreen(
        controller: _notifications,
        pushController: _push,
        onRemoteTest: _school!.sendSelfTest,
        remoteTestMessage: () => _school!.testMessage,
        remoteTestEnabled: () => _school!.pushLinked && !_school!.busy,
        remoteRegistrationPending: () =>
            _school!.pendingPushRegistration && _push.status?.enabled == true,
        remoteListenable: _school,
      ),
    );
    try {
      await Navigator.of(context).push(route);
      await route.completed;
    } finally {
      _routeOpen = false;
      if (mounted) {
        await _notifications.refresh();
        await _push.refresh();
      }
    }
  }

  Future<void> _leave() async {
    if (_routeOpen) return;
    _routeOpen = true;
    try {
      final confirmed = await showLeaveSchoolDialog(context);
      if (!confirmed || !mounted) return;
      await _school!.leave();
      if (_school!.pendingLeave || !_school!.hasSession) {
        await _push.disconnect();
      }
    } finally {
      _routeOpen = false;
    }
  }

  Future<void> _startAlarm() async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Wysłać alarm testowy do szkoły?'),
        content: const Text(
          'Powiadomienie może uruchomić dźwięk i wibracje na wszystkich dołączonych telefonach tej szkoły.',
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('Wróć'),
          ),
          FilledButton(
            key: const Key('confirm-school-alarm-button'),
            onPressed: () => Navigator.pop(context, true),
            child: const Text('Wyślij alarm testowy'),
          ),
        ],
      ),
    );
    if (confirmed == true && mounted) await _school!.startAlarm();
  }

  Future<void> _retryAlarm() async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Ponowić poprzednią operację?'),
        content: const Text(
          'Serwer nie potwierdził wyniku poprzedniej operacji. Użyjemy tego samego żądania. Jeżeli nie zostało wcześniej zapisane, ponowienie może teraz uruchomić lub odwołać alarm testowy w szkole.',
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('Wróć'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, true),
            child: const Text('Ponów operację'),
          ),
        ],
      ),
    );
    if (confirmed == true && mounted) await _school!.retryAlarmCommand();
  }

  @override
  Widget build(BuildContext context) {
    if (_configurationError != null) {
      return OnboardingLayout(
        child: InfoMessage(message: _configurationError!, isError: true),
      );
    }
    final school = _school!;
    if (!school.initialized) {
      return RestoringMembershipScreen(
        busy: school.busy,
        error: school.error,
        onRetry: _restore,
      );
    }
    if (school.pendingLeave || school.pendingJoin) {
      return OnboardingLayout(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(
              school.pendingLeave
                  ? 'Kończenie opuszczania szkoły'
                  : 'Kończenie dołączania',
              style: Theme.of(context).textTheme.headlineMedium,
            ),
            const SizedBox(height: 16),
            Text(
              school.pendingLeave
                  ? 'Kończymy wyłączenie odbioru i potwierdzenie opuszczenia na serwerze. Zachowujemy dane potrzebne do bezpiecznego ponowienia tej operacji.'
                  : 'Sprawdzamy wynik ostatniej próby. Ponowienie używa tego samego żądania i nie tworzy kolejnej instalacji.',
            ),
            if (school.error != null) ...[
              const SizedBox(height: 16),
              InfoMessage(message: school.error!, isError: true),
            ],
            const SizedBox(height: 18),
            ActionButton(
              label: 'Ponów połączenie',
              onPressed: school.busy ? null : school.retryPending,
              busy: school.busy,
            ),
          ],
        ),
      );
    }
    if (school.membership == null) {
      if (school.invitation != null) {
        return SchoolInvitationScreen(
          invitation: school.invitation!,
          onBack: school.back,
          onJoin: (value) async {
            await school.join(value);
            if (mounted && school.hasSession) {
              await Future.wait([_notifications.refresh(), _push.refresh()]);
            }
          },
          busy: school.busy,
          error: school.error,
        );
      }
      return WelcomeScreen(
        onScan: _scan,
        onManual: _manual,
        onDemo: () {},
        busy: school.busy || school.revoking,
        error: school.error,
      );
    }
    return _home(context, school);
  }

  Widget _home(BuildContext context, ConnectedSchoolController school) {
    final member = school.membership!;
    final alarm = school.currentAlarm;
    final active = school.alarmActive;
    final cancelled = alarm?.status == 'CANCELLED';
    final status = alarm == null && school.lastSyncedAt == null
        ? 'Status nieznany'
        : active
        ? 'Alarm testowy'
        : cancelled
        ? 'Alarm odwołany'
        : alarm == null
        ? 'Brak alarmu'
        : 'Alarm wygasł';
    return OnboardingLayout(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            'Twoja szkoła',
            style: Theme.of(context).textTheme.headlineMedium,
          ),
          if (school.error != null) ...[
            const SizedBox(height: 16),
            InfoMessage(message: school.error!, isError: true),
          ],
          if (school.commandMessage != null) ...[
            const SizedBox(height: 16),
            InfoMessage(message: school.commandMessage!),
          ],
          if (school.busy) ...[
            const SizedBox(height: 16),
            const LinearProgressIndicator(),
            const SizedBox(height: 8),
            const Text(
              'Łączymy z serwerem. Pierwsze uruchomienie może potrwać chwilę.',
            ),
          ],
          const SizedBox(height: 20),
          SchoolIdentityCard(membership: member),
          const SizedBox(height: 18),
          SchoolAlarmCard(
            key: const Key('school-alarm-card'),
            state: active
                ? SchoolAlarmCardState.active
                : cancelled
                ? SchoolAlarmCardState.cancelled
                : school.lastSyncedAt == null
                ? SchoolAlarmCardState.unknown
                : SchoolAlarmCardState.idle,
            title: status,
            message: alarm?.message,
            reportedBy: alarm?.triggeredByName,
            offline: !school.online,
            refreshing: school.refreshing,
            onRefresh: school.busy || school.refreshing ? null : school.refresh,
            actions: [
              if (member.role == SchoolRole.teacher) ...[
                ActionButton(
                  key: const Key('school-start-alarm-button'),
                  label: 'Wyślij alarm testowy',
                  icon: Icons.campaign_outlined,
                  onPressed:
                      school.canMutate &&
                          school.canManageAlarms &&
                          !active &&
                          !school.pendingAlarmCommand
                      ? _startAlarm
                      : null,
                ),
                const SizedBox(height: 10),
                OutlinedButton(
                  key: const Key('school-cancel-alarm-button'),
                  onPressed:
                      school.canMutate &&
                          school.canManageAlarms &&
                          active &&
                          !school.pendingAlarmCommand
                      ? school.cancelAlarm
                      : null,
                  child: const Text('Odwołaj alarm'),
                ),
                if (!school.canManageAlarms)
                  const Text(
                    'Brak uprawnień do zarządzania alarmami lub stan nie został jeszcze pobrany z serwera.',
                  ),
                if (school.pendingAlarmCommand) ...[
                  const SizedBox(height: 12),
                  const Text(
                    'Wynik ostatniej operacji wymaga sprawdzenia. Odśwież status lub świadomie ponów to samo żądanie.',
                  ),
                  TextButton(
                    key: const Key('retry-school-alarm-button'),
                    onPressed: school.canMutate && school.canManageAlarms
                        ? _retryAlarm
                        : null,
                    child: const Text('Ponów ostatnią operację'),
                  ),
                ],
              ],
            ],
          ),
          const SizedBox(height: 18),
          SurfaceCard(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Text(
                  'Powiadomienia i uprawnienia',
                  style: Theme.of(context).textTheme.titleMedium,
                ),
                const SizedBox(height: 10),
                Text(
                  _notifications.configured
                      ? 'Powiadomienia i dźwięk skonfigurowane'
                      : 'Powiadomienia wymagają konfiguracji',
                ),
                const SizedBox(height: 8),
                Text(
                  school.pushLinked
                      ? 'Telefon jest przypisany do odbioru powiadomień.'
                      : school.pendingPushRegistration &&
                            _push.status?.enabled == true
                      ? 'Sprawdzamy odbiór powiadomień…'
                      : 'Włącz odbiór w tle, aby połączyć telefon z systemem powiadomień.',
                ),
                const SizedBox(height: 16),
                ActionButton(
                  key: const Key('configure-notifications-button'),
                  label: 'Otwórz ustawienia',
                  onPressed: school.busy ? null : _configure,
                ),
              ],
            ),
          ),
          const SizedBox(height: 22),
          OutlinedButton(
            key: const Key('leave-school-button'),
            onPressed: school.busy ? null : _leave,
            child: const Text('Opuść szkołę'),
          ),
        ],
      ),
    );
  }
}
