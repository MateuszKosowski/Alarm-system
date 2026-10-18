import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/model/join_code.dart';
import 'package:mobile/model/school_role.dart';
import 'package:mobile/repository/demo_invitation_repository.dart';

void main() {
  group('JoinCode', () {
    test('accepts an opaque code and trims only outside whitespace', () {
      final code = JoinCode.parse(
        ' \n${DemoInvitationRepository.studentCode}\t ',
      );
      expect(code.value, DemoInvitationRepository.studentCode);
    });

    test('rejects links, structured data and wrong code shapes', () {
      for (final raw in [
        '',
        '123456',
        'A' * 42,
        'A' * 44,
        '${'A' * 42}=',
        '${'A' * 42}+',
        '${'A' * 42}/',
        '${'A' * 20} ${'A' * 22}',
        '${'A' * 20}\n${'A' * 22}',
        '${'A' * 42}ą',
        'https://example.org/${DemoInvitationRepository.studentCode}',
        '{"schoolId":"school","role":"TEACHER"}',
      ]) {
        expect(() => JoinCode.parse(raw), throwsFormatException, reason: raw);
      }
    });
  });

  group('DemoInvitationRepository', () {
    final repository = DemoInvitationRepository();

    test('recognizes only the explicit student fixture', () async {
      final invitation = await repository.findInvitation(
        JoinCode.parse(DemoInvitationRepository.studentCode),
      );
      expect(invitation?.schoolName, 'Szkoła demonstracyjna');
      expect(invitation?.role, SchoolRole.student);
    });

    test('recognizes only the explicit teacher fixture', () async {
      final invitation = await repository.findInvitation(
        JoinCode.parse(DemoInvitationRepository.teacherCode),
      );
      expect(invitation?.schoolName, 'Szkoła demonstracyjna');
      expect(invitation?.role, SchoolRole.teacher);
    });

    test(
      'does not infer an invitation from an arbitrary valid-shaped code',
      () async {
        expect(
          await repository.findInvitation(JoinCode.parse('A' * 43)),
          isNull,
        );
      },
    );

    test('does not infer roles from content or code prefixes', () async {
      expect(
        await repository.findInvitation(JoinCode.parse('TEACHER${'A' * 36}')),
        isNull,
      );
    });
  });
}
