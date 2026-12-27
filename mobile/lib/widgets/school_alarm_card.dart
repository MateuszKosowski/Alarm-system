import 'package:flutter/material.dart';

import '../config/app_theme.dart';

enum SchoolAlarmCardState { active, cancelled, idle, unknown }

class SchoolAlarmCard extends StatelessWidget {
  const SchoolAlarmCard({
    super.key,
    required this.state,
    required this.title,
    required this.offline,
    this.refreshing,
    this.onRefresh,
    this.message,
    this.reportedBy,
    this.actions = const [],
  });

  final SchoolAlarmCardState state;
  final String title;
  final String? message;
  final String? reportedBy;
  final bool offline;

  /// Null for a local simulation, which never needs server refresh.
  final bool? refreshing;
  final VoidCallback? onRefresh;
  final List<Widget> actions;

  @override
  Widget build(BuildContext context) {
    final accent = switch (state) {
      SchoolAlarmCardState.active => const Color(0xFFBD343B),
      SchoolAlarmCardState.cancelled => const Color(0xFF148369),
      SchoolAlarmCardState.idle => AppColors.teal,
      SchoolAlarmCardState.unknown => AppColors.muted,
    };
    final icon = switch (state) {
      SchoolAlarmCardState.active => Icons.campaign_rounded,
      SchoolAlarmCardState.cancelled => Icons.check_rounded,
      SchoolAlarmCardState.idle => Icons.shield_outlined,
      SchoolAlarmCardState.unknown => Icons.help_outline_rounded,
    };
    return Container(
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(24),
        border: Border.all(color: AppColors.border),
        boxShadow: [
          BoxShadow(
            color: AppColors.ink.withValues(alpha: .08),
            blurRadius: 24,
            offset: const Offset(0, 8),
          ),
        ],
      ),
      child: ClipRRect(
        borderRadius: BorderRadius.circular(23),
        child: Stack(
          children: [
            Positioned(
              top: 0,
              bottom: 0,
              left: 0,
              width: 6,
              child: ColoredBox(color: accent),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(26, 24, 22, 12),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Row(
                    children: [
                      Container(
                        width: 54,
                        height: 54,
                        decoration: BoxDecoration(
                          color: accent,
                          shape: BoxShape.circle,
                        ),
                        child: Icon(icon, size: 32, color: Colors.white),
                      ),
                      const SizedBox(width: 16),
                      Expanded(
                        child: Text(
                          title,
                          key: const Key('school-alarm-status'),
                          style: Theme.of(context).textTheme.titleLarge,
                        ),
                      ),
                    ],
                  ),
                  if (message != null && message!.isNotEmpty) ...[
                    const SizedBox(height: 22),
                    Text(
                      message!,
                      style: const TextStyle(
                        fontSize: 20,
                        height: 1.4,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                  ],
                  if (reportedBy != null && reportedBy!.isNotEmpty) ...[
                    const SizedBox(height: 26),
                    Text.rich(
                      TextSpan(
                        children: [
                          const TextSpan(text: 'Zgłosił(a): '),
                          TextSpan(
                            text: reportedBy,
                            style: const TextStyle(fontWeight: FontWeight.w700),
                          ),
                        ],
                      ),
                      style: const TextStyle(fontSize: 15, height: 1.5),
                    ),
                  ],
                  if (offline) ...[
                    const SizedBox(height: 16),
                    const Text(
                      'Brak aktualnego połączenia. Wyświetlamy ostatni znany stan.',
                      style: TextStyle(color: AppColors.muted, fontSize: 12),
                    ),
                  ],
                  if (actions.isNotEmpty) ...[
                    const SizedBox(height: 22),
                    ...actions,
                  ],
                  const SizedBox(height: 12),
                  if (refreshing != null)
                    TextButton.icon(
                      key: const Key('refresh-school-button'),
                      onPressed: onRefresh,
                      icon: const Icon(Icons.refresh_rounded, size: 21),
                      label: Text(
                        refreshing == true ? 'Odświeżanie…' : 'Odśwież status',
                      ),
                      style: TextButton.styleFrom(
                        foregroundColor: AppColors.muted,
                      ),
                    ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}
