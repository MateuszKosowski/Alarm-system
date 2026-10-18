import 'package:flutter/material.dart';

import '../config/app_theme.dart';
import '../widgets/onboarding_layout.dart';

class PendingVerificationScreen extends StatelessWidget {
  const PendingVerificationScreen({
    super.key,
    required this.onStartOver,
    required this.onScanAgain,
    required this.onDemo,
    required this.busy,
    this.error,
  });

  final VoidCallback onStartOver;
  final VoidCallback onScanAgain;
  final VoidCallback onDemo;
  final bool busy;
  final String? error;

  @override
  Widget build(BuildContext context) => OnboardingLayout(
    onBack: onStartOver,
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Align(
          alignment: Alignment.centerLeft,
          child: Container(
            padding: const EdgeInsets.all(20),
            decoration: BoxDecoration(
              color: AppColors.paleTeal,
              borderRadius: BorderRadius.circular(24),
            ),
            child: const Icon(
              Icons.qr_code_2_rounded,
              size: 48,
              color: AppColors.teal,
            ),
          ),
        ),
        const SizedBox(height: 24),
        const StepLabel(text: 'Kod odczytany'),
        const SizedBox(height: 12),
        Text(
          'Zaproszenie wymaga\nweryfikacji',
          style: Theme.of(context).textTheme.headlineMedium,
        ),
        const SizedBox(height: 16),
        const Text(
          'Ten kod ma oczekiwany format. Szkołę, rolę i ważność zaproszenia trzeba jeszcze potwierdzić w systemie szkoły.',
          style: TextStyle(color: AppColors.muted, fontSize: 16, height: 1.55),
        ),
        const SizedBox(height: 24),
        const InfoMessage(
          message: 'W trybie testowym nie ma połączenia ze szkołą. Urządzenie nie zostało do niej przypisane i nie odbiera alarmów.',
        ),
        if (error != null) ...[
          const SizedBox(height: 16),
          InfoMessage(message: error!, isError: true),
        ],
        const SizedBox(height: 28),
        ActionButton(
          label: 'Zeskanuj inny kod',
          icon: Icons.qr_code_scanner_rounded,
          onPressed: onScanAgain,
          busy: busy,
        ),
        const SizedBox(height: 12),
        OutlinedButton(
          key: const Key('start-over-button'),
          onPressed: busy ? null : onStartOver,
          child: const Text('Wróć na początek', textAlign: TextAlign.center),
        ),
        const SizedBox(height: 10),
        TextButton(
          key: const Key('demo-invitations-button'),
          onPressed: busy ? null : onDemo,
          child: const Text(
            'Wypróbuj przykładowe zaproszenie',
            textAlign: TextAlign.center,
          ),
        ),
      ],
    ),
  );
}
