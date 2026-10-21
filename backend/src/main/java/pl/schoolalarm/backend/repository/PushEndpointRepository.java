package pl.schoolalarm.backend.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PushEndpointRepository {
    private final JdbcTemplate jdbc;

    public PushEndpointRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Serializes registration, rotation, removal and test creation for one installation. */
    public boolean lockDevice(UUID deviceId) {
        return !jdbc.query("SELECT id FROM devices WHERE id = ? AND api_token_hash IS NOT NULL FOR UPDATE",
                (row, index) -> row.getObject("id", UUID.class), deviceId).isEmpty();
    }

    public short pushyProviderId() {
        return jdbc.query("SELECT id FROM push_providers WHERE name = 'PUSHY'",
                (row, index) -> row.getShort("id")).stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("Push provider configuration is missing"));
    }

    public Optional<Endpoint> findByToken(short providerId, String token) {
        return jdbc.query("""
                SELECT id, device_id, active, released_for_reassignment, binding_version FROM push_endpoints
                WHERE provider_id = ? AND token = ?
                ORDER BY active DESC, released_for_reassignment ASC, created_at DESC, id DESC LIMIT 1
                """, (row, index) -> new Endpoint(row.getObject("id", UUID.class),
                row.getObject("device_id", UUID.class), row.getBoolean("active"),
                row.getBoolean("released_for_reassignment"), row.getObject("binding_version", UUID.class)), providerId, token)
                .stream().findFirst();
    }

    public Optional<Endpoint> findActive(UUID deviceId) {
        return jdbc.query("""
                SELECT e.id, e.device_id, e.active, e.released_for_reassignment, e.binding_version FROM push_endpoints e
                JOIN push_providers p ON p.id = e.provider_id
                WHERE e.device_id = ? AND p.name = 'PUSHY' AND e.active
                """, (row, index) -> new Endpoint(row.getObject("id", UUID.class),
                row.getObject("device_id", UUID.class), row.getBoolean("active"),
                row.getBoolean("released_for_reassignment"), row.getObject("binding_version", UUID.class)), deviceId)
                .stream().findFirst();
    }

    public UUID create(UUID deviceId, short providerId, String token) {
        return jdbc.queryForObject("""
                INSERT INTO push_endpoints (device_id, provider_id, token, active)
                VALUES (?, ?, ?, TRUE) RETURNING id
                """, UUID.class, deviceId, providerId, token);
    }

    public void setActive(UUID endpointId, boolean active) {
        jdbc.update("UPDATE push_endpoints SET active = ?, binding_version = gen_random_uuid() WHERE id = ?", active, endpointId);
    }

    public void release(UUID endpointId) {
        jdbc.update("""
                UPDATE push_endpoints SET active=FALSE, released_for_reassignment=TRUE,
                    binding_version=gen_random_uuid() WHERE id=?
                """, endpointId);
    }

    public void cancelPendingBindings(UUID deviceId) {
        jdbc.update("""
                UPDATE push_binding_challenges SET status='REJECTED', encrypted_nonce=NULL,
                    locked_until=NULL,lock_token=NULL,delivery_finished=TRUE WHERE device_id=? AND status='PENDING'
                """, deviceId);
    }

    public void releaseDevice(UUID deviceId) {
        jdbc.update("""
                UPDATE push_endpoints e SET active=FALSE,released_for_reassignment=TRUE,
                    binding_version=gen_random_uuid() FROM push_providers p
                WHERE e.provider_id=p.id AND p.name='PUSHY' AND e.device_id=? AND NOT e.released_for_reassignment
                """, deviceId);
    }

    public record Endpoint(UUID id, UUID deviceId, boolean active, boolean releasedForReassignment, UUID bindingVersion) {
        public Endpoint(UUID id, UUID deviceId, boolean active, boolean releasedForReassignment) {
            this(id, deviceId, active, releasedForReassignment, null);
        }
        public Endpoint(UUID id, UUID deviceId, boolean active) {
            this(id, deviceId, active, false, null);
        }
    }
}
