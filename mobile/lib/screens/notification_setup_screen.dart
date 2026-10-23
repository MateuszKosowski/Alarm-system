import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../config/app_theme.dart';
import '../controller/alarm_audio_test_controller.dart';
import '../controller/notification_setup_controller.dart';
import '../controller/push_connection_controller.dart';
import '../model/notification_settings.dart';
import '../model/alarm_audio_test.dart';
import '../model/remote_alarm_audio.dart';
import '../service/alarm_audio_test_service.dart';
import '../service/notification_diagnostics.dart';
import '../service/remote_alarm_audio_service.dart';
import '../widgets/onboarding_layout.dart';
import '../widgets/push_setup_section.dart';
import '../widgets/setup_status_line.dart';

class NotificationSetupScreen extends StatefulWidget {
  const NotificationSetupScreen({
    super.key,
    required this.controller,
    this.audioTestController,
    this.remoteAlarmAudioService = const AndroidRemoteAlarmAudioService(),
    this.pushController,
    this.onBack,
    this.onRemoteTest,
    this.remoteTestMessage,
    this.remoteTestEnabled,
    this.remoteRegistrationPending,
    this.remoteListenable,
  });

  final NotificationSetupController controller;
  final AlarmAudioTestController? audioTestController;
  final RemoteAlarmAudioService remoteAlarmAudioService;
  final PushConnectionController? pushController;
  final VoidCallback? onBack;
  final Future<void> Function()? onRemoteTest;
  final String? Function()? remoteTestMessage;
  final bool Function()? remoteTestEnabled;
  final bool Function()? remoteRegistrationPending;
  final Listenable? remoteListenable;

  @override
  State<NotificationSetupScreen> createState() =>
      _NotificationSetupScreenState();
}

