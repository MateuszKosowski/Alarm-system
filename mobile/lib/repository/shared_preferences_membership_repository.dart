import 'dart:convert';

import 'package:shared_preferences/shared_preferences.dart';

import '../model/school_membership.dart';
import 'membership_repository.dart';

/// Persistent display cache, not a device credential or an authorization source.
final class SharedPreferencesMembershipRepository
    implements MembershipRepository {
  SharedPreferencesMembershipRepository({SharedPreferencesAsync? preferences})
    : _preferences = preferences ?? SharedPreferencesAsync();

  static const storageKey = 'school_membership_v1';
  final SharedPreferencesAsync _preferences;

  @override
  Future<SchoolMembership?> load() async {
    final String? raw;
    try {
      raw = await _preferences.getString(storageKey);
    } on TypeError {
      // A value of the wrong type is a corrupt cache, not a school membership.
      return null;
    }
    if (raw == null || raw.length > 16384) return null;
    try {
      final json = jsonDecode(raw);
      if (json is! Map<String, dynamic> || json['version'] != 1) return null;
      final membership = json['membership'];
      if (membership is! Map<String, dynamic>) return null;
      return SchoolMembership.fromJson(membership);
    } on FormatException {
      // Invalid or unsupported local data must never become a joined screen.
      return null;
    }
  }

  @override
  Future<void> save(SchoolMembership membership) => _preferences.setString(
    storageKey,
    jsonEncode({'version': 1, 'membership': membership.toJson()}),
  );

  @override
  Future<void> clear() => _preferences.remove(storageKey);
}
