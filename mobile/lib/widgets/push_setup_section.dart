import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../config/app_theme.dart';
import '../controller/push_connection_controller.dart';
import '../model/push_status.dart';
import 'onboarding_layout.dart';

/// Controls for the background receiver. The containing screen owns refreshes.
class PushSetupSection extends StatelessWidget {
  const PushSetupSection({
    super.key,
    required this.controller,
    this.controlsEnabled = true,
  });

  final PushConnectionController controller;
  final bool controlsEnabled;

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: controller,
    builder: (context, _) {
      final status = controller.status;
      final available =
          controlsEnabled && status?.supported == true && !controller.busy;
      final canConnect = available && status?.notificationsEnabled == true;

      return SurfaceCard(
        child: Material(
          type: MaterialType.transparency,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const Icon(Icons.lock_outline_rounded, color: AppColors.teal),
                  const SizedBox(width: 10),
                  Expanded(
                    child: Text(
                      '3. Odbieraj przy zablokowanym ekranie',
                      style: Theme.of(context).textTheme.titleMedium,
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 12),
              const Text(
                'Odbieraj alarmy także po zablokowaniu telefonu. '
                'Na ekranie powiadomień pojawi się informacja, że aplikacja działa.',
                style: TextStyle(color: AppColors.muted),
              ),
              const SizedBox(height: 12),
              Text(
                _registrationLabel(status, controller.operation),
                key: const Key('push-registration-status'),
                style: Theme.of(context).textTheme.titleMedium,
              ),
              if (status?.supported == true &&
                  status?.batteryOptimizationIgnored != true) ...[
                const SizedBox(height: 12),
                const Text(
                  'Pozwól aplikacji działać w tle, aby telefon nie usypiał odbioru.',
                  style: TextStyle(color: AppColors.muted),
                ),
                const SizedBox(height: 16),
                OutlinedButton(
                  key: const Key('push-battery-settings-button'),
                  onPressed: available ? controller.openBatterySettings : null,
                  child: const Text(
                    'Pozwól działać w tle',
                    textAlign: TextAlign.center,
                  ),
                ),
              ],
              if (status?.supported == true &&
                  status?.notificationsEnabled != true) ...[
                const SizedBox(height: 12),
                const Text(
                  'Najpierw włącz powiadomienia powyżej.',
                  style: TextStyle(color: AppColors.muted),
                ),
              ],
              if (controller.error != null) ...[
                const SizedBox(height: 14),
                InfoMessage(message: controller.error!, isError: true),
              ],
              const SizedBox(height: 16),
              if (status?.enabled == true) ...[
                if (status?.registered != true ||
                    status?.hasDeviceToken != true ||
                    status?.foregroundServiceEnabled != true) ...[
                  ActionButton(
                    key: const Key('push-reconnect-button'),
                    label:
                        controller.operation ==
                            PushConnectionOperation.connecting
                        ? 'Włączanie…'
                        : 'Spróbuj ponownie',
                    icon: Icons.refresh_rounded,
                    onPressed: canConnect ? controller.connect : null,
                  ),
                  const SizedBox(height: 10),
                ],
                TextButton(
                  key: const Key('push-disconnect-button'),
                  onPressed: available ? controller.disconnect : null,
                  child: const Text('Wyłącz odbieranie'),
                ),
              ] else if (status == null) ...[
                ActionButton(
                  key: const Key('push-reconnect-button'),
                  label: 'Spróbuj ponownie',
                  icon: Icons.refresh_rounded,
                  onPressed: controlsEnabled && !controller.busy
                      ? controller.refresh
                      : null,
                ),
              ] else
                ActionButton(
                  key: const Key('push-connect-button'),
                  label:
                      controller.operation == PushConnectionOperation.connecting
                      ? 'Włączanie…'
                      : 'Włącz odbieranie alarmów',
                  icon: Icons.notifications_active_outlined,
                  onPressed: canConnect ? controller.connect : null,
                ),
            ],
          ),
        ),
      );
    },
  );
}

/// Optional test information, separate from the required phone settings.
class PushDiagnosticsSection extends StatefulWidget {
  const PushDiagnosticsSection({
    super.key,
    required this.controller,
    this.controlsEnabled = true,
  });

  final PushConnectionController controller;
  final bool controlsEnabled;

  @override
  State<PushDiagnosticsSection> createState() => _PushDiagnosticsSectionState();
}

