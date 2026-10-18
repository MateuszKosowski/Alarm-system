import 'package:flutter/material.dart';

import '../config/app_theme.dart';

class SetupStatusLine extends StatelessWidget {
  const SetupStatusLine({
    super.key,
    required this.label,
    required this.value,
    required this.enabled,
  });

  final String label;
  final String value;
  final bool? enabled;

  @override
  Widget build(BuildContext context) => Row(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      Padding(
        padding: const EdgeInsets.only(top: 3),
        child: Icon(
          enabled == null
              ? Icons.more_horiz_rounded
              : enabled!
              ? Icons.check_circle_outline_rounded
              : Icons.radio_button_unchecked_rounded,
          color: enabled == true ? AppColors.teal : AppColors.muted,
          size: 20,
        ),
      ),
      const SizedBox(width: 10),
      Expanded(
        child: Text.rich(
          TextSpan(
            children: [
              TextSpan(text: '$label: '),
              TextSpan(
                text: value,
                style: const TextStyle(fontWeight: FontWeight.w700),
              ),
            ],
          ),
        ),
      ),
    ],
  );
}
