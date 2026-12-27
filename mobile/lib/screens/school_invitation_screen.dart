import 'package:flutter/material.dart';

import '../config/app_theme.dart';
import '../model/school_invitation.dart';
import '../model/school_membership.dart';
import '../model/school_role.dart';
import '../repository/demo_invitation_repository.dart';
import '../service/person_name_validator.dart';
import '../widgets/onboarding_layout.dart';

class SchoolInvitationScreen extends StatefulWidget {
  const SchoolInvitationScreen({
    super.key,
    required this.invitation,
    required this.onBack,
    required this.onJoin,
    this.busy = false,
    this.error,
  });

  final SchoolInvitation invitation;
  final VoidCallback onBack;
  final ValueChanged<SchoolMembership> onJoin;
  final bool busy;
  final String? error;

  @override
  State<SchoolInvitationScreen> createState() => _SchoolInvitationScreenState();
}

class _SchoolInvitationScreenState extends State<SchoolInvitationScreen> {
  final _form = GlobalKey<FormState>();
  final _firstName = TextEditingController();
  final _lastName = TextEditingController();
  bool _confirmed = false;
  bool _initialized = false;

  bool get _teacher => widget.invitation.role == SchoolRole.teacher;
  bool get _canJoin =>
      !widget.busy &&
      (!_teacher ||
          (_confirmed &&
              PersonNameValidator.validate(_firstName.text) == null &&
              PersonNameValidator.validate(_lastName.text) == null));

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (_initialized) return;
    _initialized = true;
    if (_teacher && AppModeScope.isDemo(context)) {
      _firstName.text = DemoInvitationRepository.firstName;
      _lastName.text = DemoInvitationRepository.lastName;
    }
  }

  @override
  void dispose() {
    _firstName.dispose();
    _lastName.dispose();
    super.dispose();
  }

  void _join() {
    if (!_canJoin || !_form.currentState!.validate()) return;
    FocusScope.of(context).unfocus();
    widget.onJoin(
      SchoolMembership(
        schoolName: widget.invitation.schoolName,
        role: widget.invitation.role,
        firstName: _teacher
            ? PersonNameValidator.normalize(_firstName.text)
            : null,
        lastName: _teacher
            ? PersonNameValidator.normalize(_lastName.text)
            : null,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final demo = AppModeScope.isDemo(context);
    return OnboardingLayout(
      onBack: widget.busy ? null : widget.onBack,
      child: Form(
        key: _form,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            StepLabel(
              text: demo
                  ? 'Rola · ${widget.invitation.role.label}'
                  : 'Krok 2 · Twoje zaproszenie',
            ),
            const SizedBox(height: 12),
            Text(
              demo
                  ? widget.invitation.schoolName
                  : 'Sprawdź dane swojej szkoły',
              style: Theme.of(context).textTheme.headlineMedium,
            ),
            if (!demo) ...[
              const SizedBox(height: 24),
              SurfaceCard(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Container(
                      padding: const EdgeInsets.all(13),
                      decoration: BoxDecoration(
                        color: AppColors.paleTeal,
                        borderRadius: BorderRadius.circular(16),
                      ),
                      child: const Icon(
                        Icons.school_outlined,
                        color: AppColors.teal,
                        size: 30,
                      ),
                    ),
                    const SizedBox(height: 18),
                    Text(
                      widget.invitation.schoolName,
                      style: Theme.of(context).textTheme.titleLarge,
                    ),
                    const SizedBox(height: 12),
                    Wrap(
                      spacing: 8,
                      runSpacing: 8,
                      children: [
                        Chip(
                          avatar: Icon(
                            _teacher
                                ? Icons.badge_outlined
                                : Icons.person_outline_rounded,
                            size: 18,
                            color: AppColors.teal,
                          ),
                          label: Text(widget.invitation.role.label),
                          backgroundColor: AppColors.paleTeal,
                          side: BorderSide.none,
                        ),
                      ],
                    ),
                  ],
                ),
              ),
            ],
            if (_teacher) ...[
              const SizedBox(height: 28),
              Text(
                'Dane nauczyciela',
                style: Theme.of(context).textTheme.titleMedium,
              ),
              const SizedBox(height: 8),
              Text(
                demo
                    ? 'Wpisaliśmy przykładowe dane. Możesz je zostawić lub zmienić.'
                    : 'Podaj swoje imię i nazwisko w obecności administratora szkoły.',
                style: const TextStyle(color: AppColors.muted),
              ),
              const SizedBox(height: 18),
              TextFormField(
                key: const Key('first-name-field'),
                controller: _firstName,
                decoration: const InputDecoration(
                  labelText: 'Imię',
                  hintText: 'np. Anna Maria',
                ),
                keyboardType: TextInputType.name,
                textCapitalization: TextCapitalization.words,
                textInputAction: TextInputAction.next,
                autofillHints: demo ? null : const [AutofillHints.givenName],
                autocorrect: false,
                autovalidateMode: AutovalidateMode.onUserInteraction,
                validator: PersonNameValidator.validate,
                onChanged: (_) => setState(() {}),
              ),
              const SizedBox(height: 16),
              TextFormField(
                key: const Key('last-name-field'),
                controller: _lastName,
                decoration: const InputDecoration(
                  labelText: 'Nazwisko',
                  hintText: 'np. Nowak-Kowalska',
                ),
                keyboardType: TextInputType.name,
                textCapitalization: TextCapitalization.words,
                textInputAction: TextInputAction.done,
                autofillHints: demo ? null : const [AutofillHints.familyName],
                autocorrect: false,
                autovalidateMode: AutovalidateMode.onUserInteraction,
                validator: PersonNameValidator.validate,
                onChanged: (_) => setState(() {}),
                onFieldSubmitted: (_) => _join(),
              ),
              const SizedBox(height: 18),
              Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Checkbox(
                    key: const Key('teacher-confirmation-checkbox'),
                    value: _confirmed,
                    semanticLabel: 'Potwierdzam poprawność podanych danych',
                    onChanged: (value) =>
                        setState(() => _confirmed = value ?? false),
                  ),
                  Expanded(
                    child: Padding(
                      padding: const EdgeInsets.only(top: 10),
                      child: GestureDetector(
                        onTap: () => setState(() => _confirmed = !_confirmed),
                        child: const Text(
                          'Potwierdzam poprawność podanych danych.',
                        ),
                      ),
                    ),
                  ),
                ],
              ),
            ] else ...[
              const SizedBox(height: 22),
              const InfoMessage(
                message: 'Jako uczeń dołączasz bez podawania imienia, nazwiska i hasła.',
              ),
            ],
            if (widget.error != null) ...[
              const SizedBox(height: 20),
              InfoMessage(message: widget.error!, isError: true),
            ],
            const SizedBox(height: 24),
            FilledButton(
              key: const Key('join-school-button'),
              onPressed: _canJoin ? _join : null,
              child: Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  Flexible(
                    child: Text(
                      widget.busy
                          ? 'Dołączanie…'
                          : demo
                          ? 'Dołącz testowo'
                          : 'Dołącz do szkoły',
                      textAlign: TextAlign.center,
                    ),
                  ),
                  const SizedBox(width: 8),
                  const Icon(Icons.arrow_forward_rounded, size: 20),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}
