enum SchoolRole { student, teacher }

extension SchoolRoleLabel on SchoolRole {
  String get label => switch (this) {
    SchoolRole.student => 'Uczeń',
    SchoolRole.teacher => 'Nauczyciel',
  };
}
