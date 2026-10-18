import '../model/join_code.dart';
import '../model/school_invitation.dart';

abstract interface class InvitationRepository {
  /// Null means this local demo cannot recognize the invitation.
  /// It does not indicate whether an actual server code is valid or expired.
  Future<SchoolInvitation?> findInvitation(JoinCode code);
}
