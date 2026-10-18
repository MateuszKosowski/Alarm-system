import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/model/school_membership.dart';
import 'package:mobile/model/school_role.dart';

void main() {
  test('student serialization contains school and role only', () {
    const membership = SchoolMembership(
      schoolName: 'Szkoła Podstawowa nr 1',
      role: SchoolRole.student,
    );
    expect(membership.toJson(), {
      'schoolName': 'Szkoła Podstawowa nr 1',
      'role': 'student',
    });
    final restored = SchoolMembership.fromJson(membership.toJson());
    expect(restored.schoolName, membership.schoolName);
    expect(restored.role, SchoolRole.student);
    expect(restored.firstName, isNull);
    expect(restored.lastName, isNull);
  });

  test('teacher round trip normalizes names with backend Unicode rules', () {
    final membership = SchoolMembership.fromJson({
      'schoolName': ' Szkoła Podstawowa nr 1 ',
      'role': 'teacher',
      'firstName': '  Anna\u00a0Maria ',
      'lastName': 'Z\u0307ółć-Kowalska',
    });
    expect(membership.toJson(), {
      'schoolName': 'Szkoła Podstawowa nr 1',
      'role': 'teacher',
      'firstName': 'Anna Maria',
      'lastName': 'Żółć-Kowalska',
    });
  });

  test(
    'rejects unknown roles, incomplete teachers and student personal data',
    () {
      for (final data in <Map<String, dynamic>>[
        {'schoolName': 'Szkoła', 'role': 'admin'},
        {'schoolName': 'Szkoła', 'role': 'teacher'},
        {'schoolName': 'Szkoła', 'role': 'teacher', 'firstName': 'Anna'},
        {
          'schoolName': 'Szkoła',
          'role': 'teacher',
          'firstName': 'Anna123',
          'lastName': 'Nowak',
        },
        {'schoolName': 'Szkoła', 'role': 'student', 'firstName': 'Anna'},
        {'schoolName': 123, 'role': 'student'},
        {'schoolName': 'Szkoła', 'role': 'teacher', 'firstName': 123},
      ]) {
        expect(() => SchoolMembership.fromJson(data), throwsFormatException);
      }
    },
  );

  test('rejects blank, multiline and oversized school names', () {
    for (final name in ['', '  ', 'Szkoła\nDruga', 'Szkoła\u0000', 'A' * 301]) {
      expect(
        () => SchoolMembership(
          schoolName: name,
          role: SchoolRole.student,
        ).toJson(),
        throwsFormatException,
      );
    }
  });
}
