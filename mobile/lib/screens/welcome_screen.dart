import 'package:flutter/material.dart';

import '../config/app_theme.dart';
import '../widgets/onboarding_layout.dart';
import '../widgets/school_illustration.dart';

class WelcomeScreen extends StatelessWidget {
  const WelcomeScreen({
    super.key,
    required this.onScan,
    required this.onManual,
    required this.onDemo,
    required this.busy,
    this.error,
  });

  final VoidCallback onScan;
  final VoidCallback onManual;
  final VoidCallback onDemo;
  final bool busy;
  final String? error;

  @override
  Widget build(BuildContext context) {
    final demo = AppModeScope.isDemo(context);
    return OnboardingLayout(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (!demo || MediaQuery.sizeOf(context).height >= 640) ...[
            const SchoolIllustration(),
            const SizedBox(height: 28),
          ],
          if (!demo) ...[
            const StepLabel(text: 'Pierwsze uruchomienie'),
            const SizedBox(height: 10),
          ],
          Text(
            demo ? 'Alarm szkolny' : 'Dołącz do\nswojej szkoły',
            style: Theme.of(context).textTheme.headlineLarge,
          ),
          const SizedBox(height: 14),
          Text(
            demo
                ? 'Zobacz, jak nauczyciel ogłasza alarm i co widzi uczeń. '
                      'Do symulacji nie potrzebujesz kodu.'
                : 'Zeskanuj QR lub wpisz kod dołączenia.',
            style: const TextStyle(
              color: AppColors.muted,
              fontSize: 16,
              height: 1.55,
            ),
          ),
          if (!demo) ...[
            const SizedBox(height: 22),
            const _Feature(
              icon: Icons.person_outline_rounded,
              text: 'Bez zakładania konta',
            ),
          ],
          if (error != null) ...[
            const SizedBox(height: 22),
            InfoMessage(message: error!, isError: true),
          ],
          const SizedBox(height: 28),
          if (demo) ...[
            ActionButton(
              key: const Key('demo-invitations-button'),
              label: 'Wybierz rolę',
              icon: Icons.people_outline_rounded,
              onPressed: onDemo,
              busy: busy,
            ),
            const SizedBox(height: 12),
            OutlinedButton.icon(
              key: const Key('scan-qr-button'),
              onPressed: busy ? null : onScan,
              icon: const Icon(Icons.qr_code_scanner_rounded),
              label: const Text(
                'Zeskanuj kod QR demo',
                textAlign: TextAlign.center,
              ),
            ),
            TextButton(
              key: const Key('manual-code-button'),
              onPressed: busy ? null : onManual,
              child: const Text(
                'Wpisz kod ręcznie',
                textAlign: TextAlign.center,
              ),
            ),
          ] else ...[
            ActionButton(
              key: const Key('scan-qr-button'),
              label: 'Zeskanuj kod QR',
              icon: Icons.qr_code_scanner_rounded,
              onPressed: onScan,
              busy: busy,
            ),
            const SizedBox(height: 12),
            OutlinedButton(
              key: const Key('manual-code-button'),
              onPressed: busy ? null : onManual,
              child: const Text(
                'Wpisz kod ręcznie',
                textAlign: TextAlign.center,
              ),
            ),
            const SizedBox(height: 18),
            const Text(
              'Nie masz kodu? Poproś nauczyciela lub administratora.',
              textAlign: TextAlign.center,
              style: TextStyle(
                color: AppColors.muted,
                fontSize: 13,
                height: 1.5,
              ),
            ),
          ],
        ],
      ),
    );
  }
}

class _Feature extends StatelessWidget {
  const _Feature({required this.icon, required this.text});
  final IconData icon;
  final String text;

  @override
  Widget build(BuildContext context) => Row(
    mainAxisSize: MainAxisSize.min,
    children: [
      Icon(icon, size: 17, color: AppColors.teal),
      const SizedBox(width: 6),
      Flexible(
        child: Text(
          text,
          style: const TextStyle(fontSize: 12, color: AppColors.muted),
        ),
      ),
    ],
  );
}
