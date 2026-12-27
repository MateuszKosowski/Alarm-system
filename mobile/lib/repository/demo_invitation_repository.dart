import '../model/join_code.dart';
import '../model/school_invitation.dart';
import '../model/school_role.dart';
import 'invitation_repository.dart';

/// Explicit fixtures only; no networking, token generation or persistence.
final class DemoInvitationRepository implements InvitationRepository {
  static const firstName = 'Anna';
  static const lastName = 'Nowak';
  static const studentCode = 'AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8';
  static const teacherCode = 'ICEiIyQlJicoKSorLC0uLzAxMjM0NTY3ODk6Ozw9Pj8';

  static const _invitations = {
    studentCode: SchoolInvitation(
      schoolName: 'Szkoła demonstracyjna',
      role: SchoolRole.student,
    ),
    teacherCode: SchoolInvitation(
      schoolName: 'Szkoła demonstracyjna',
      role: SchoolRole.teacher,
    ),
  };

  @override
  Future<SchoolInvitation?> findInvitation(JoinCode code) async =>
      _invitations[code.value];
}
