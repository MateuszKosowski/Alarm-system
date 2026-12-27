import 'dart:async';

import 'package:flutter/material.dart';

import 'onboarding_layout.dart';

/// Returns true only after the waiting period and an explicit confirmation.
Future<bool> showLeaveSchoolDialog(BuildContext context) async =>
    await showDialog<bool>(
      context: context,
      builder: (_) => const LeaveSchoolDialog(),
    ) ??
    false;

class LeaveSchoolDialog extends StatefulWidget {
  const LeaveSchoolDialog({super.key});

  @override
  State<LeaveSchoolDialog> createState() => _LeaveSchoolDialogState();
}

class _LeaveSchoolDialogState extends State<LeaveSchoolDialog> {
  static const _wait = Duration(seconds: 5);

  late final Stopwatch _stopwatch;
  Timer? _timer;
  int _remainingSeconds = 5;

  bool get _canLeave => _stopwatch.elapsed >= _wait;

  @override
  void initState() {
    super.initState();
    // Flutter supplies a monotonic stopwatch that also follows widget-test time.
    _stopwatch = WidgetsBinding.instance.samplingClock.stopwatch();
    _stopwatch
      ..reset()
      ..start();
    _timer = Timer.periodic(const Duration(milliseconds: 100), (_) {
      final remainingMicroseconds = (_wait - _stopwatch.elapsed).inMicroseconds;
      final remainingSeconds = remainingMicroseconds <= 0
          ? 0
          : (remainingMicroseconds + 999999) ~/ 1000000;
      if (remainingSeconds != _remainingSeconds && mounted) {
        setState(() => _remainingSeconds = remainingSeconds);
      }
      if (_canLeave) _timer?.cancel();
    });
  }

  @override
  void dispose() {
    _timer?.cancel();
    _stopwatch.stop();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => AlertDialog(
    scrollable: true,
    title: const Text('Opuścić szkołę?'),
    content: Text(
      AppModeScope.isDemo(context)
          ? 'Usuniesz zapisane dane demonstracyjne i wrócisz do wyboru roli.'
          : 'Usuniesz tę szkołę z aplikacji. Aby dołączyć ponownie, '
                'potrzebny będzie kod QR lub kod dołączenia.',
    ),
    actions: [
      TextButton(
        key: const Key('cancel-leave-school-button'),
        onPressed: () => Navigator.of(context).pop(false),
        child: const Text('Zostań'),
      ),
      FilledButton(
        key: const Key('confirm-leave-school-button'),
        onPressed: _remainingSeconds == 0
            ? () {
                // Recheck the monotonic deadline at the actual tap.
                if (_canLeave) Navigator.of(context).pop(true);
              }
            : null,
        child: Text(
          _remainingSeconds > 0
              ? 'Opuść szkołę ($_remainingSeconds s)'
              : 'Opuść szkołę',
          textAlign: TextAlign.center,
        ),
      ),
    ],
  );
}
