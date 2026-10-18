import 'package:flutter/material.dart';

import '../widgets/onboarding_layout.dart';

class RestoringMembershipScreen extends StatelessWidget {
  const RestoringMembershipScreen({
    super.key,
    required this.busy,
    required this.error,
    required this.onRetry,
  });

  final bool busy;
  final String? error;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) => OnboardingLayout(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text('Twoja szkoła', style: Theme.of(context).textTheme.headlineMedium),
        const SizedBox(height: 24),
        if (busy || error == null) ...[
          const Center(child: CircularProgressIndicator()),
          const SizedBox(height: 16),
          const Text('Wczytywanie danych…', textAlign: TextAlign.center),
        ] else ...[
          InfoMessage(message: error!, isError: true),
          const SizedBox(height: 20),
          ActionButton(
            key: const Key('retry-membership-button'),
            label: 'Spróbuj ponownie',
            onPressed: onRetry,
          ),
        ],
      ],
    ),
  );
}
