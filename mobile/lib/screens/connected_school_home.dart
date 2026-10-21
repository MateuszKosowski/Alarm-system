import 'dart:async';

import 'package:flutter/material.dart';

import '../config/api_config.dart';
import '../config/app_theme.dart';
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
  Timer? _apiTimer;
  Timer? _nativeTimer;
  bool _routeOpen = false;
  bool _polling = false;
  String? _configurationError;
  String? _lastEventId;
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
      unawaited(_restore());
      _startTimers();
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
        unawaited(_push.disconnect());
      });
    }
  }

  void _pushChanged() {
    _changed();
    if (!_push.busy && _school?.hasSession == true) {
      unawaited(_school!.syncPush(_push.status));
      final event = _push.status?.lastReceivedEventId;
      if (event != null && event != _lastEventId) {
        _lastEventId = event;
        unawaited(_school!.refresh());
      }
    }
  }

  Future<void> _restore() async {
    await _school!.restore();
    if (!mounted || !_school!.hasSession || _school!.pendingLeave) return;
    await Future.wait([_notifications.refresh(), _push.refresh()]);
  }

  void _startTimers() {
    _apiTimer?.cancel();
    _nativeTimer?.cancel();
    const configured = int.fromEnvironment(
      'API_STATUS_REFRESH_SECONDS',
      defaultValue: 15,
    );
    final seconds = configured.clamp(5, 300);
    _apiTimer = Timer.periodic(Duration(seconds: seconds), (_) {
      if (_school?.pendingLeave == true && !_routeOpen) {
        unawaited(_school!.retryPending());
      } else if (_school?.hasSession == true) {
        unawaited(_school!.refresh());
        unawaited(_school!.pollTest());
      }
    });
    const nativeConfigured = int.fromEnvironment(
      'API_NATIVE_REFRESH_SECONDS',
      defaultValue: 2,
    );
    _nativeTimer = Timer.periodic(
      Duration(seconds: nativeConfigured.clamp(1, 30)),
      (_) async {
        if (_polling ||
            !mounted ||
            _school?.hasSession != true ||
            _school!.pendingLeave) {
          return;
        }
        _polling = true;
        try {
          await _push.refresh();
        } finally {
          _polling = false;
        }
      },
    );
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _startTimers();
      if (_school?.pendingLeave == true || _school?.pendingJoin == true) {
        unawaited(_school!.retryPending());
      } else if (_school?.hasSession == true) {
        unawaited(_school!.refresh());
        unawaited(_notifications.refresh());
        unawaited(_push.refresh());
      }
    } else {
      _apiTimer?.cancel();
      _nativeTimer?.cancel();
    }
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _apiTimer?.cancel();
    _nativeTimer?.cancel();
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
          SurfaceCard(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  member.schoolName,
                  style: Theme.of(context).textTheme.titleLarge,
                ),
                const SizedBox(height: 12),
                Chip(label: Text(member.role.label)),
                if (member.role == SchoolRole.teacher)
                  Text('${member.firstName} ${member.lastName}'),
              ],
            ),
          ),
          const SizedBox(height: 18),
          SurfaceCard(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Icon(
                  active
                      ? Icons.campaign_rounded
                      : cancelled
                      ? Icons.check_circle_outline
                      : Icons.shield_outlined,
                  color: active ? Colors.red : AppColors.teal,
                  size: 38,
                ),
                const SizedBox(height: 12),
                Text(
                  status,
                  key: const Key('school-alarm-status'),
                  style: Theme.of(context).textTheme.titleLarge,
                ),
                if (alarm != null) ...[
                  const SizedBox(height: 8),
                  Text(alarm.message),
                  if (alarm.triggeredByName != null)
                    Text('Zgłosił(a): ${alarm.triggeredByName}'),
                ],
                const SizedBox(height: 10),
                Text(
                  school.online ? 'Stan pobrany z serwera.' : 'Brak aktualnego połączenia. Wyświetlamy ostatni znany stan.',
                  style: const TextStyle(color: AppColors.muted),
                ),
                if (member.role == SchoolRole.teacher) ...[
                  const SizedBox(height: 18),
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
                const SizedBox(height: 12),
                TextButton.icon(
                  key: const Key('refresh-school-button'),
                  onPressed: school.busy || school.refreshing
                      ? null
                      : school.refresh,
                  icon: const Icon(Icons.refresh),
                  label: Text(
                    school.refreshing ? 'Odświeżanie…' : 'Odśwież status',
                  ),
                ),
              ],
            ),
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