class _PushDiagnosticsSectionState extends State<PushDiagnosticsSection>
    with WidgetsBindingObserver {
  String? _revealedToken;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state != AppLifecycleState.resumed &&
        _revealedToken != null &&
        mounted) {
      // Refreshing settings is owned by the containing screen. This observer
      // only keeps the routing identifier hidden when the app loses focus.
      setState(() => _revealedToken = null);
    }
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    // Closing the settings must not stop the background receiver.
    super.dispose();
  }

  Future<void> _copyToken(String token) async {
    try {
      await Clipboard.setData(ClipboardData(text: token));
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('Token skopiowany. Wklej go w panelu Pushy.'),
        ),
      );
    } catch (_) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('Nie udało się skopiować tokenu. Spróbuj ponownie.'),
        ),
      );
    }
  }

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: widget.controller,
    builder: (context, _) {
      final controller = widget.controller;
      final status = controller.status;
      final available = widget.controlsEnabled && !controller.busy;
      final token = status?.hasDeviceToken == true ? status!.deviceToken : null;
      final revealed = token != null && token == _revealedToken;

      return SurfaceCard(
        child: Material(
          type: MaterialType.transparency,
          child: ExpansionTile(
            key: const Key('push-diagnostics-section'),
            tilePadding: EdgeInsets.zero,
            childrenPadding: const EdgeInsets.only(top: 12),
            title: const Text('Diagnostyka połączenia'),
            leading: const Icon(Icons.manage_search_outlined),
            onExpansionChanged: (expanded) {
              if (!expanded && _revealedToken != null) {
                setState(() => _revealedToken = null);
              }
            },
            children: [
              Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  const Text(
                    'Token telefonu do testu',
                    style: TextStyle(fontWeight: FontWeight.w700),
                  ),
                  const SizedBox(height: 10),
                  const Text(
                    'Ten identyfikator wskazuje odbiorcę w panelu Pushy. '
                    'Nie jest kluczem API ani hasłem do szkoły.',
                    style: TextStyle(color: AppColors.muted),
                  ),
                  const SizedBox(height: 12),
                  if (revealed)
                    SelectableText(token, key: const Key('push-device-token'))
                  else
                    Text(
                      token == null
                          ? 'Token pojawi się po rejestracji telefonu.'
                          : 'Token ukryty',
                      key: const Key('push-token-placeholder'),
                    ),
                  if (token != null) ...[
                    const SizedBox(height: 12),
                    TextButton.icon(
                      key: const Key('push-reveal-token-button'),
                      onPressed: available
                          ? () => setState(
                              () => _revealedToken = revealed ? null : token,
                            )
                          : null,
                      icon: Icon(
                        revealed
                            ? Icons.visibility_off_outlined
                            : Icons.visibility_outlined,
                      ),
                      label: Text(revealed ? 'Ukryj token' : 'Pokaż token'),
                    ),
                    if (revealed)
                      OutlinedButton.icon(
                        key: const Key('push-copy-token-button'),
                        onPressed: available ? () => _copyToken(token) : null,
                        icon: const Icon(Icons.copy_outlined),
                        label: const Text('Kopiuj token'),
                      ),
                  ],
                  const SizedBox(height: 20),
                  _StatusText(
                    label: 'Odebrano wiadomość',
                    value: _dateLabel(context, status?.lastReceivedAt),
                  ),
                  const SizedBox(height: 10),
                  _StatusText(
                    label: 'Powiadomienie przekazane Androidowi',
                    value: _dateLabel(
                      context,
                      status?.lastNotificationPostedAt,
                    ),
                  ),
                  if (status?.lastDeliveryResult != null) ...[
                    const SizedBox(height: 12),
                    Text(
                      _deliveryLabel(status!.lastDeliveryResult!),
                      key: const Key('push-last-delivery-result'),
                    ),
                  ],
                  const SizedBox(height: 12),
                  const Text(
                    'Rejestracja i uruchomiona usługa nie potwierdzają '
                    'dostarczenia alarmu. Wyślij próbę z panelu Pushy '
                    'także przy zablokowanym ekranie. Ten test nie łączy '
                    'urządzenia ze szkołą.',
                    style: TextStyle(color: AppColors.muted),
                  ),
                ],
              ),
            ],
          ),
        ),
      );
    },
  );
}

String _registrationLabel(
  PushStatus? status,
  PushConnectionOperation? operation,
) {
  if (operation == PushConnectionOperation.connecting) {
    return 'Włączanie…';
  }
  if (operation == PushConnectionOperation.disconnecting) {
    return 'Wyłączanie…';
  }
  if (operation == PushConnectionOperation.refreshing) return 'Sprawdzanie…';
  if (operation == PushConnectionOperation.batterySettings) {
    return 'Otwieranie ustawień…';
  }
  if (status == null) {
    return 'Wymaga sprawdzenia';
  }
  if (!status.supported) return 'Wymaga sprawdzenia';
  if (!status.enabled) return 'Odbieranie wyłączone';
  if (status.registered &&
      status.hasDeviceToken &&
      status.foregroundServiceEnabled &&
      status.notificationsEnabled) {
    return 'Odbieranie włączone';
  }
  return 'Wymaga sprawdzenia';
}

String _dateLabel(BuildContext context, DateTime? value) {
  if (value == null) return 'Brak zapisanej próby';
  final local = value.toLocal();
  final date = MaterialLocalizations.of(context).formatCompactDate(local);
  final time = [
    local.hour,
    local.minute,
    local.second,
  ].map((part) => part.toString().padLeft(2, '0')).join(':');
  return '$date, $time';
}

String _deliveryLabel(String value) => switch (value) {
  'displayed' => 'Powiadomienie przekazane systemowi.',
  'notifications_disabled' => 'Powiadomienia aplikacji są wyłączone.',
  'channel_disabled' => 'Kanał powiadomień alarmowych jest wyłączony.',
  'sound_blocked' => 'Ustawienia telefonu ograniczają sygnał alarmowy.',
  _ => 'Nie udało się wyświetlić powiadomienia.',
};

class _StatusText extends StatelessWidget {
  const _StatusText({required this.label, required this.value});

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) => Text.rich(
    TextSpan(
      children: [
        TextSpan(text: '$label: '),
        TextSpan(
          text: value,
          style: const TextStyle(fontWeight: FontWeight.w700),
        ),
      ],
    ),
  );
}
