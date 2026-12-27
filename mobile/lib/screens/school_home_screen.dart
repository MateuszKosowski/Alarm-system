import 'package:flutter/material.dart';

import '../config/app_theme.dart';
import '../model/school_membership.dart';
import '../model/school_role.dart';
import '../repository/demo_invitation_repository.dart';
import '../widgets/onboarding_layout.dart';
import '../widgets/school_alarm_card.dart';
import '../widgets/school_identity_card.dart';

/// Both perspectives share one in-memory drill. Switching roles never changes
/// the saved membership or calls the phone's alarm and notification services.
class SchoolHomeScreen extends StatefulWidget {
  const SchoolHomeScreen({
    super.key,
    required this.membership,
    required this.onLeaveSchool,
    required this.onConfigureNotifications,
    this.notificationsConfigured = false,
    this.busy = false,
    this.error,
  });

  final SchoolMembership membership;
  final VoidCallback onLeaveSchool;
  final VoidCallback onConfigureNotifications;
  final bool notificationsConfigured;
  final bool busy;
  final String? error;

  @override
  State<SchoolHomeScreen> createState() => _SchoolHomeScreenState();
}

class _SchoolHomeScreenState extends State<SchoolHomeScreen> {
  late bool _teacherView = widget.membership.role == SchoolRole.teacher;
  SchoolAlarmCardState _status = SchoolAlarmCardState.idle;

  SchoolMembership get _teacher => widget.membership.role == SchoolRole.teacher
      ? widget.membership
      : SchoolMembership(
          schoolName: widget.membership.schoolName,
          role: SchoolRole.teacher,
          firstName: DemoInvitationRepository.firstName,
          lastName: DemoInvitationRepository.lastName,
        );

  @override
  Widget build(BuildContext context) {
    final active = _status == SchoolAlarmCardState.active;
    final cancelled = _status == SchoolAlarmCardState.cancelled;
    final teacher = _teacher;
    final identity = _teacherView
        ? teacher
        : SchoolMembership(
            schoolName: widget.membership.schoolName,
            role: SchoolRole.student,
          );
    return OnboardingLayout(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            'Twoja szkoła',
            style: Theme.of(context).textTheme.headlineMedium,
          ),
          if (widget.error != null) ...[
            const SizedBox(height: 18),
            InfoMessage(message: widget.error!, isError: true),
          ],
          if (widget.busy) ...[
            const SizedBox(height: 18),
            const LinearProgressIndicator(key: Key('school-home-progress')),
          ],
          const SizedBox(height: 18),
          SchoolIdentityCard(membership: identity),
          const SizedBox(height: 16),
          Semantics(
            liveRegion: true,
            child: SchoolAlarmCard(
              state: _status,
              title: active
                  ? 'Alarm testowy'
                  : cancelled
                  ? 'Alarm odwołany'
                  : 'Brak alarmu',
              message: active
                  ? 'To tylko próba. Zachowaj spokój.'
                  : cancelled
                  ? 'Próba zakończona.'
                  : null,
              reportedBy: active
                  ? '${teacher.firstName} ${teacher.lastName}'
                  : null,
              offline: false,
              actions: [
                if (!active && !cancelled) ...[
                  Text(
                    _teacherView
                        ? 'Uruchom cichą symulację i zobacz, co pojawi się na ekranie ucznia.'
                        : 'Zobacz, jak wygląda odbiór alarmu od nauczyciela. Symulacja jest cicha.',
                    style: const TextStyle(color: AppColors.muted),
                  ),
                  const SizedBox(height: 16),
                ],
                if (active && _teacherView)
                  OutlinedButton(
                    key: const Key('demo-cancel-alarm-button'),
                    onPressed: widget.busy
                        ? null
                        : () => setState(
                            () => _status = SchoolAlarmCardState.cancelled,
                          ),
                    child: const Text('Odwołaj alarm'),
                  )
                else
                  ActionButton(
                    key: const Key('demo-simulate-button'),
                    label: _teacherView
                        ? 'Symuluj alarm'
                        : active
                        ? 'Symuluj odbiór odwołania'
                        : 'Symuluj odbiór alarmu',
                    icon: active
                        ? Icons.check_rounded
                        : Icons.campaign_outlined,
                    onPressed: widget.busy
                        ? null
                        : () => setState(() {
                            _status = active
                                ? SchoolAlarmCardState.cancelled
                                : SchoolAlarmCardState.active;
                          }),
                  ),
                const SizedBox(height: 6),
                TextButton.icon(
                  key: const Key('demo-switch-view-button'),
                  icon: const Icon(Icons.swap_horiz_rounded),
                  label: Text(
                    _teacherView
                        ? 'Zobacz jako uczeń'
                        : 'Zobacz jako nauczyciel',
                    textAlign: TextAlign.center,
                  ),
                  onPressed: widget.busy
                      ? null
                      : () => setState(() => _teacherView = !_teacherView),
                ),
              ],
            ),
          ),
          const SizedBox(height: 18),
          SurfaceCard(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Text(
                  'Dźwięk i wibracje',
                  style: Theme.of(context).textTheme.titleMedium,
                ),
                const SizedBox(height: 8),
                Text(
                  widget.notificationsConfigured
                      ? 'Powiadomienia i dźwięk skonfigurowane'
                      : 'Powiadomienia nie są jeszcze skonfigurowane',
                  style: const TextStyle(color: AppColors.muted),
                ),
                const SizedBox(height: 8),
                const Text(
                  'Opcjonalną próbę dźwięku uruchomisz w ustawieniach.',
                ),
                const SizedBox(height: 16),
                ActionButton(
                  key: const Key('configure-notifications-button'),
                  label: 'Otwórz ustawienia',
                  icon: Icons.tune_rounded,
                  onPressed: widget.busy
                      ? null
                      : widget.onConfigureNotifications,
                ),
              ],
            ),
          ),
          const SizedBox(height: 20),
          OutlinedButton(
            key: const Key('leave-school-button'),
            onPressed: widget.busy ? null : widget.onLeaveSchool,
            child: const Text('Opuść szkołę', textAlign: TextAlign.center),
          ),
        ],
      ),
    );
  }
}