class _NotificationSetupScreenState extends State<NotificationSetupScreen>
    with WidgetsBindingObserver {
  NotificationSetupController get _controller => widget.controller;
  late final AlarmAudioTestController _audioController;
  bool _copyingDiagnostics = false;
  bool _showSoundHelp = false;

  @override
  void initState() {
    super.initState();
    _audioController =
        widget.audioTestController ??
        AlarmAudioTestController(const AndroidAlarmAudioTestService());
    _audioController.resume();
    WidgetsBinding.instance.addObserver(this);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) unawaited(_refreshSettings());
    });
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _audioController.resume();
      unawaited(_refreshSettings());
    } else if (state == AppLifecycleState.paused ||
        state == AppLifecycleState.hidden ||
        state == AppLifecycleState.detached) {
      unawaited(_audioController.stopOnExit());
    }
  }

  Future<void> _refreshSettings() async {
    await Future.wait<void>([
      _controller.refresh(),
      if (widget.pushController != null) widget.pushController!.refresh(),
    ]);
  }

  Future<void> _requestPermission() async {
    await _controller.requestPermission();
    // A permission popup need not produce a resume callback on every phone.
    // Read the receiver's permission snapshot after the explicit request too.
    if (mounted) await widget.pushController?.refresh();
  }

  Future<void> _copyDiagnostics() async {
    if (_copyingDiagnostics) return;
    setState(() => _copyingDiagnostics = true);
    try {
      await _refreshSettings();
      await _audioController.captureForDiagnostics();
      if (!mounted) return;
      final settings = _controller.settings;
      if (_controller.busy ||
          _controller.statusUnavailable ||
          settings == null) {
        _showMessage(
          'Nie udało się odczytać aktualnych ustawień. Diagnostyka nie została skopiowana.',
        );
        return;
      }
      RemoteAlarmAudioSnapshot? remoteAudio;
      try {
        remoteAudio = await widget.remoteAlarmAudioService.getStatus();
      } catch (_) {
        // A missing remote status must not prevent copying other diagnostics.
      }
      if (!mounted) return;
      final report = NotificationDiagnostics.format(
        settings: settings,
        pushStatus: widget.pushController?.busy == true
            ? null
            : widget.pushController?.status,
        lastTestAt: _controller.lastTestAt,
        testSent: _controller.testSent,
        audioTest: _audioController.snapshot,
        audioTestHeard: _audioController.heard,
        audioTestObservedAt: _audioController.observedAt,
        audioTestSettingsChanged: _audioController.attempted
            ? _audioController.configurationFingerprint != settings.fingerprint
            : null,
        audioTestStatusAvailable:
            !_audioController.attempted || !_audioController.statusUnavailable,
        remoteAudio: remoteAudio,
        remoteAudioStatusAvailable: remoteAudio != null,
        capturedAt: DateTime.now().toUtc(),
      );
      await Clipboard.setData(ClipboardData(text: report));
      if (mounted) _showMessage('Skopiowano aktualną diagnostykę telefonu.');
    } catch (_) {
      if (mounted) _showMessage('Nie udało się skopiować diagnostyki.');
    } finally {
      if (mounted) setState(() => _copyingDiagnostics = false);
    }
  }

  void _showMessage(String message) {
    ScaffoldMessenger.of(context)
        .showSnackBar(SnackBar(content: Text(message)));
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    unawaited(_controller.stopOnExit());
    if (widget.audioTestController == null) {
      _audioController.dispose();
    } else {
      unawaited(_audioController.stopOnExit());
    }
    super.dispose();
  }

  Future<void> _confirmTest() async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        scrollable: true,
        title: const Text('Uruchomić alarm testowy?'),
        content: const Text(
          'Telefon spróbuje odtworzyć dźwięk i zawibrować przez kilka sekund.',
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(context).pop(false),
            child: const Text('Wróć'),
          ),
          FilledButton(
            key: const Key('confirm-notification-test-button'),
            onPressed: () => Navigator.of(context).pop(true),
            child: const Text('Uruchom próbę'),
          ),
        ],
      ),
    );
    if (confirmed == true && mounted) {
      if (_audioController.attempted) await _audioController.stop();
      if (mounted) await _controller.runTest();
    }
  }

  Future<void> _confirmAudioTest() async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        scrollable: true,
        title: const Text('Sprawdzić sam dźwięk?'),
        content: const Text(
          'Próba potrwa 4 sekundy. Zostań na tym ekranie. '
          'Głośność telefonu pozostanie bez zmian.',
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('Wróć'),
          ),
          FilledButton(
            key: const Key('confirm-alarm-audio-test-button'),
            onPressed: () => Navigator.pop(context, true),
            child: const Text('Sprawdź dźwięk'),
          ),
        ],
      ),
    );
    if (confirmed != true || !mounted) return;
    await _controller.refresh();
    if (!mounted) return;
    await _audioController.start(
      configurationFingerprint: _controller.settings?.fingerprint,
    );
  }

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: Listenable.merge([
      _controller,
      _audioController,
      if (widget.pushController != null) widget.pushController!,
      if (widget.remoteListenable != null) widget.remoteListenable!,
    ]),
    builder: (context, _) {
      final settings = _controller.settings;
      final busy =
          _controller.busy ||
          _audioController.busy ||
          _audioController.active ||
          widget.pushController?.busy == true ||
          _copyingDiagnostics;
      final available =
          !kIsWeb && defaultTargetPlatform == TargetPlatform.android && !busy;
      final canRunTest =
          settings?.canRunTest == true && !_controller.statusUnavailable;
      final notifications = _knownFlag(
        settings,
        'notificationsEnabled',
        settings?.notificationsEnabled,
      );
      final volume = settings?.alarmVolumePercent;
      final signalRepair = _signalRepair(settings);

      return OnboardingLayout(
        onBack: widget.onBack ?? () => Navigator.of(context).maybePop(),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(
              'Ustaw alarmy szkolne',
              style: Theme.of(context).textTheme.headlineMedium,
            ),
            const SizedBox(height: 10),
            const Text(
              'Wykonaj te kroki, a potem sprawdź alarm na telefonie.',
              style: TextStyle(color: AppColors.muted),
            ),
            if (_controller.error != null) ...[
              const SizedBox(height: 14),
              InfoMessage(message: _controller.error!, isError: true),
            ],
            if (settings != null && !settings.supported) ...[
              const SizedBox(height: 14),
              const InfoMessage(
                message: 'Ta funkcja wymaga Androida 8 lub nowszego.',
              ),
            ],
            SizedBox(
              height: 20,
              child: busy
                  ? const Center(child: LinearProgressIndicator())
                  : null,
            ),
            _SetupCard(
              title: '1. Pokaż alarm na ekranie',
              icon: Icons.notifications_active_outlined,
              children: [
                const Text(
                  'Włącz powiadomienia, aby zobaczyć alarm ze szkoły.',
                  style: TextStyle(color: AppColors.muted),
                ),
                const SizedBox(height: 10),
                SetupStatusLine(
                  label: 'Powiadomienia',
                  value: notifications == null
                      ? 'Do sprawdzenia'
                      : notifications
                      ? 'Włączone'
                      : 'Wyłączone',
                  enabled: notifications,
                ),
                if (notifications != true) ...[
                  const SizedBox(height: 12),
                  ActionButton(
                    key: const Key('notification-permission-button'),
                    label: 'Włącz powiadomienia',
                    onPressed: available ? _requestPermission : null,
                  ),
                ],
              ],
            ),
            const SizedBox(height: 14),
            _SetupCard(
              title: '2. Usłysz alarm',
              icon: Icons.volume_up_outlined,
              children: [
                Text(
                  signalRepair?.message ?? 'Używasz trybu „Nie przeszkadzać”? Pozwól w nim na alarmy.',
                  key: signalRepair == null
                      ? null
                      : const Key('notification-signal-repair-status'),
                  style: const TextStyle(color: AppColors.muted),
                ),
                const SizedBox(height: 6),
                Row(
                  children: [
                    Expanded(
                      child: SetupStatusLine(
                        label: 'Głośność alarmu',
                        value: volume == null ? 'Do sprawdzenia' : '$volume%',
                        enabled: volume == null ? null : volume > 0,
                      ),
                    ),
                    TextButton(
                      key: const Key('notification-sound-settings-button'),
                      onPressed: available
                          ? _controller.openSoundSettings
                          : null,
                      child: const Text('Zmień'),
                    ),
                  ],
                ),
                if (_soundAttention(settings) case final message?) ...[
                  const SizedBox(height: 6),
                  Text(message, style: const TextStyle(color: AppColors.muted)),
                ],
                if (signalRepair != null) ...[
                  const SizedBox(height: 12),
                  ActionButton(
                    key: const Key('notification-app-sound-settings-button'),
                    label: signalRepair.label,
                    onPressed: available
                        ? _controller.openAppNotificationSettings
                        : null,
                  ),
                ],
                const SizedBox(height: 10),
                OutlinedButton(
                  key: const Key('notification-dnd-exceptions-button'),
                  onPressed: available
                      ? _controller.openDndExceptionSettings
                      : null,
                  child: const Text(
                    'Sprawdź ustawienia wyciszenia',
                    textAlign: TextAlign.center,
                  ),
                ),
                TextButton(
                  key: const Key('notification-sound-help-button'),
                  onPressed: available
                      ? () => setState(() => _showSoundHelp = !_showSoundHelp)
                      : null,
                  child: Text(
                    _showSoundHelp
                        ? 'Schowaj podpowiedź'
                        : 'Nie widzę tej opcji',
                  ),
                ),
                if (_showSoundHelp) ...[
                  Text(
                    signalRepair == null
                        ? 'Poszukaj AlarmSystem w wyjątkach albo otwórz ustawienia powiadomień poniżej.'
                        : 'W ustawieniach AlarmSystem sprawdź „Dzwonek” i „Wibracja”, '
                              'a potem „Alarmy szkolne”.',
                    style: const TextStyle(color: AppColors.muted),
                  ),
                  const SizedBox(height: 8),
                  OutlinedButton(
                    key: const Key('notification-bypass-settings-button'),
                    onPressed: available
                        ? _controller.openChannelSettings
                        : null,
                    child: const Text(
                      'Otwórz inne ustawienia dźwięku',
                      textAlign: TextAlign.center,
                    ),
                  ),
                ],
              ],
            ),
            const SizedBox(height: 14),
            if (widget.pushController != null) ...[
              PushSetupSection(
                controller: widget.pushController!,
                controlsEnabled: !_controller.busy && !_copyingDiagnostics,
              ),
              const SizedBox(height: 14),
            ],
            _SetupCard(
              title: widget.pushController == null
                  ? '3. Sprawdź alarm'
                  : '4. Sprawdź alarm',
              icon: Icons.campaign_outlined,
              children: [
                const Text(
                  'Uruchom krótką próbę dźwięku i wibracji.',
                  style: TextStyle(color: AppColors.muted),
                ),
                if (_controller.configured) ...[
                  const SizedBox(height: 10),
                  const Text(
                    'Ustawienia sprawdzone. Wypróbuj alarm poniżej.',
                    key: Key('notification-configured-status'),
                    style: TextStyle(color: AppColors.teal),
                  ),
                ],
                if (!canRunTest) ...[
                  const SizedBox(height: 10),
                  Text(
                    notifications != true
                        ? 'Najpierw włącz powiadomienia powyżej.'
                        : 'Włącz alarmy w ustawieniach powiadomień.',
                    style: const TextStyle(color: AppColors.muted),
                  ),
                  if (notifications == true)
                    TextButton(
                      key: const Key('notification-test-settings-button'),
                      onPressed: available
                          ? _controller.openChannelSettings
                          : null,
                      child: const Text('Otwórz ustawienia powiadomień'),
                    ),
                ],
                const SizedBox(height: 12),
                ActionButton(
                  key: const Key('notification-test-button'),
                  label: _controller.testSent
                      ? 'Powtórz próbę'
                      : 'Uruchom próbę alarmu',
                  icon: Icons.play_arrow_rounded,
                  onPressed: canRunTest && !busy ? _confirmTest : null,
                ),
                if (_controller.testSent) ...[
                  const SizedBox(height: 10),
                  const Text(
                    'Wysłano próbę. Sprawdź, czy słychać dźwięk i czuć wibracje.',
                    key: Key('notification-test-posted-status'),
                    style: TextStyle(color: AppColors.muted),
                  ),
                  TextButton(
                    key: const Key('cancel-notification-test-button'),
                    onPressed: busy ? null : _controller.cancelTest,
                    child: const Text('Zatrzymaj próbę'),
                  ),
                ],
                if (widget.onRemoteTest != null) ...[
                  const Divider(height: 24),
                  if (widget.remoteRegistrationPending?.call() == true)
                    const Text('Sprawdzamy połączenie z telefonem…'),
                  TextButton.icon(
                    key: const Key('remote-push-test-button'),
                    onPressed: !busy && widget.remoteTestEnabled?.call() == true
                        ? _confirmRemoteTest
                        : null,
                    icon: const Icon(Icons.cloud_done_outlined),
                    label: const Text('Sprawdź odbiór ze szkoły'),
                  ),
                  if (widget.remoteTestMessage?.call() case final message?)
                    Text(message, key: const Key('remote-push-test-status')),
                ],
              ],
            ),
            const SizedBox(height: 14),
            SurfaceCard(
              padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 4),
              child: Material(
                type: MaterialType.transparency,
                child: ExpansionTile(
                  key: const Key('notification-diagnostics-section'),
                  title: const Text('Pomoc i diagnostyka'),
                  subtitle: const Text('Dla osoby pomagającej w konfiguracji'),
                  tilePadding: EdgeInsets.zero,
                  childrenPadding: const EdgeInsets.only(bottom: 12),
                  children: [
                    _audioTestSection(canRunTest && available),
                    const Divider(height: 24),
                    _diagnosticDetails(settings, available),
                    if (widget.pushController != null &&
                        AppModeScope.isDemo(context))
                      PushDiagnosticsSection(
                        controller: widget.pushController!,
                        controlsEnabled: !busy,
                      ),
                  ],
                ),
              ),
            ),
            const SizedBox(height: 6),
            TextButton.icon(
              key: const Key('notification-refresh-button'),
              onPressed: busy ? null : _refreshSettings,
              icon: const Icon(Icons.refresh_rounded),
              label: const Text('Sprawdź ustawienia ponownie'),
            ),
          ],
        ),
      );
    },
  );

  Future<void> _confirmRemoteTest() async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Sprawdzić odbiór ze szkoły?'),
        content: const Text(
          'Próbny alarm trafi tylko na ten telefon. Może zadzwonić i zawibrować.',
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('Wróć'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, true),
            child: const Text('Wyślij próbę'),
          ),
        ],
      ),
    );
    if (confirmed == true && mounted) await widget.onRemoteTest!();
  }

  Widget _audioTestSection(bool canStart) {
    final snapshot = _audioController.snapshot;
    final status = snapshot?.status ?? AlarmAudioTestStatus.notRun;
    final mayBePlaying = status.isActive;
    final canRecord =
        snapshot?.startedAt != null &&
        !mayBePlaying &&
        !_audioController.statusUnavailable;
    final statusText = switch (status) {
      AlarmAudioTestStatus.notRun => null,
      AlarmAudioTestStatus.preparing => 'Przygotowujemy próbę…',
      AlarmAudioTestStatus.playing => 'Próba dźwięku trwa…',
      AlarmAudioTestStatus.completed => 'Próba zakończona.',
      AlarmAudioTestStatus.stopped => 'Próba zatrzymana.',
      AlarmAudioTestStatus.blocked => switch (snapshot?.stopReason) {
        'sound_disabled' =>
          'Włącz dźwięk aplikacji w ustawieniach powiadomień.',
        'notifications_disabled' ||
        'channel_disabled' => 'Najpierw włącz powiadomienia alarmowe.',
        'alarm_volume_zero' || 'alarm_stream_muted' =>
          'Zwiększ głośność alarmów w ustawieniach telefonu.',
        'dnd_blocked' => 'Bieżący tryb telefonu blokuje alarmy. Zezwól na alarmy w jego ustawieniach.',
        'activity_not_visible' =>
          'Zostań na ekranie aplikacji i powtórz próbę.',
        _ => 'Nie można rozpocząć próby. Sprawdź ustawienia powyżej.',
      },
      AlarmAudioTestStatus.failed =>
        'Nie udało się odtworzyć dźwięku. Skopiuj diagnostykę poniżej.',
      AlarmAudioTestStatus.unknown => 'Nie udało się odczytać wyniku próby.',
    };
    return Column(
      key: const Key('alarm-audio-test-section'),
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        const Text(
          'Nie słychać alarmu?',
          style: TextStyle(fontWeight: FontWeight.w700),
        ),
        const SizedBox(height: 6),
        const Text(
          'Sprawdź inny sposób odtwarzania. Ta próba sprawdza sam dźwięk.',
          style: TextStyle(color: AppColors.muted),
        ),
        const SizedBox(height: 8),
        OutlinedButton.icon(
          key: const Key('alarm-audio-test-button'),
          onPressed: canStart ? _confirmAudioTest : null,
          icon: const Icon(Icons.volume_up_outlined),
          label: const Text('Sprawdź sam dźwięk'),
        ),
        if (statusText != null) ...[
          const SizedBox(height: 8),
          Text(statusText, key: const Key('alarm-audio-test-status')),
        ],
        if (mayBePlaying || _audioController.busy)
          TextButton(
            key: const Key('stop-alarm-audio-test-button'),
            onPressed: _audioController.stop,
            child: const Text('Zatrzymaj dźwięk'),
          ),
        if (_audioController.error case final message?) ...[
          const SizedBox(height: 8),
          Text(message, key: const Key('alarm-audio-test-error')),
        ],
        if (canRecord) ...[
          const SizedBox(height: 8),
          const Text('Czy było słychać dźwięk?'),
          Wrap(
            spacing: 12,
            children: [
              ChoiceChip(
                key: const Key('alarm-audio-test-heard-yes'),
                label: const Text('Tak'),
                selected: _audioController.heard == true,
                onSelected: _audioController.busy
                    ? null
                    : (_) => _audioController.markHeard(true),
              ),
              ChoiceChip(
                key: const Key('alarm-audio-test-heard-no'),
                label: const Text('Nie'),
                selected: _audioController.heard == false,
                onSelected: _audioController.busy
                    ? null
                    : (_) => _audioController.markHeard(false),
              ),
            ],
          ),
        ],
      ],
    );
  }

  Widget _diagnosticDetails(NotificationSettings? settings, bool available) {
    final muted = _knownFlag(
      settings,
      'alarmStreamMuted',
      settings?.alarmStreamMuted,
    );
    final push = widget.pushController?.status;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        const Text(
          'Szczegóły techniczne pomagają ustalić, dlaczego alarm nie działa.',
          style: TextStyle(color: AppColors.muted),
        ),
        const SizedBox(height: 12),
        SetupStatusLine(
          key: const Key('notification-dnd-current-status'),
          label: 'Alarmy w bieżącym trybie telefonu',
          value: switch (settings?.dndAllowance) {
            AlarmAllowance.allowed => 'Dozwolone według odczytu',
            AlarmAllowance.blocked => 'Blokowane przez bieżący tryb',
            _ => 'Nie można potwierdzić',
          },
          enabled: switch (settings?.dndAllowance) {
            AlarmAllowance.allowed => true,
            AlarmAllowance.blocked => false,
            _ => null,
          },
        ),
        const SizedBox(height: 10),
        SetupStatusLine(
          label: 'Specjalny dostęp do ustawień DND',
          value: settings == null || !settings.isKnown('policyAccessGranted')
              ? 'Nieustalone'
              : settings.policyAccessGranted
              ? 'Przyznany'
              : 'Nieprzyznany — opcjonalny',
          enabled: _knownFlag(
            settings,
            'policyAccessGranted',
            settings?.policyAccessGranted,
          ),
        ),
        const SizedBox(height: 10),
        _diagnosticFlag(
          settings,
          'channelBypassesDnd',
          settings?.channelBypassesDnd,
          'Wyjątek DND zapisany w kanale',
        ),
        const SizedBox(height: 10),
        _diagnosticFlag(
          settings,
          'channelEnabled',
          settings?.channelEnabled,
          'Alarmy aplikacji',
        ),
        const SizedBox(height: 10),
        _diagnosticFlag(
          settings,
          'soundEnabled',
          settings?.soundEnabled,
          'Dźwięk powiadomień alarmowych',
        ),
        const SizedBox(height: 10),
        _diagnosticFlag(
          settings,
          'vibrationEnabled',
          settings?.vibrationEnabled,
          'Wibracje powiadomień alarmowych',
        ),
        const SizedBox(height: 10),
        SetupStatusLine(
          label: 'Wyciszenie strumienia alarmów',
          value: muted == null
              ? 'Nieustalone'
              : muted
              ? 'Wyciszony'
              : 'Niewyciszony',
          enabled: muted == null ? null : !muted,
        ),
        if (widget.pushController != null) ...[
          const SizedBox(height: 10),
          SetupStatusLine(
            label: 'Usługa odbioru w tle',
            value: _stateLabel(push?.foregroundServiceEnabled),
            enabled: push?.foregroundServiceEnabled,
          ),
          const SizedBox(height: 10),
          SetupStatusLine(
            label: 'Wyjątek optymalizacji baterii',
            value: _stateLabel(push?.batteryOptimizationIgnored),
            enabled: push?.batteryOptimizationIgnored,
          ),
        ],
        const SizedBox(height: 12),
        Text(
          _soundGuidance(settings),
          key: const Key('notification-sound-guidance'),
          style: const TextStyle(color: AppColors.muted),
        ),
        const SizedBox(height: 10),
        const Text(
          'Wyłączone „Nie przeszkadzać” teraz nie potwierdza działania w przyszłym trybie nocnym. '
          'Wyjątek kanału, dopuszczenie alarmów i dostęp do ustawień to osobne rzeczy.',
          style: TextStyle(color: AppColors.muted),
        ),
        const SizedBox(height: 10),
        const Text(
          'realme: sprawdź Nie przeszkadzać → Aplikacje lub ustawienia Alarmów szkolnych. '
          'Samsung: sprawdź Nie przeszkadzać w Powiadomieniach lub Trybach. '
          'Nie każdy telefon pokazuje ten przełącznik.',
          style: TextStyle(color: AppColors.muted),
        ),
        const SizedBox(height: 12),
        OutlinedButton(
          key: const Key('notification-channel-settings-button'),
          onPressed: available ? _controller.openChannelSettings : null,
          child: const Text(
            'Ustawienia powiadomień alarmowych',
            textAlign: TextAlign.center,
          ),
        ),
        const SizedBox(height: 12),
        const Text(
          'Dodatkowy dostęp pozwala aplikacji zarządzać częścią ustawień „Nie przeszkadzać”. '
          'AlarmSystem nie zmienia wyciszenia telefonu. Do próby nie trzeba go przyznawać.',
          style: TextStyle(color: AppColors.muted),
        ),
        TextButton(
          key: const Key('notification-policy-button'),
          onPressed: available ? _controller.openPolicySettings : null,
          child: const Text(
            'Przyznaj dodatkowy dostęp — opcjonalnie',
            textAlign: TextAlign.center,
          ),
        ),
        const Divider(height: 24),
        OutlinedButton.icon(
          key: const Key('notification-copy-diagnostics-button'),
          onPressed: available ? _copyDiagnostics : null,
          icon: const Icon(Icons.copy_outlined),
          label: const Text(
            'Odśwież i skopiuj diagnostykę',
            textAlign: TextAlign.center,
          ),
        ),
        const SizedBox(height: 8),
        const Text(
          'Kopia nie zawiera tokenów ani danych osób.',
          style: TextStyle(color: AppColors.muted),
        ),
      ],
    );
  }

  SetupStatusLine _diagnosticFlag(
    NotificationSettings? settings,
    String field,
    bool? value,
    String label,
  ) {
    final known = _knownFlag(settings, field, value);
    return SetupStatusLine(
      label: label,
      value: _stateLabel(known),
      enabled: known,
    );
  }

  String? _soundAttention(NotificationSettings? settings) {
    if (settings == null) return null;
    if (settings.dndAllowance == AlarmAllowance.blocked) {
      return 'Telefon wycisza teraz alarmy. Sprawdź ustawienia poniżej.';
    }
    if (_knownFlag(settings, 'alarmStreamMuted', settings.alarmStreamMuted) ==
        true) {
      return 'Dźwięk alarmów jest wyciszony.';
    }
    if (settings.alarmVolumePercent == 0) {
      return 'Zwiększ głośność alarmu w telefonie.';
    }
    return null;
  }

  ({String message, String label})? _signalRepair(
    NotificationSettings? settings,
  ) {
    if (settings == null || !settings.supported) return null;
    final soundDisabled =
        _knownFlag(settings, 'soundEnabled', settings.soundEnabled) == false;
    final vibrationDisabled =
        _knownFlag(settings, 'vibrationEnabled', settings.vibrationEnabled) ==
            false &&
        _knownFlag(settings, 'hasVibrator', settings.hasVibrator) == true;
    return switch ((soundDisabled, vibrationDisabled)) {
      (true, true) => (
        message: 'Telefon ma wyłączony dźwięk i wibracje alarmów.',
        label: 'Włącz dźwięk i wibracje',
      ),
      (true, false) => (
        message: 'Telefon ma wyłączony dźwięk alarmów.',
        label: 'Włącz dźwięk',
      ),
      (false, true) => (
        message: 'Telefon ma wyłączone wibracje alarmów.',
        label: 'Włącz wibracje',
      ),
      _ => null,
    };
  }

  String _soundGuidance(NotificationSettings? settings) {
    if (settings == null ||
        !settings.isKnown('soundUsage') ||
        settings.soundUsage == null) {
      return 'Nie można ustalić rodzaju dźwięku kanału ani właściwego suwaka głośności. '
          'Sprawdź ustawienia powiadomień i wykonaj próbę.';
    }
    if (settings.soundUsage == 4) return 'Dźwięk korzysta z głośności alarmów.';
    return 'Kanał ma zapisany inny rodzaj dźwięku. Głośność alarmów nie opisuje wtedy '
        'jego pełnej konfiguracji. Sprawdź ustawienia powiadomień i wykonaj próbę.';
  }

  bool? _knownFlag(NotificationSettings? settings, String field, bool? value) =>
      settings?.isKnown(field) == true ? value : null;

  String _stateLabel(bool? enabled) => enabled == null
      ? 'Nieustalone'
      : enabled
      ? 'Włączone'
      : 'Wyłączone';
}

class _SetupCard extends StatelessWidget {
  const _SetupCard({
    required this.title,
    required this.icon,
    required this.children,
  });
  final String title;
  final IconData icon;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) => SurfaceCard(
    padding: const EdgeInsets.all(16),
    child: Material(
      type: MaterialType.transparency,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Icon(icon, color: AppColors.teal, size: 24),
              const SizedBox(width: 10),
              Expanded(
                child: Text(
                  title,
                  style: Theme.of(context).textTheme.titleMedium,
                ),
              ),
            ],
          ),
          const SizedBox(height: 12),
          ...children,
        ],
      ),
    ),
  );
}
