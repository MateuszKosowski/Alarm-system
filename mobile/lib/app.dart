import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';

import 'config/app_theme.dart';
import 'config/api_config.dart';
import 'controller/onboarding_controller.dart';
import 'controller/notification_setup_controller.dart';
import 'controller/push_connection_controller.dart';
import 'model/school_membership.dart';
import 'repository/demo_invitation_repository.dart';
import 'repository/invitation_repository.dart';
import 'repository/membership_repository.dart';
import 'repository/shared_preferences_membership_repository.dart';
import 'screens/manual_code_screen.dart';
import 'screens/notification_setup_screen.dart';
import 'screens/pending_verification_screen.dart';
import 'screens/qr_scanner_screen.dart';
import 'screens/school_invitation_screen.dart';
import 'screens/school_home_screen.dart';
import 'screens/restoring_membership_screen.dart';
import 'screens/welcome_screen.dart';
import 'screens/connected_school_home.dart';
import 'service/notification_service.dart';
import 'service/push_notification_service.dart';
import 'service/school_api.dart';
import 'service/session_store.dart';
import 'widgets/onboarding_layout.dart';
import 'widgets/demo_invitation_sheet.dart';
import 'widgets/leave_school_dialog.dart';

class AlarmSystemApp extends StatelessWidget {
  const AlarmSystemApp({
    super.key,
    this.invitationRepository,
    this.scannerBuilder,
    this.notificationService,
    this.membershipRepository,
    this.pushNotificationService,
    this.demoMode,
    this.api,
    this.sessionStore,
  });

  final InvitationRepository? invitationRepository;
  final WidgetBuilder? scannerBuilder;
  final NotificationService? notificationService;
  final MembershipRepository? membershipRepository;
  final PushNotificationService? pushNotificationService;
  final bool? demoMode;
  final SchoolApi? api;
  final SessionStore? sessionStore;

  @override
  Widget build(BuildContext context) => MaterialApp(
    title: 'AlarmSystem',
    debugShowCheckedModeBanner: false,
    theme: buildAppTheme(),
    locale: const Locale('pl'),
    supportedLocales: const [Locale('pl')],
    localizationsDelegates: GlobalMaterialLocalizations.delegates,
    builder: (context, child) =>
        AppModeScope(demo: demoMode ?? ApiConfig.demoMode, child: child!),
    home: (demoMode ?? ApiConfig.demoMode)
        ? _OnboardingHome(
            repository: invitationRepository ?? DemoInvitationRepository(),
            scannerBuilder: scannerBuilder,
            notificationService:
                notificationService ?? const AndroidNotificationService(),
            membershipRepository:
                membershipRepository ?? SharedPreferencesMembershipRepository(),
            pushNotificationService:
                pushNotificationService ??
                const AndroidPushNotificationService(),
          )
        : ConnectedSchoolHome(
            api: api,
            store: sessionStore,
            notificationService:
                notificationService ?? const AndroidNotificationService(),
            pushService:
                pushNotificationService ??
                const AndroidPushNotificationService(),
            scannerBuilder: scannerBuilder,
          ),
  );
}

class _OnboardingHome extends StatefulWidget {
  const _OnboardingHome({
    required this.repository,
    required this.notificationService,
    required this.membershipRepository,
    required this.pushNotificationService,
    this.scannerBuilder,
  });

  final InvitationRepository repository;
  final WidgetBuilder? scannerBuilder;
  final NotificationService notificationService;
  final MembershipRepository membershipRepository;
  final PushNotificationService pushNotificationService;

  @override
  State<_OnboardingHome> createState() => _OnboardingHomeState();
}

