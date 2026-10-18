import 'school_role.dart';
import '../service/person_name_validator.dart';

/// Local school details, never proof of registration or authority on a server.
final class SchoolMembership {
  const SchoolMembership({
    required this.schoolName,
    required this.role,
    this.firstName,
    this.lastName,
  });

  final String schoolName;
  final SchoolRole role;
  final String? firstName;
  final String? lastName;

  factory SchoolMembership.fromJson(Map<String, dynamic> json) {
    final schoolName = json['schoolName'];
    final firstName = json['firstName'];
    final lastName = json['lastName'];
    if (schoolName is! String ||
        (firstName != null && firstName is! String) ||
        (lastName != null && lastName is! String)) {
      throw const FormatException('Invalid school membership fields.');
    }
    final role = switch (json['role']) {
      'student' => SchoolRole.student,
      'teacher' => SchoolRole.teacher,
      _ => throw const FormatException('Unknown school role.'),
    };
    return SchoolMembership(
      schoolName: schoolName,
      role: role,
      firstName: firstName as String?,
      lastName: lastName as String?,
    ).validated();
  }

  SchoolMembership validated() {
    final name = schoolName.trim();
    if (name.isEmpty ||
        name.runes.length > 300 ||
        RegExp(r'[\u0000-\u001F\u007F-\u009F\u2028\u2029]')
            .hasMatch(schoolName)) {
      throw const FormatException('Invalid school name.');
    }
    if (role == SchoolRole.student) {
      if (firstName != null || lastName != null) {
        throw const FormatException('Student membership cannot contain names.');
      }
      return SchoolMembership(schoolName: name, role: role);
    }
    if (PersonNameValidator.validate(firstName) != null ||
        PersonNameValidator.validate(lastName) != null) {
      throw const FormatException('Teacher membership requires valid names.');
    }
    return SchoolMembership(
      schoolName: name,
      role: role,
      firstName: PersonNameValidator.normalize(firstName!),
      lastName: PersonNameValidator.normalize(lastName!),
    );
  }

  Map<String, Object> toJson() {
    final value = validated();
    return {
      'schoolName': value.schoolName,
      'role': value.role.name,
      if (value.firstName != null) 'firstName': value.firstName!,
      if (value.lastName != null) 'lastName': value.lastName!,
    };
  }
}
