class SchoolAlarm {
  SchoolAlarm.fromJson(Map<String, dynamic> value)
    : id = value['alarmId'] as String,
      eventId = value['eventId'] as String,
      schoolId = value['schoolId'] as String,
      status = value['status'] as String,
      revision = value['revision'] as int,
      message = value['message'] as String,
      startedAt = DateTime.parse(value['startedAt'] as String),
      expiresAt = DateTime.parse(value['expiresAt'] as String),
      cancelledAt = value['cancelledAt'] == null
          ? null
          : DateTime.parse(value['cancelledAt'] as String),
      triggeredByName = value['triggeredByName'] as String? {
    if (!{'ACTIVE', 'CANCELLED', 'EXPIRED'}.contains(status) || revision < 1) {
      throw const FormatException('Invalid alarm state.');
    }
  }
  final String id;
  final String eventId;
  final String schoolId;
  final String status;
  final int revision;
  final String message;
  final DateTime startedAt;
  final DateTime expiresAt;
  final DateTime? cancelledAt;
  final String? triggeredByName;

  Map<String, dynamic> toJson() => {
    'alarmId': id,
    'eventId': eventId,
    'schoolId': schoolId,
    'status': status,
    'revision': revision,
    'message': message,
    'startedAt': startedAt.toUtc().toIso8601String(),
    'expiresAt': expiresAt.toUtc().toIso8601String(),
    'cancelledAt': cancelledAt?.toUtc().toIso8601String(),
    'triggeredByName': triggeredByName,
  };
}