class _OnboardingHomeState extends State<_OnboardingHome>
    with WidgetsBindingObserver {
  late final _controller = OnboardingController(
    widget.repository,
    membershipRepository: widget.membershipRepository,
  );
  late final _notifications = NotificationSetupController(
    widget.notificationService,
  );
  late final _push = PushConnectionController(widget.pushNotificationService);
  late final _stateChanges = Listenable.merge([
    _controller,
    _notifications,
    _push,
  ]);
  bool _routeOpen = false;
  bool _leavingSchool = false;
  String? _leaveError;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    unawaited(_restoreMembership());
  }

  Future<void> _restoreMembership() async {
    await _controller.restore();
    if (mounted && _controller.stage == OnboardingStage.joined) {
      await _notifications.refresh();
      if (mounted) await _push.refresh();
    }
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed &&
        _controller.stage == OnboardingStage.joined &&
        !_routeOpen) {
      unawaited(_notifications.refresh());
      unawaited(_push.refresh());
    }
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _controller.dispose();
    _notifications.dispose();
    _push.dispose();
    super.dispose();
  }

  Future<void> _scan() async {
    if (_routeOpen || _controller.busy) return;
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
      await _controller.readCode(result.code!);
    }
  }

  Future<void> _manual() async {
    if (_routeOpen || _controller.busy) return;
    _routeOpen = true;
    final code = await Navigator.of(
      context,
    ).push<String>(MaterialPageRoute(builder: (_) => const ManualCodeScreen()));
    _routeOpen = false;
    if (mounted && code != null) await _controller.readCode(code);
  }

  Future<void> _demo() async {
    if (_routeOpen || _controller.busy) return;
    _routeOpen = true;
    final code = await showDemoInvitationSheet(context);
    _routeOpen = false;
    if (mounted && code != null) await _controller.readCode(code);
  }

  Future<void> _leaveSchool() async {
    if (_routeOpen || _controller.busy) return;
    _routeOpen = true;
    try {
      final confirmed = await showLeaveSchoolDialog(context);
      if (!mounted || !confirmed) return;
      setState(() {
        _leavingSchool = true;
        _leaveError = null;
      });
      // Stop remote delivery before clearing membership. A failed native stop
      // keeps this screen available for retry instead of claiming departure.
      await _push.refresh();
      if (!mounted) return;
      if (_push.status == null) {
        setState(
          () => _leaveError = 'Nie udało się sprawdzić odbiornika powiadomień. Spróbuj ponownie.',
        );
        return;
      }
      if (_push.status!.supported) {
        await _push.disconnect();
        if (!mounted) return;
        if (_push.status == null || _push.status!.enabled) {
          setState(
            () => _leaveError = 'Nie udało się wyłączyć odbiornika powiadomień. Spróbuj ponownie.',
          );
          return;
        }
      }
      if (await _controller.leaveSchool() && mounted) _notifications.reset();
    } finally {
      _routeOpen = false;
      if (mounted) setState(() => _leavingSchool = false);
    }
  }

  Future<void> _configureNotifications() async {
    if (_routeOpen || _controller.busy) return;
    _routeOpen = true;
    final route = MaterialPageRoute<void>(
      builder: (_) => NotificationSetupScreen(
        controller: _notifications,
        pushController: _push,
      ),
    );
    try {
      await Navigator.of(context).push<void>(route);
      // Its dispose() stops the shared controller after the exit animation.
      await route.completed;
    } finally {
      _routeOpen = false;
      if (mounted) {
        await Future.wait([_notifications.refresh(), _push.refresh()]);
      }
    }
  }

  Future<void> _completePreview(SchoolMembership membership) async {
    await _controller.completePreview(membership);
    if (mounted && _controller.stage == OnboardingStage.joined) {
      await _notifications.refresh();
      if (mounted) await _push.refresh();
    }
  }

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: _stateChanges,
    builder: (context, _) => PopScope(
      canPop:
          !_controller.busy &&
          (_controller.stage == OnboardingStage.welcome ||
              _controller.stage == OnboardingStage.joined),
      onPopInvokedWithResult: (didPop, result) {
        if (didPop || _controller.busy) return;
        if (_controller.stage != OnboardingStage.joined) {
          _controller.reset();
        }
      },
      child: !_controller.initialized
          ? RestoringMembershipScreen(
              busy: _controller.busy,
              error: _controller.error,
              onRetry: _restoreMembership,
            )
          : switch (_controller.stage) {
              OnboardingStage.welcome => WelcomeScreen(
                onScan: _scan,
                onManual: _manual,
                onDemo: _demo,
                busy: _controller.busy,
                error: _controller.error,
              ),
              OnboardingStage.invitation => SchoolInvitationScreen(
                invitation: _controller.invitation!,
                onBack: _controller.reset,
                onJoin: _completePreview,
                busy: _controller.busy,
                error: _controller.error,
              ),
              OnboardingStage.pendingVerification => PendingVerificationScreen(
                onStartOver: _controller.reset,
                onScanAgain: _scan,
                onDemo: _demo,
                busy: _controller.busy,
                error: _controller.error,
              ),
              OnboardingStage.joined => SchoolHomeScreen(
                membership: _controller.membership!,
                onLeaveSchool: _leaveSchool,
                onConfigureNotifications: _configureNotifications,
                notificationsConfigured: _notifications.configured,
                pushReceivingEnabled: _push.status == null
                    ? null
                    : _push.status!.enabled &&
                          _push.status!.registered &&
                          _push.status!.foregroundServiceEnabled,
                busy: _controller.busy || _leavingSchool,
                error: _leaveError ?? _controller.error,
              ),
            },
    ),
  );
}
