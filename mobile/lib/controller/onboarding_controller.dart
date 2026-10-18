import 'package:flutter/foundation.dart';

import '../model/join_code.dart';
import '../model/school_invitation.dart';
import '../model/school_membership.dart';
import '../repository/invitation_repository.dart';
import '../repository/membership_repository.dart';

enum OnboardingStage { welcome, invitation, pendingVerification, joined }

class OnboardingController extends ChangeNotifier {
  OnboardingController(
    this._repository, {
    MembershipRepository? membershipRepository,
  }) : _memberships = membershipRepository ?? MemoryMembershipRepository();

  final InvitationRepository _repository;
  final MembershipRepository _memberships;
  OnboardingStage stage = OnboardingStage.welcome;
  SchoolInvitation? invitation;
  SchoolMembership? membership;
  JoinCode? pendingCode;
  String? error;
  bool initialized = false;
  bool busy = false;
  bool _storageOperation = false;
  bool _disposed = false;
  int _request = 0;

  Future<void> restore() async {
    if (busy || _disposed || initialized) return;
    busy = true;
    _storageOperation = true;
    error = null;
    final request = ++_request;
    notifyListeners();
    try {
      final restored = await _memberships.load();
      if (_disposed || request != _request) return;
      membership = restored?.validated();
      initialized = true;
      stage = membership == null
          ? OnboardingStage.welcome
          : OnboardingStage.joined;
    } catch (_) {
      if (_disposed || request != _request) return;
      error = 'Nie udało się odczytać danych szkoły. Spróbuj ponownie.';
    } finally {
      if (!_disposed && request == _request) {
        busy = false;
        _storageOperation = false;
        notifyListeners();
      }
    }
  }

  Future<void> readCode(String raw) async {
    if (busy || _disposed || !initialized || stage == OnboardingStage.joined) {
      return;
    }
    error = null;
    final JoinCode code;
    try {
      code = JoinCode.parse(raw);
    } on FormatException {
      error = 'To nie wygląda na kod dołączenia. Użyj kodu QR lub pełnego kodu otrzymanego od szkoły.';
      notifyListeners();
      return;
    }

    busy = true;
    final request = ++_request;
    notifyListeners();
    try {
      final result = await _repository.findInvitation(code);
      if (_disposed || request != _request) return;
      invitation = result;
      pendingCode = result == null ? code : null;
      membership = null;
      stage = result == null
          ? OnboardingStage.pendingVerification
          : OnboardingStage.invitation;
    } catch (_) {
      if (_disposed || request != _request) return;
      error = 'Nie udało się odczytać zaproszenia. Spróbuj ponownie.';
    } finally {
      if (!_disposed && request == _request) {
        busy = false;
        notifyListeners();
      }
    }
  }

  Future<void> completePreview(SchoolMembership value) async {
    if (_disposed ||
        busy ||
        !initialized ||
        stage != OnboardingStage.invitation) {
      return;
    }
    busy = true;
    _storageOperation = true;
    error = null;
    final request = ++_request;
    notifyListeners();
    try {
      final validated = value.validated();
      if (validated.schoolName != invitation?.schoolName ||
          validated.role != invitation?.role) {
        throw const FormatException(
          'Membership does not match the invitation.',
        );
      }
      await _memberships.save(validated);
      if (_disposed || request != _request) return;
      membership = validated;
      invitation = null;
      pendingCode = null;
      stage = OnboardingStage.joined;
    } catch (_) {
      if (_disposed || request != _request) return;
      error = 'Nie udało się zapisać danych szkoły. Spróbuj ponownie.';
    } finally {
      if (!_disposed && request == _request) {
        busy = false;
        _storageOperation = false;
        notifyListeners();
      }
    }
  }

  Future<bool> leaveSchool() async {
    if (_disposed || busy || !initialized || stage != OnboardingStage.joined) {
      return false;
    }
    busy = true;
    _storageOperation = true;
    error = null;
    final request = ++_request;
    notifyListeners();
    try {
      await _memberships.clear();
      if (_disposed || request != _request) return false;
      _clearTransientState();
      return true;
    } catch (_) {
      if (_disposed || request != _request) return false;
      error = 'Nie udało się opuścić szkoły. Spróbuj ponownie.';
      return false;
    } finally {
      if (!_disposed && request == _request) {
        busy = false;
        _storageOperation = false;
        notifyListeners();
      }
    }
  }

  /// Navigates back before joining. Leaving a school requires leaveSchool().
  void reset() {
    if (_disposed || _storageOperation || stage == OnboardingStage.joined) {
      return;
    }
    ++_request;
    busy = false;
    _clearTransientState();
    notifyListeners();
  }

  void _clearTransientState() {
    invitation = null;
    membership = null;
    pendingCode = null;
    error = null;
    stage = OnboardingStage.welcome;
  }

  @override
  void dispose() {
    _disposed = true;
    ++_request;
    super.dispose();
  }
}
