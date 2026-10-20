package pl.schoolalarm.mobile.push;

import java.util.Map;
import java.util.UUID;

/** A school-scoped state change. Delivery expiry and logical alarm expiry are distinct. */
public final class SchoolAlarmMessage {
    public final String eventId;
    public final String alarmId;
    public final String schoolId;
    public final String message;
    public final int revision;
    public final long issuedAt;
    public final long deliveryExpiresAt;
    public final long alarmExpiresAt;
    public final boolean cancelled;

    private SchoolAlarmMessage(String eventId, String alarmId, String schoolId, String message,
            int revision, long issuedAt, long deliveryExpiresAt, long alarmExpiresAt, boolean cancelled) {
        this.eventId = eventId;
        this.alarmId = alarmId;
        this.schoolId = schoolId;
        this.message = message;
        this.revision = revision;
        this.issuedAt = issuedAt;
        this.deliveryExpiresAt = deliveryExpiresAt;
        this.alarmExpiresAt = alarmExpiresAt;
        this.cancelled = cancelled;
    }

    public static SchoolAlarmMessage parse(Map<String, ?> data, String expectedSchoolId, long now,
            long maxDeliveryTtl, long maxAlarmTtl, long clockSkew, int maxMessageLength) {
        if (data == null || now < 0 || maxDeliveryTtl <= 0 || maxAlarmTtl <= 0 || clockSkew < 0) {
            throw new IllegalArgumentException("Invalid alarm configuration");
        }
        Object type = data.get("type");
        boolean cancelled = "alarm_cancel".equals(type);
        if (!cancelled && !"alarm_start".equals(type)) throw new IllegalArgumentException("Unknown alarm type");
        String event = uuid(data.get("event_id"));
        String alarm = uuid(data.get("alarm_id"));
        String school = uuid(data.get("school_id"));
        if (!school.equals(expectedSchoolId)) throw new IllegalArgumentException("Foreign school");
        long version = integer(data.get("revision"));
        if (version != (cancelled ? 2 : 1)) throw new IllegalArgumentException("Invalid alarm revision");
        long issued = integer(data.get("issued_at"));
        long deliveryExpiry = integer(data.get("expires_at"));
        long alarmExpiry = integer(data.get("alarm_expires_at"));
        if (issued < 0 || deliveryExpiry <= issued || deliveryExpiry - issued > maxDeliveryTtl
                || deliveryExpiry <= now || (issued > now && issued - now > clockSkew)
                || alarmExpiry <= 0 || (!cancelled && (alarmExpiry <= now || alarmExpiry <= issued
                || alarmExpiry - issued > maxAlarmTtl))) {
            throw new IllegalArgumentException("Invalid alarm timestamps");
        }
        String message = text(data.get("message"), maxMessageLength);
        return new SchoolAlarmMessage(event, alarm, school, message, (int) version,
                issued, deliveryExpiry, alarmExpiry, cancelled);
    }

    public static boolean advances(int storedRevision, String storedStatus, int revision, String status) {
        return revision > storedRevision || (revision == storedRevision
                && "ACTIVE".equals(storedStatus) && "EXPIRED".equals(status));
    }

    public static String uuid(Object value) {
        if (!(value instanceof String) || !UUID.fromString((String) value).toString().equals(value)) {
            throw new IllegalArgumentException("Invalid alarm identifier");
        }
        return (String) value;
    }

    public static long integer(Object value) {
        if (!(value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long)) {
            throw new IllegalArgumentException("Expected integer");
        }
        return ((Number) value).longValue();
    }

    public static String text(Object value, int maxLength) {
        if (!(value instanceof String) || maxLength < 1) throw new IllegalArgumentException("Invalid message");
        String text = ((String) value).trim();
        if (text.isEmpty() || text.codePointCount(0, text.length()) > maxLength) {
            throw new IllegalArgumentException("Invalid message length");
        }
        for (int offset = 0; offset < text.length();) {
            int point = text.codePointAt(offset);
            if (Character.isISOControl(point) || point >= Character.MIN_SURROGATE && point <= Character.MAX_SURROGATE) {
                throw new IllegalArgumentException("Invalid message character");
            }
            offset += Character.charCount(point);
        }
        return text;
    }
}
