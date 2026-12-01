package org.example.eshop.commerce.inventory;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** SQL for delivery windows and installation appointments. */
@Repository
public class ShipmentScheduleRepository {
    public record ShipmentRow(long orderId, String status, boolean installationRequired, String installationStatus) {}
    /** Values exactly as stored in the audit log; empty strings stand for "not set". */
    public record ScheduleChange(long shipmentId, String kind, String from, String to, String installationAt, Long installerUserId) {}

    private final JdbcTemplate jdbc;

    public ShipmentScheduleRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<ShipmentRow> findShipment(long id, boolean lock) {
        return jdbc.query("SELECT order_id,status,installation_required,installation_status FROM shipments WHERE id=?"
                + (lock ? " FOR UPDATE" : ""), (rs, row) -> new ShipmentRow(rs.getLong(1), rs.getString(2),
                rs.getBoolean(3), rs.getString(4)), id).stream().findFirst();
    }

    /** The earlier schedule change made with this idempotency key, read back from the audit log. */
    public Optional<ScheduleChange> findScheduleChangeByKey(String key) {
        return jdbc.query("""
                SELECT CAST(entity_id AS UNSIGNED),
                  JSON_UNQUOTE(JSON_EXTRACT(after_data,'$.kind')),
                  COALESCE(JSON_UNQUOTE(JSON_EXTRACT(after_data,'$.from')),''),
                  COALESCE(JSON_UNQUOTE(JSON_EXTRACT(after_data,'$.to')),''),
                  COALESCE(JSON_UNQUOTE(JSON_EXTRACT(after_data,'$.installationAt')),''),
                  CASE WHEN JSON_UNQUOTE(JSON_EXTRACT(after_data,'$.installerUserId'))='null' THEN NULL
                       ELSE CAST(JSON_UNQUOTE(JSON_EXTRACT(after_data,'$.installerUserId')) AS UNSIGNED) END
                FROM audit_logs WHERE entity_type='SHIPMENT' AND action='SHIPMENT_SCHEDULE' AND request_id=?
                """, (rs, row) -> new ScheduleChange(rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getString(5), rs.getObject(6)==null?null:((Number)rs.getObject(6)).longValue()), key)
                .stream().findFirst();
    }

    public void updateDeliveryWindow(long id, LocalDateTime from, LocalDateTime to, LocalDateTime now) {
        jdbc.update("UPDATE shipments SET scheduled_from=?,scheduled_to=?,updated_at=? WHERE id=?", from, to, now, id);
    }

    public void updateInstallation(long id, LocalDateTime installationAt, Long installerUserId, LocalDateTime now) {
        jdbc.update("UPDATE shipments SET installation_scheduled_at=?,installation_status='SCHEDULED',installation_staff_id=?,updated_at=? WHERE id=?",
                installationAt, installerUserId, now, id);
    }

    public void insertScheduleAudit(long actor, long id, String kind, String from, String to,
                                    String installationAt, Long installerUserId, String key, LocalDateTime now) {
        jdbc.update("""
                INSERT INTO audit_logs(actor_user_id,action,entity_type,entity_id,after_data,request_id,created_at)
                VALUES(?,'SHIPMENT_SCHEDULE','SHIPMENT',?,JSON_OBJECT('kind',?,'from',?,'to',?,'installationAt',?,'installerUserId',?),?,?)
                """, actor, Long.toString(id), kind, from, to, installationAt, installerUserId, key, now);
    }

    /** Active ADMIN or STAFF users, by name. Each row has id and fullName. */
    public List<Map<String, Object>> findInstallers() {
        return jdbc.queryForList("""
                SELECT u.id,u.full_name AS fullName FROM users u
                WHERE u.status='ACTIVE' AND EXISTS (
                  SELECT 1 FROM user_roles ur JOIN roles r ON r.id=ur.role_id
                  WHERE ur.user_id=u.id AND r.code IN ('ADMIN','STAFF'))
                ORDER BY u.full_name,u.id
                """);
    }

    public boolean isEligibleInstaller(long userId) {
        return !jdbc.queryForList("""
                SELECT u.id FROM users u WHERE u.id=? AND u.status='ACTIVE'
                AND EXISTS (SELECT 1 FROM user_roles ur JOIN roles r ON r.id=ur.role_id
                            WHERE ur.user_id=u.id AND r.code IN ('ADMIN','STAFF'))
                """, Long.class, userId).isEmpty();
    }
}
