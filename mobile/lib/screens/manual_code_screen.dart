import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../config/app_theme.dart';
import '../model/join_code.dart';
import '../widgets/onboarding_layout.dart';

class ManualCodeScreen extends StatefulWidget {
  const ManualCodeScreen({super.key});

  @override
  State<ManualCodeScreen> createState() => _ManualCodeScreenState();
}

class _ManualCodeScreenState extends State<ManualCodeScreen> {
  final _form = GlobalKey<FormState>();
  final _code = TextEditingController();

  @override
  void dispose() {
    _code.dispose();
    super.dispose();
  }

  void _submit() {
    if (_form.currentState!.validate()) {
      FocusScope.of(context).unfocus();
      Navigator.of(context).pop(JoinCode.parse(_code.text).value);
    }
  }

  @override
  Widget build(BuildContext context) {
    final demo = AppModeScope.isDemo(context);
    return OnboardingLayout(
      onBack: () => Navigator.of(context).pop(),
      child: Form(
        key: _form,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            const StepLabel(text: 'Krok 1 · Kod dołączenia'),
            const SizedBox(height: 12),
            Text(
              demo ? 'Wpisz kod demo' : 'Wpisz kod\nod swojej szkoły',
              style: Theme.of(context).textTheme.headlineMedium,
            ),
            const SizedBox(height: 14),
            Text(
              demo
                  ? 'Wklej przykładowy kod ucznia lub nauczyciela z repozytorium projektu.'
                  : 'Możesz wkleić kod przekazany przez nauczyciela lub administratora.',
              style: const TextStyle(
                color: AppColors.muted,
                fontSize: 16,
                height: 1.55,
              ),
            ),
            const SizedBox(height: 28),
            TextFormField(
              key: const Key('join-code-field'),
              controller: _code,
              autocorrect: false,
              enableSuggestions: false,
              smartDashesType: SmartDashesType.disabled,
              smartQuotesType: SmartQuotesType.disabled,
              textInputAction: TextInputAction.done,
              inputFormatters: [LengthLimitingTextInputFormatter(256)],
              decoration: const InputDecoration(
                labelText: 'Kod dołączenia',
                hintText: 'Wklej pełny kod',
                helperText: 'Kod rozróżnia małe i wielkie litery.',
              ),
              autovalidateMode: AutovalidateMode.onUserInteraction,
              validator: (value) {
                try {
                  JoinCode.parse(value ?? '');
                  return null;
                } on FormatException {
                  return demo
                      ? 'Wpisz pełny kod demo.'
                      : 'Wpisz poprawny, pełny kod otrzymany od szkoły.';
                }
              },
              onFieldSubmitted: (_) => _submit(),
            ),
            const SizedBox(height: 24),
            ActionButton(
              key: const Key('verify-code-button'),
              label: 'Sprawdź kod',
              icon: Icons.arrow_forward_rounded,
              onPressed: _submit,
            ),
            if (demo) ...[
              const SizedBox(height: 24),
              const InfoMessage(
                message:
                    'Nie masz kodu? Wróć na ekran startowy i wybierz rolę.',
              ),
            ],
          ],
        ),
      ),
    );
  }
}
