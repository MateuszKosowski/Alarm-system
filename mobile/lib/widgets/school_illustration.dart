import 'package:flutter/material.dart';

import '../config/app_theme.dart';

class SchoolIllustration extends StatelessWidget {
  const SchoolIllustration({super.key});

  @override
  Widget build(BuildContext context) => ExcludeSemantics(
    child: Container(
      height: 190,
      decoration: BoxDecoration(
        borderRadius: BorderRadius.circular(28),
        gradient: const LinearGradient(
          colors: [Color(0xFFE5F4F1), Color(0xFFF1F7FC)],
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
        ),
      ),
      child: Stack(
        alignment: Alignment.center,
        children: [
          Positioned(
            left: 22,
            top: 22,
            child: _dot(10, AppColors.teal.withValues(alpha: .2)),
          ),
          Positioned(
            right: 36,
            bottom: 28,
            child: _dot(14, const Color(0xFFD6E7F0)),
          ),
          Positioned(
            right: 40,
            top: 35,
            child: _dot(6, AppColors.teal.withValues(alpha: .35)),
          ),
          Transform.rotate(
            angle: -.08,
            child: Container(
              width: 122,
              height: 132,
              decoration: BoxDecoration(
                color: Colors.white,
                borderRadius: BorderRadius.circular(24),
                border: Border.all(color: AppColors.border),
                boxShadow: [
                  BoxShadow(
                    color: AppColors.teal.withValues(alpha: .09),
                    blurRadius: 24,
                    offset: const Offset(0, 12),
                  ),
                ],
              ),
              child: const Icon(
                Icons.school_outlined,
                size: 72,
                color: AppColors.teal,
              ),
            ),
          ),
          Positioned(
            right: 54,
            bottom: 22,
            child: Transform.rotate(
              angle: .12,
              child: Container(
                padding: const EdgeInsets.all(12),
                decoration: BoxDecoration(
                  color: AppColors.ink,
                  borderRadius: BorderRadius.circular(20),
                  border: Border.all(color: Colors.white, width: 4),
                ),
                child: const Icon(
                  Icons.qr_code_2_rounded,
                  size: 32,
                  color: Colors.white,
                ),
              ),
            ),
          ),
        ],
      ),
    ),
  );

  Widget _dot(double size, Color color) => Container(
    width: size,
    height: size,
    decoration: BoxDecoration(color: color, shape: BoxShape.circle),
  );
}
