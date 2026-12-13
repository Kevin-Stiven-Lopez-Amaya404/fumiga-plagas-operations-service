package co.fumigaplagas.operations.adapter.out.persistence;

import co.fumigaplagas.operations.application.port.out.FieldRecords;
import co.fumigaplagas.operations.domain.model.OrderProgress;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

public class JdbcFieldRecords implements FieldRecords {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public JdbcFieldRecords(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public Optional<String> receiptResult(UUID clientId) {
        return jdbc.queryForList("SELECT result FROM operations.sync_receipt WHERE client_id = ?", String.class, clientId)
                .stream().findFirst();
    }

    @Override
    public void saveReceipt(UUID clientId, UUID technicianId, String type, String result, String reason) {
        jdbc.update("INSERT INTO operations.sync_receipt (client_id, technician_id, type, result, reason) VALUES (?, ?, ?, ?, ?)",
                clientId, technicianId, type, result, reason);
    }

    @Override
    public void upsertInspection(UUID id, UUID orderId, UUID stationId, String stationType, Map<String, Object> data,
                                 String observation, Instant recordedAt) {
        jdbc.update("""
                INSERT INTO operations.inspection (id, order_id, station_id, station_type, data, observation, device_recorded_at)
                VALUES (?, ?, ?, ?, ?::jsonb, ?, ?)
                ON CONFLICT (order_id, station_id) DO UPDATE SET data = EXCLUDED.data, observation = EXCLUDED.observation,
                  device_recorded_at = EXCLUDED.device_recorded_at, server_received_at = now()""",
                id, orderId, stationId, stationType, write(data), observation, Timestamp.from(recordedAt));
        // Si antes se habia marcado "no inspeccionada", la inspeccion la reemplaza.
        jdbc.update("UPDATE operations.order_station SET not_inspected_reason = NULL WHERE order_id = ? AND station_id = ?",
                orderId, stationId);
    }

    @Override
    public void skipStation(UUID orderId, UUID stationId, String reason) {
        jdbc.update("UPDATE operations.order_station SET not_inspected_reason = ? WHERE order_id = ? AND station_id = ?",
                reason, orderId, stationId);
    }

    @Override
    public void insertApplication(UUID id, UUID orderId, UUID lotId, BigDecimal quantity, String area, String targetPest, String method,
                                  String controlType, Instant recordedAt) {
        jdbc.update("""
                INSERT INTO operations.application (id, order_id, product_lot_id, quantity, area, target_pest, method, control_type, device_recorded_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""", id, orderId, lotId, quantity, area, targetPest, method, controlType, Timestamp.from(recordedAt));
    }

    @Override
    public void setNoApplication(UUID orderId) {
        jdbc.update("UPDATE operations.service_order SET no_application = true WHERE id = ?", orderId);
    }

    @Override
    public void upsertSignature(UUID id, UUID orderId, String signer, String signerName, String signerRole, String signerDocument, String svgPath,
                                Instant signedAt) {
        jdbc.update("""
                INSERT INTO operations.signature (id, order_id, signer, signer_name, signer_role, signer_document, svg_path, signed_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (order_id, signer) DO UPDATE SET signer_name = EXCLUDED.signer_name, signer_role = EXCLUDED.signer_role,
                  signer_document = EXCLUDED.signer_document, svg_path = EXCLUDED.svg_path, signed_at = EXCLUDED.signed_at""",
                id, orderId, signer, signerName, signerRole, signerDocument, svgPath, Timestamp.from(signedAt));
    }

    @Override
    public void saveFindings(UUID orderId, String infestationLevel, String findings) {
        jdbc.update("UPDATE operations.service_order SET infestation_level = ?, findings = ? WHERE id = ?", infestationLevel, findings, orderId);
    }

    @Override
    public Visit visit(UUID orderId) {
        return jdbc.query("SELECT infestation_level, findings, started_at, finalized_at FROM operations.service_order WHERE id = ?",
                (rs, n) -> new Visit(rs.getString(1), rs.getString(2), instant(rs.getTimestamp(3)), instant(rs.getTimestamp(4))), orderId)
                .stream().findFirst().orElse(new Visit(null, null, null, null));
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    @Override
    public void insertPhoto(UUID id, UUID orderId, UUID stationId, String objectKey, String contentType, Instant takenAt) {
        jdbc.update("""
                INSERT INTO operations.photo (id, order_id, station_id, object_key, content_type, taken_at) VALUES (?, ?, ?, ?, ?, ?)""",
                id, orderId, stationId, objectKey, contentType, Timestamp.from(takenAt));
    }

    @Override
    public Optional<String> photoKey(UUID orderId, UUID photoId) {
        return jdbc.queryForList("SELECT object_key FROM operations.photo WHERE order_id = ? AND id = ?", String.class, orderId, photoId)
                .stream().findFirst();
    }

    @Override
    public void markTimestamps(UUID orderId, boolean started, boolean finalized) {
        if (started) jdbc.update("UPDATE operations.service_order SET started_at = now() WHERE id = ? AND started_at IS NULL", orderId);
        if (finalized) jdbc.update("UPDATE operations.service_order SET finalized_at = now() WHERE id = ?", orderId);
    }

    @Override
    public OrderProgress progress(UUID orderId) {
        Set<UUID> inspected = new HashSet<>(jdbc.queryForList(
                "SELECT station_id FROM operations.inspection WHERE order_id = ?", UUID.class, orderId));
        Set<String> signers = new HashSet<>(jdbc.queryForList(
                "SELECT upper(signer) FROM operations.signature WHERE order_id = ?", String.class, orderId));
        Integer apps = jdbc.queryForObject("SELECT count(*) FROM operations.application WHERE order_id = ?", Integer.class, orderId);
        Boolean noApp = jdbc.queryForObject("SELECT no_application FROM operations.service_order WHERE id = ?", Boolean.class, orderId);
        return new OrderProgress(inspected, skipped(orderId).keySet(), apps == null ? 0 : apps, Boolean.TRUE.equals(noApp), signers);
    }

    @Override
    public List<InspectionRecord> inspections(UUID orderId) {
        return jdbc.query("""
                SELECT i.*, s.code FROM operations.inspection i
                JOIN operations.order_station s ON s.order_id = i.order_id AND s.station_id = i.station_id
                WHERE i.order_id = ? ORDER BY s.type, s.code""",
                (rs, n) -> new InspectionRecord(rs.getObject("id", UUID.class), rs.getObject("station_id", UUID.class),
                        rs.getString("station_type"), read(rs.getString("data")), rs.getString("observation"),
                        rs.getTimestamp("device_recorded_at").toInstant()), orderId);
    }

    @Override
    public List<ApplicationRecord> applications(UUID orderId) {
        return jdbc.query("""
                SELECT a.id, p.commercial_name, p.active_ingredient, p.registry_number, l.lot_number, a.quantity, p.unit, a.area,
                       a.target_pest, a.method, a.control_type
                FROM operations.application a
                JOIN operations.product_lot l ON l.id = a.product_lot_id
                JOIN operations.product p ON p.id = l.product_id
                WHERE a.order_id = ? ORDER BY a.device_recorded_at""",
                (rs, n) -> new ApplicationRecord(rs.getObject("id", UUID.class), rs.getString("commercial_name"), rs.getString("active_ingredient"),
                        rs.getString("registry_number"), rs.getString("lot_number"), rs.getBigDecimal("quantity"),
                        rs.getString("unit"), rs.getString("area"), rs.getString("target_pest"), rs.getString("method"),
                        rs.getString("control_type")), orderId);
    }

    @Override
    public List<SignatureRecord> signatures(UUID orderId) {
        return jdbc.query("SELECT * FROM operations.signature WHERE order_id = ? ORDER BY signer DESC",
                (rs, n) -> new SignatureRecord(rs.getString("signer").toUpperCase(Locale.ROOT), rs.getString("signer_name"), rs.getString("signer_role"), rs.getString("signer_document"),
                        rs.getString("svg_path"), rs.getTimestamp("signed_at").toInstant()), orderId);
    }

    @Override
    public List<PhotoRecord> photos(UUID orderId) {
        return jdbc.query("SELECT id, station_id, taken_at FROM operations.photo WHERE order_id = ? ORDER BY taken_at",
                (rs, n) -> new PhotoRecord(rs.getObject("id", UUID.class), rs.getObject("station_id", UUID.class),
                        rs.getTimestamp("taken_at").toInstant()), orderId);
    }

    @Override
    public Map<UUID, String> skipped(UUID orderId) {
        Map<UUID, String> out = new LinkedHashMap<>();
        jdbc.query("SELECT station_id, not_inspected_reason FROM operations.order_station WHERE order_id = ? AND not_inspected_reason IS NOT NULL",
                rs -> { out.put(rs.getObject("station_id", UUID.class), rs.getString("not_inspected_reason")); }, orderId);
        return out;
    }

    private String write(Map<String, Object> data) {
        try {
            return json.writeValueAsString(data);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private Map<String, Object> read(String data) {
        try {
            return json.readValue(data, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
