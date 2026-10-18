import 'package:flutter/material.dart';

import '../config/app_theme.dart';
import '../model/school_membership.dart';
import '../model/school_role.dart';
import '../widgets/onboarding_layout.dart';

class SchoolHomeScreen extends StatelessWidget {
  const SchoolHomeScreen({
    super.key,
    required this.membership,
    required this.onLeaveSchool,
    required this.onConfigureNotifications,
    this.notificationsConfigured = false,
    this.pushReceivingEnabled,
    this.busy = false,
    this.error,
  });

  final SchoolMembership membership;
  final VoidCallback onLeaveSchool;
  final VoidCallback onConfigureNotifications;
  final bool notificationsConfigured;
  final bool? pushReceivingEnabled;
  final bool busy;
  final String? error;

  @override
  Widget build(BuildContext context) => OnboardingLayout(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text('Twoja szkoła', style: Theme.of(context).textTheme.headlineMedium),
        if (error != null) ...[
          const SizedBox(height: 18),
          InfoMessage(message: error!, isError: true),
        ],
        if (busy) ...[
          const SizedBox(height: 18),
          const LinearProgressIndicator(key: Key('school-home-progress')),
        ],
        const SizedBox(height: 24),
        SurfaceCard(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const Icon(
                Icons.school_outlined,
                size: 38,
                color: AppColors.teal,
              ),
              const SizedBox(height: 16),
              Text(
                membership.schoolName,
                style: Theme.of(context).textTheme.titleLarge,
              ),
              const SizedBox(height: 12),
              Chip(
                label: Text(membership.role.label),
                backgroundColor: AppColors.paleTeal,
                side: BorderSide.none,
              ),
              if (membership.role == SchoolRole.teacher) ...[
                const Divider(),
                const Text(
                  'NAUCZYCIEL',
                  style: TextStyle(
                    color: AppColors.muted,
                    fontSize: 11,
                    fontWeight: FontWeight.w700,
                    letterSpacing: 1,
                  ),
                ),
                const SizedBox(height: 6),
                Text(
                  '${membership.firstName} ${membership.lastName}',
                  style: Theme.of(context).textTheme.titleMedium,
                ),
              ],
            ],
          ),
        ),
        const SizedBox(height: 18),
        SurfaceCard(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const Icon(
                Icons.cloud_off_outlined,
                size: 30,
                color: AppColors.muted,
              ),
              const SizedBox(height: 12),
              Text(
                'Połączenie ze szkołą nieaktywne',
                style: Theme.of(context).textTheme.titleMedium,
              ),
              const SizedBox(height: 8),
              const Text(
                'Odbieranie alarmów będzie dostępne po połączeniu z serwerem.',
                style: TextStyle(color: AppColors.muted),
              ),
            ],
          ),
        ),
        const SizedBox(height: 18),
        SurfaceCard(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Container(
                padding: const EdgeInsets.all(10),
                decoration: BoxDecoration(
                  color: notificationsConfigured
                      ? AppColors.paleTeal
                      : const Color(0xFFFFF3DC),
                  borderRadius: BorderRadius.circular(14),
                ),
                child: Icon(
                  notificationsConfigured
                      ? Icons.notifications_active_outlined
                      : Icons.notifications_none_rounded,
                  color: notificationsConfigured
                      ? AppColors.teal
                      : const Color(0xFF8C601A),
                  size: 25,
                ),
              ),
              const SizedBox(height: 14),
              Text(
                'Powiadomienia i uprawnienia',
                style: Theme.of(context).textTheme.titleMedium,
              ),
              const SizedBox(height: 8),
              Text(
                notificationsConfigured
                    ? 'Powiadomienia i dźwięk skonfigurowane'
                    : 'Powiadomienia nie są jeszcze skonfigurowane',
                style: const TextStyle(color: AppColors.muted),
              ),
              const SizedBox(height: 8),
              Text(switch (pushReceivingEnabled) {
                true => 'Usługa odbioru w tle jest włączona.',
                false => 'Odbiór w tle wymaga konfiguracji.',
                null => 'Sprawdź uprawnienia, pracę w tle i sygnał alarmu.',
              }, style: const TextStyle(color: AppColors.muted)),
              const SizedBox(height: 18),
              ActionButton(
                key: const Key('configure-notifications-button'),
                label: 'Otwórz ustawienia',
                icon: Icons.notifications_active_outlined,
                onPressed: busy ? null : onConfigureNotifications,
              ),
            ],
          ),
        ),
        const SizedBox(height: 24),
        OutlinedButton(
          key: const Key('leave-school-button'),
          onPressed: busy ? null : onLeaveSchool,
          child: const Text('Opuść szkołę', textAlign: TextAlign.center),
        ),
      ],
    ),
  );
}
