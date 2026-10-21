import 'dart:async';

import 'package:flutter/material.dart';

import '../config/app_theme.dart';
import '../controller/notification_setup_controller.dart';
import '../controller/push_connection_controller.dart';
import '../model/notification_settings.dart';
import '../widgets/onboarding_layout.dart';
import '../widgets/push_setup_section.dart';
import '../widgets/setup_status_line.dart';

class NotificationSetupScreen extends StatefulWidget {
  const NotificationSetupScreen({
    super.key,
    required this.controller,
    this.pushController,
    this.onBack,
    this.onRemoteTest,
    this.remoteTestMessage,
    this.remoteTestEnabled,
    this.remoteRegistrationPending,
    this.remoteListenable,
  });

  final NotificationSetupController controller;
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

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) unawaited(_refreshSettings());
    });
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) unawaited(_refreshSettings());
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

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    unawaited(_controller.stopOnExit());
    super.dispose();
  }

  Future<void> _confirmTest() async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        scrollable: true,
        title: const Text('Uruchomić alarm testowy?'),
        content: const Text(
          'Test odtworzy dźwięk i uruchomi 3 mocne impulsy wibracji przez około 5 sekund. '
          'Może być słyszalny również przy wyciszonym dzwonku. '
          'Upewnij się, że możesz go teraz uruchomić.',
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(context).pop(false),
            child: const Text('Wróć'),
          ),
          FilledButton(
            key: const Key('confirm-notification-test-button'),
            onPressed: () => Navigator.of(context).pop(true),
            child: const Text('Uruchom test'),
          ),
        ],
      ),
    );
    if (confirmed == true && mounted) await _controller.runTest();
  }

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: Listenable.merge([
      _controller,
      if (widget.pushController != null) widget.pushController!,
      if (widget.remoteListenable != null) widget.remoteListenable!,
    ]),
    builder: (context, _) {
      final settings = _controller.settings;
      final busy = _controller.busy || widget.pushController?.busy == true;
      final available = settings?.supported == true && !busy;
      final ready = _controller.configured;

      return OnboardingLayout(
        onBack: widget.onBack ?? () => Navigator.of(context).maybePop(),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            const StepLabel(text: 'Konfiguracja telefonu'),
            const SizedBox(height: 12),
            Text(
              'Powiadomienia i uprawnienia',
              style: Theme.of(context).textTheme.headlineMedium,
            ),
            const SizedBox(height: 14),
            const Text(
              'Ustaw zgody, sygnalizację alarmów i odbiór w tle. '
              'Stan konfiguracji odczytujemy z ustawień Androida. '
              'Możesz też uruchomić test, aby sprawdzić sygnał na telefonie.',
              style: TextStyle(
                color: AppColors.muted,
                fontSize: 16,
                height: 1.55,
              ),
            ),
            if (_controller.error != null) ...[
              const SizedBox(height: 18),
              InfoMessage(message: _controller.error!, isError: true),
            ],
            if (settings != null && !settings.supported) ...[
              const SizedBox(height: 18),
              const InfoMessage(
                message: 'Ta konfiguracja wymaga Androida 8 lub nowszego.',
              ),
            ],
            if (ready) ...[
              const SizedBox(height: 18),
              const InfoMessage(
                key: Key('notification-configured-status'),
                message: 'Powiadomienia i dźwięk skonfigurowane',
              ),
            ],
            SizedBox(
              height: 24,
              child: busy
                  ? const Center(child: LinearProgressIndicator())
                  : null,
            ),
            _SetupCard(
              title: '1. Powiadomienia',
              icon: Icons.notifications_active_outlined,
              children: [
                SetupStatusLine(
                  label: 'Powiadomienia aplikacji',
                  value: _stateLabel(settings, settings?.notificationsEnabled),
                  enabled: settings?.notificationsEnabled,
                ),
                if (settings?.notificationsEnabled != true) ...[
                  const SizedBox(height: 12),
                  const Text(
                    'Pozwól aplikacji wyświetlać alarmy. Jeśli system nie może '
                    'zapytać ponownie, otworzą się ustawienia telefonu.',
                    style: TextStyle(color: AppColors.muted),
                  ),
                  const SizedBox(height: 16),
                  ActionButton(
                    key: const Key('notification-permission-button'),
                    label: 'Włącz powiadomienia',
                    onPressed: available ? _requestPermission : null,
                  ),
                ],
              ],
            ),
            const SizedBox(height: 18),
            _SetupCard(
              title: '2. Nie przeszkadzać',
              icon: Icons.do_not_disturb_on_outlined,
              children: [
                SetupStatusLine(
                  label: 'Dostęp do ustawień „Nie przeszkadzać”',
                  value: settings == null
                      ? 'Sprawdzanie…'
                      : settings.policyAccessGranted
                      ? 'Przyznany'
                      : 'Wymaga zgody',
                  enabled: settings?.policyAccessGranted,
                ),
                const SizedBox(height: 10),
                SetupStatusLine(
                  label: 'Omijanie „Nie przeszkadzać” dla alarmów',
                  value: _stateLabel(settings, settings?.channelBypassesDnd),
                  enabled: settings?.channelBypassesDnd,
                ),
                if (settings?.policyAccessGranted != true) ...[
                  const SizedBox(height: 12),
                  const Text(
                    'W ustawieniach wybierz AlarmSystem i zezwól na dostęp '
                    'do trybu „Nie przeszkadzać”. Potem wróć do aplikacji.',
                    style: TextStyle(color: AppColors.muted),
                  ),
                  const SizedBox(height: 16),
                  OutlinedButton(
                    key: const Key('notification-policy-button'),
                    onPressed: available
                        ? _controller.openPolicySettings
                        : null,
                    child: const Text(
                      'Przyznaj dostęp do „Nie przeszkadzać”',
                      textAlign: TextAlign.center,
                    ),
                  ),
                ] else if (settings?.channelBypassesDnd != true) ...[
                  const SizedBox(height: 12),
                  const Text(
                    'W ustawieniach „Nie przeszkadzać” znajdź „Aplikacje” '
                    'lub „Wyjątki” i zezwól na powiadomienia AlarmSystem. '
                    'Na części telefonów opcja „Pozwól na powiadomienia '
                    'w trybie Nie przeszkadzać” jest w ustawieniach „Alarmów szkolnych”. '
                    'Nazwy i dostępność opcji zależą od telefonu. '
                    'Po powrocie ponownie odczytamy stan z systemu.',
                    style: TextStyle(color: AppColors.muted),
                  ),
                ],
                if (settings?.policyAccessGranted == true) ...[
                  const SizedBox(height: 16),
                  OutlinedButton(
                    key: const Key('notification-dnd-exceptions-button'),
                    onPressed: available
                        ? _controller.openDndExceptionSettings
                        : null,
                    child: const Text(
                      'Otwórz wyjątki „Nie przeszkadzać”',
                      textAlign: TextAlign.center,
                    ),
                  ),
                  if (settings?.channelBypassesDnd != true) ...[
                    const SizedBox(height: 10),
                    OutlinedButton(
                      key: const Key('notification-bypass-settings-button'),
                      onPressed: available
                          ? _controller.openChannelSettings
                          : null,
                      child: const Text(
                        'Ustawienia „Alarmów szkolnych”',
                        textAlign: TextAlign.center,
                      ),
                    ),
                  ],
                ],
                if (settings?.dndBlocksAlarm == true) ...[
                  const SizedBox(height: 14),
                  const InfoMessage(
                    message:
                        'Obecny tryb „Nie przeszkadzać” może blokować '
                        'również alarmy. Zmień go w ustawieniach telefonu '
                        'przed uruchomieniem testu.',
                    isError: true,
                  ),
                ],
              ],
            ),
            const SizedBox(height: 18),
            if (widget.pushController != null) ...[
              PushSetupSection(
                controller: widget.pushController!,
                controlsEnabled: !_controller.busy,
              ),
              const SizedBox(height: 18),
            ],
            _SetupCard(
              title: widget.pushController == null
                  ? '3. Dźwięk i wibracje'
                  : '4. Dźwięk i wibracje',
              icon: Icons.volume_up_outlined,
              children: [
                SetupStatusLine(
                  label: 'Alarmy aplikacji',
                  value: _stateLabel(settings, settings?.channelEnabled),
                  enabled: settings?.channelEnabled,
                ),
                const SizedBox(height: 10),
                SetupStatusLine(
                  label: 'Dźwięk',
                  value: _stateLabel(settings, settings?.soundEnabled),
                  enabled: settings?.soundEnabled,
                ),
                const SizedBox(height: 10),
                SetupStatusLine(
                  label: 'Wibracje',
                  value: settings != null && !settings.hasVibrator
                      ? 'Telefon nie obsługuje wibracji'
                      : _stateLabel(settings, settings?.vibrationEnabled),
                  enabled: settings == null
                      ? null
                      : settings.hasVibrator && settings.vibrationEnabled,
                ),
                const SizedBox(height: 10),
                SetupStatusLine(
                  label: 'Głośność alarmów',
                  value: settings == null || settings.alarmVolumeMax == 0
                      ? 'Nieustalona'
                      : '${settings.alarmVolume} / ${settings.alarmVolumeMax}',
                  enabled: settings == null ? null : settings.alarmVolume > 0,
                ),
                const SizedBox(height: 12),
                const Text(
                  'Dźwięk korzysta z głośności alarmów. Wibracje alarmowe '
                  'proszą o najwyższą dostępną siłę; odczuwalna moc zależy '
                  'od telefonu i jego ustawień.',
                  style: TextStyle(color: AppColors.muted),
                ),
                const SizedBox(height: 16),
                OutlinedButton(
                  key: const Key('notification-channel-settings-button'),
                  onPressed: available ? _controller.openChannelSettings : null,
                  child: const Text(
                    'Ustaw dźwięk i wibracje alarmów',
                    textAlign: TextAlign.center,
                  ),
                ),
                const SizedBox(height: 10),
                OutlinedButton(
                  key: const Key('notification-sound-settings-button'),
                  onPressed: available ? _controller.openSoundSettings : null,
                  child: const Text(
                    'Ustaw głośność alarmów',
                    textAlign: TextAlign.center,
                  ),
                ),
                if (settings?.ringerSilent == true) ...[
                  const SizedBox(height: 14),
                  const InfoMessage(
                    message:
                        'Dzwonek telefonu jest wyciszony. Test korzysta '
                        'z wibracji alarmowych — sprawdź ich działanie '
                        'również w tym trybie. Ustawienia telefonu '
                        'i „Nie przeszkadzać” nadal mogą ograniczać sygnał.',
                  ),
                ],
              ],
            ),
            const SizedBox(height: 18),
            _SetupCard(
              title: widget.pushController == null
                  ? '4. Alarm testowy'
                  : '5. Alarm testowy',
              icon: Icons.campaign_outlined,
              children: [
                const Text(
                  'Opcjonalny test uruchomi powiadomienie, dźwięk i 3 impulsy '
                  'wibracji przez około 5 sekund. Sprawdź go także po wyciszeniu '
                  'dzwonka. Możesz zatrzymać próbę przyciskiem poniżej.',
                  style: TextStyle(color: AppColors.muted),
                ),
                const SizedBox(height: 10),
                const Text(
                  'Po schowaniu banera powiadomienie zostanie w rozwijanej '
                  'liście, aż je otworzysz lub usuniesz.',
                  style: TextStyle(color: AppColors.muted),
                ),
                if (!ready) ...[
                  const SizedBox(height: 12),
                  const Text(
                    'Przed testem włącz wymagane zgody, dźwięk i wibracje '
                    'oraz ustaw głośność alarmów powyżej zera.',
                    style: TextStyle(color: AppColors.muted),
                  ),
                ],
                const SizedBox(height: 16),
                ActionButton(
                  key: const Key('notification-test-button'),
                  label: _controller.testSent
                      ? 'Powtórz alarm testowy'
                      : 'Uruchom alarm testowy',
                  icon: Icons.play_arrow_rounded,
                  onPressed: ready && !busy ? _confirmTest : null,
                ),
                if (_controller.testSent) ...[
                  const SizedBox(height: 10),
                  OutlinedButton(
                    key: const Key('cancel-notification-test-button'),
                    onPressed: _controller.busy ? null : _controller.cancelTest,
                    child: const Text(
                      'Zatrzymaj i usuń test',
                      textAlign: TextAlign.center,
                    ),
                  ),
                ],
              ],
            ),
            const SizedBox(height: 18),
            const InfoMessage(
              message:
                  'Ten test sprawdza sygnalizację na telefonie. '
                  'Nie potwierdza odbierania alarmów z serwera ani działania '
                  'przy zamkniętej aplikacji. Ograniczenia systemowe i '
                  'ustawienia telefonu nadal mają znaczenie.',
            ),
            if (widget.onRemoteTest != null) ...[
              const SizedBox(height: 18),
              _SetupCard(
                title: '6. Test połączenia z serwerem',
                icon: Icons.cloud_done_outlined,
                children: [
                  if (widget.remoteRegistrationPending?.call() == true) ...[
                    const Text('Sprawdzamy odbiór powiadomień…'),
                    const SizedBox(height: 12),
                  ],
                  const Text(
                    'Ta próba dotyczy wyłącznie tego telefonu. Serwer wyśle powiadomienie przez Pushy, również przy zablokowanym ekranie.',
                  ),
                  const SizedBox(height: 16),
                  ActionButton(
                    key: const Key('remote-push-test-button'),
                    label: 'Wyślij próbę na ten telefon',
                    onPressed: !busy && widget.remoteTestEnabled?.call() == true
                        ? () async {
                            final approved = await showDialog<bool>(
                              context: context,
                              builder: (context) => AlertDialog(
                                title: const Text(
                                  'Wysłać próbę na ten telefon?',
                                ),
                                content: const Text(
                                  'Powiadomienie uruchomi dźwięk i wibracje. Możesz po wysłaniu zablokować ekran, aby sprawdzić odbiór w tle.',
                                ),
                                actions: [
                                  TextButton(
                                    onPressed: () =>
                                        Navigator.pop(context, false),
                                    child: const Text('Wróć'),
                                  ),
                                  FilledButton(
                                    onPressed: () =>
                                        Navigator.pop(context, true),
                                    child: const Text('Wyślij próbę'),
                                  ),
                                ],
                              ),
                            );
                            if (approved == true && mounted) {
                              await widget.onRemoteTest!();
                            }
                          }
                        : null,
                  ),
                  if (widget.remoteTestMessage?.call() != null) ...[
                    const SizedBox(height: 12),
                    Text(
                      widget.remoteTestMessage!.call()!,
                      key: const Key('remote-push-test-status'),
                    ),
                  ],
                ],
              ),
            ],
            if (widget.pushController != null &&
                AppModeScope.isDemo(context)) ...[
              const SizedBox(height: 18),
              PushDiagnosticsSection(
                controller: widget.pushController!,
                controlsEnabled: !_controller.busy,
              ),
            ],
            const SizedBox(height: 18),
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

  String _stateLabel(NotificationSettings? settings, bool? enabled) {
    if (settings == null || enabled == null) return 'Sprawdzanie…';
    return enabled ? 'Włączone' : 'Wyłączone';
  }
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
    child: Material(
      type: MaterialType.transparency,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Icon(icon, color: AppColors.teal, size: 30),
          const SizedBox(height: 12),
          Text(title, style: Theme.of(context).textTheme.titleMedium),
          const SizedBox(height: 18),
          ...children,
        ],
      ),
    ),
  );
}
