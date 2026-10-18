import 'package:flutter/material.dart';

import '../config/app_theme.dart';
import '../repository/demo_invitation_repository.dart';

Future<String?> showDemoInvitationSheet(
  BuildContext context,
) => showModalBottomSheet<String>(
  context: context,
  isScrollControlled: true,
  showDragHandle: true,
  useSafeArea: true,
  builder: (context) => FractionallySizedBox(
    heightFactor: .85,
    child: SingleChildScrollView(
      padding: const EdgeInsets.fromLTRB(24, 0, 24, 32),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            'Przykładowe zaproszenia',
            style: Theme.of(context).textTheme.titleLarge,
          ),
          const SizedBox(height: 12),
          const Text(
            'Zobacz, jak wygląda dołączenie do fikcyjnej szkoły. W prawdziwym zaproszeniu rolę nadaje szkoła.',
            style: TextStyle(color: AppColors.muted),
          ),
          const SizedBox(height: 22),
          _DemoOption(
            key: const Key('demo-student-button'),
            icon: Icons.person_outline_rounded,
            title: 'Zaproszenie ucznia',
            subtitle: 'Bez danych osobowych',
            onTap: () =>
                Navigator.of(context).pop(DemoInvitationRepository.studentCode),
          ),
          const SizedBox(height: 12),
          _DemoOption(
            key: const Key('demo-teacher-button'),
            icon: Icons.badge_outlined,
            title: 'Zaproszenie nauczyciela',
            subtitle: 'Imię, nazwisko i potwierdzenie danych',
            onTap: () =>
                Navigator.of(context).pop(DemoInvitationRepository.teacherCode),
          ),
          const SizedBox(height: 22),
          const Text(
            'Ta próba nie łączy się ze szkołą ani nie uruchamia powiadomień.',
            textAlign: TextAlign.center,
            style: TextStyle(color: AppColors.muted, fontSize: 12),
          ),
        ],
      ),
    ),
  ),
);

class _DemoOption extends StatelessWidget {
  const _DemoOption({
    super.key,
    required this.icon,
    required this.title,
    required this.subtitle,
    required this.onTap,
  });

  final IconData icon;
  final String title;
  final String subtitle;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => Material(
    color: Colors.white,
    shape: RoundedRectangleBorder(
      borderRadius: BorderRadius.circular(18),
      side: const BorderSide(color: AppColors.border),
    ),
    clipBehavior: Clip.antiAlias,
    child: InkWell(
      onTap: onTap,
      child: Padding(
        padding: const EdgeInsets.all(18),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Icon(icon, size: 27, color: AppColors.teal),
            const SizedBox(height: 12),
            Text(title, style: Theme.of(context).textTheme.titleMedium),
            const SizedBox(height: 5),
            Text(
              subtitle,
              style: const TextStyle(color: AppColors.muted, fontSize: 13),
            ),
          ],
        ),
      ),
    ),
  );
}
