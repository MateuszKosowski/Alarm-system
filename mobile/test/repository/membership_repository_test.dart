import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/model/school_membership.dart';
import 'package:mobile/model/school_role.dart';
import 'package:mobile/repository/shared_preferences_membership_repository.dart';
import 'package:shared_preferences/shared_preferences.dart';

const _student = SchoolMembership(
  schoolName: 'Szkoła Podstawowa nr 1',
  role: SchoolRole.student,
);

class _Preferences implements SharedPreferencesAsync {
  final values = <String, Object>{'unrelated': 'preserve me'};
  final failures = _StorageFailures();

  @override
  Future<String?> getString(String key) async {
    if (failures.reads) throw StateError('Storage unavailable');
    return values[key] as String?;
  }

  @override
  Future<void> setString(String key, String value) async {
    if (failures.writes) throw StateError('Storage unavailable');
    values[key] = value;
  }

  @override
  Future<void> remove(String key) async {
    if (failures.removals) throw StateError('Storage unavailable');
    values.remove(key);
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _StorageFailures {
  bool reads = false;
  bool writes = false;
  bool removals = false;
}

void main() {
  late _Preferences preferences;
  late SharedPreferencesMembershipRepository repository;
  const key = SharedPreferencesMembershipRepository.storageKey;

  setUp(() {
    preferences = _Preferences();
    repository = SharedPreferencesMembershipRepository(
      preferences: preferences,
    );
  });

  test('no cached membership returns null', () async {
    expect(await repository.load(), isNull);
  });

  test(
    'a fresh repository restores the saved school without credentials',
    () async {
      await repository.save(_student);
      expect(jsonDecode(preferences.values[key]! as String), {
        'version': 1,
        'membership': {
          'schoolName': 'Szkoła Podstawowa nr 1',
          'role': 'student',
        },
      });
      final afterRestart = SharedPreferencesMembershipRepository(
        preferences: preferences,
      );
      final membership = await afterRestart.load();
      expect(membership?.schoolName, _student.schoolName);
      expect(membership?.role, SchoolRole.student);
    },
  );

  test('teacher names survive a fresh repository instance', () async {
    await repository.save(
      const SchoolMembership(
        schoolName: 'Szkoła Podstawowa nr 1',
        role: SchoolRole.teacher,
        firstName: 'Anna Maria',
        lastName: 'Nowak-Kowalska',
      ),
    );
    final restored = await SharedPreferencesMembershipRepository(
      preferences: preferences,
    ).load();
    expect(restored?.firstName, 'Anna Maria');
    expect(restored?.lastName, 'Nowak-Kowalska');
  });

  test('invalid or unsupported cache never becomes a membership', () async {
    for (final raw in <Object>[
      true,
      '',
      'invalid json',
      '[]',
      '{"version":1}',
      '{"version":2,"membership":{"schoolName":"Szkoła","role":"student"}}',
      '{"version":1,"membership":{"schoolName":"Szkoła","role":"administrator"}}',
      '{"version":1,"membership":{"schoolName":"Szkoła","role":"teacher"}}',
      '{"version":1,"membership":{"schoolName":" ","role":"student"}}',
      'A' * 16385,
    ]) {
      preferences.values[key] = raw;
      expect(await repository.load(), isNull, reason: raw.toString());
    }
  });

  test('leaving removes only the membership key', () async {
    await repository.save(_student);
    await repository.clear();
    expect(await repository.load(), isNull);
    expect(preferences.values, {'unrelated': 'preserve me'});
  });

  test(
    'I/O failures propagate instead of pretending the operation succeeded',
    () async {
      preferences.failures.reads = true;
      await expectLater(repository.load(), throwsStateError);
      preferences.failures.reads = false;
      preferences.failures.writes = true;
      await expectLater(repository.save(_student), throwsStateError);
      preferences.failures.writes = false;
      await repository.save(_student);
      preferences.failures.removals = true;
      await expectLater(repository.clear(), throwsStateError);
      expect(await repository.load(), isNotNull);
    },
  );
}
