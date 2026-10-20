import 'school_role.dart';

final class SchoolInvitation {
  const SchoolInvitation({
    required this.schoolName,
    required this.role,
    this.schoolId,
    this.expiresAt,
  });

  final String schoolName;
  final SchoolRole role;
  final String? schoolId;
  final DateTime? expiresAt;
}
