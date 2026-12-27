import 'package:flutter/material.dart';

import '../config/app_theme.dart';
import '../model/school_role.dart';
import '../repository/demo_invitation_repository.dart';

Future<String?> showDemoInvitationSheet(BuildContext context) =>
    showModalBottomSheet<String>(
      context: context,
      isScrollControlled: true,
      showDragHandle: true,
      useSafeArea: true,
      builder: (context) => SafeArea(
        top: false,
        child: SingleChildScrollView(
          padding: const EdgeInsets.fromLTRB(24, 0, 24, 24),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Text(
                'Szkoła demonstracyjna',
                style: Theme.of(context).textTheme.titleLarge,
              ),
              const SizedBox(height: 20),
              _DemoOption(
                key: const Key('demo-teacher-button'),
                icon: Icons.badge_outlined,
                title: SchoolRole.teacher.label,
                subtitle: 'Ogłoś i odwołaj alarm testowy.',
                onTap: () =>
                    Navigator.of(context)
                        .pop(DemoInvitationRepository.teacherCode),
              ),
              const SizedBox(height: 12),
              _DemoOption(
                key: const Key('demo-student-button'),
                icon: Icons.person_outline_rounded,
                title: SchoolRole.student.label,
                subtitle: 'Zobacz komunikat o alarmie.',
                onTap: () =>
                    Navigator.of(context)
                        .pop(DemoInvitationRepository.studentCode),
              ),
              const SizedBox(height: 18),
              const Text(
                'Symulacja nie wysyła powiadomień na inne telefony.',
                textAlign: TextAlign.center,
                style: TextStyle(color: AppColors.muted, fontSize: 13),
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
        padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 18),
        child: Row(
          children: [
            CircleAvatar(
              backgroundColor: AppColors.paleTeal,
              child: Icon(icon, color: AppColors.teal),
            ),
            const SizedBox(width: 14),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(title, style: Theme.of(context).textTheme.titleMedium),
                  const SizedBox(height: 4),
                  Text(
                    subtitle,
                    style: const TextStyle(
                      color: AppColors.muted,
                      fontSize: 13,
                    ),
                  ),
                ],
              ),
            ),
            const Icon(Icons.chevron_right_rounded, color: AppColors.teal),
          ],
        ),
      ),
    ),
  );
}
