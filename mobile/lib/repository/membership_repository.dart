import '../model/school_membership.dart';

/// Stores local display details only. Server credentials belong elsewhere.
abstract interface class MembershipRepository {
  Future<SchoolMembership?> load();
  Future<void> save(SchoolMembership membership);
  Future<void> clear();
}

/// An isolated store for previews and tests that do not need persistence.
final class MemoryMembershipRepository implements MembershipRepository {
  MemoryMembershipRepository([SchoolMembership? membership])
    : _membership = membership?.validated();

  SchoolMembership? _membership;

  @override
  Future<SchoolMembership?> load() async => _membership;

  @override
  Future<void> save(SchoolMembership membership) async {
    _membership = membership.validated();
  }

  @override
  Future<void> clear() async {
    _membership = null;
  }
}
