import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/controller/onboarding_controller.dart';
import 'package:mobile/model/join_code.dart';
import 'package:mobile/model/school_invitation.dart';
import 'package:mobile/model/school_membership.dart';
import 'package:mobile/model/school_role.dart';
import 'package:mobile/repository/demo_invitation_repository.dart';
import 'package:mobile/repository/invitation_repository.dart';
import 'package:mobile/repository/membership_repository.dart';

const _student = SchoolMembership(
  schoolName: 'Szkoła demonstracyjna',
  role: SchoolRole.student,
);

class _Store implements MembershipRepository {
  SchoolMembership? membership;
  bool failLoad = false;
  bool failSave = false;
  bool failClear = false;
  int saves = 0;
  int clears = 0;
  Completer<void>? saveBarrier;
  Completer<void>? clearBarrier;
  Completer<void>? loadBarrier;

  @override
  Future<SchoolMembership?> load() async {
    await loadBarrier?.future;
    if (failLoad) throw StateError('Read failed');
    return membership;
  }

  @override
  Future<void> save(SchoolMembership value) async {
    saves++;
    await saveBarrier?.future;
    if (failSave) throw StateError('Write failed');
    membership = value;
  }

  @override
  Future<void> clear() async {
    clears++;
    await clearBarrier?.future;
    if (failClear) throw StateError('Remove failed');
    membership = null;
  }
}

class _DeferredInvitationRepository implements InvitationRepository {
  final result = Completer<SchoolInvitation?>();

  @override
  Future<SchoolInvitation?> findInvitation(JoinCode code) => result.future;
}

void main() {
  late _Store store;
  late OnboardingController controller;

  setUp(() {
    store = _Store();
    controller = OnboardingController(
      DemoInvitationRepository(),
      membershipRepository: store,
    );
  });

  tearDown(() => controller.dispose());

  Future<void> openStudentInvitation() async {
    await controller.restore();
    await controller.readCode(DemoInvitationRepository.studentCode);
    expect(controller.stage, OnboardingStage.invitation);
  }

  test(
    'restores a school as the home stage and does not reopen onboarding',
    () async {
      store.membership = _student;
      await controller.restore();
      expect(controller.initialized, isTrue);
      expect(controller.stage, OnboardingStage.joined);
      expect(controller.membership?.schoolName, _student.schoolName);
      controller.reset();
      await controller.readCode(DemoInvitationRepository.teacherCode);
      expect(controller.stage, OnboardingStage.joined);
      expect(store.membership, _student);
      expect(store.clears, 0);
    },
  );

  test('failed restoration blocks joining until a successful retry', () async {
    store.failLoad = true;
    await controller.restore();
    expect(controller.initialized, isFalse);
    expect(controller.error, isNotNull);
    await controller.readCode(DemoInvitationRepository.studentCode);
    expect(controller.invitation, isNull);
    store.failLoad = false;
    store.membership = _student;
    await controller.restore();
    expect(controller.initialized, isTrue);
    expect(controller.error, isNull);
    expect(controller.stage, OnboardingStage.joined);
  });

  test(
    'joining waits for storage and serializes repeated taps and resets',
    () async {
      await openStudentInvitation();
      store.saveBarrier = Completer<void>();
      final joining = controller.completePreview(_student);
      expect(controller.busy, isTrue);
      expect(controller.stage, OnboardingStage.invitation);
      controller.reset();
      await controller.completePreview(_student);
      await controller.readCode(DemoInvitationRepository.teacherCode);
      expect(store.saves, 1);
      expect(controller.stage, OnboardingStage.invitation);
      store.saveBarrier!.complete();
      await joining;
      expect(controller.stage, OnboardingStage.joined);
      expect(controller.busy, isFalse);
      expect(store.membership?.role, SchoolRole.student);
      expect(controller.invitation, isNull);
      expect(controller.pendingCode, isNull);
    },
  );

  test('failed save retains the invitation and permits a retry', () async {
    await openStudentInvitation();
    store.failSave = true;
    await controller.completePreview(_student);
    expect(controller.stage, OnboardingStage.invitation);
    expect(controller.membership, isNull);
    expect(controller.error, isNotNull);
    store.failSave = false;
    await controller.completePreview(_student);
    expect(controller.stage, OnboardingStage.joined);
    expect(controller.error, isNull);
  });

  test(
    'cannot save another school or role than the current invitation',
    () async {
      await openStudentInvitation();
      for (final invalid in [
        const SchoolMembership(
          schoolName: 'Inna szkoła',
          role: SchoolRole.student,
        ),
        const SchoolMembership(
          schoolName: 'Szkoła demonstracyjna',
          role: SchoolRole.teacher,
          firstName: 'Anna',
          lastName: 'Nowak',
        ),
      ]) {
        await controller.completePreview(invalid);
        expect(controller.stage, OnboardingStage.invitation);
        expect(controller.error, isNotNull);
        expect(store.saves, 0);
      }
    },
  );

  test('leaving waits for removal and clears the remembered school', () async {
    store.membership = _student;
    await controller.restore();
    store.clearBarrier = Completer<void>();
    final leaving = controller.leaveSchool();
    expect(controller.busy, isTrue);
    expect(controller.stage, OnboardingStage.joined);
    expect(await controller.leaveSchool(), isFalse);
    controller.reset();
    expect(store.clears, 1);
    store.clearBarrier!.complete();
    expect(await leaving, isTrue);
    expect(controller.stage, OnboardingStage.welcome);
    expect(controller.membership, isNull);
    expect(store.membership, isNull);
    expect(controller.initialized, isTrue);
    expect(controller.busy, isFalse);
  });

  test('failed removal keeps the school and allows a later leave', () async {
    store.membership = _student;
    await controller.restore();
    store.failClear = true;
    expect(await controller.leaveSchool(), isFalse);
    expect(controller.stage, OnboardingStage.joined);
    expect(controller.membership, isNotNull);
    expect(store.membership, isNotNull);
    expect(controller.error, isNotNull);
    store.failClear = false;
    expect(await controller.leaveSchool(), isTrue);
    expect(controller.error, isNull);
  });

  test(
    'reset cancels a stale invitation lookup without erasing saved data',
    () async {
      final invitations = _DeferredInvitationRepository();
      final other = OnboardingController(
        invitations,
        membershipRepository: store,
      );
      addTearDown(other.dispose);
      await other.restore();
      final lookup = other.readCode(DemoInvitationRepository.studentCode);
      other.reset();
      invitations.result.complete(
        const SchoolInvitation(
          schoolName: 'Szkoła demonstracyjna',
          role: SchoolRole.student,
        ),
      );
      await lookup;
      expect(other.stage, OnboardingStage.welcome);
      expect(other.invitation, isNull);
      expect(other.busy, isFalse);
      expect(store.clears, 0);
    },
  );

  test(
    'late restore completion after disposal cannot notify or restore UI',
    () async {
      store.membership = _student;
      store.loadBarrier = Completer<void>();
      final other = OnboardingController(
        DemoInvitationRepository(),
        membershipRepository: store,
      );
      var notifications = 0;
      other.addListener(() => notifications++);
      final restoring = other.restore();
      expect(notifications, 1);
      other.dispose();
      store.loadBarrier!.complete();
      await restoring;
      expect(notifications, 1);
      expect(other.initialized, isFalse);
    },
  );
}
