package co.fumigaplagas.operations.adapter.out.persistence;

import co.fumigaplagas.operations.application.port.out.AlertRepository;
import co.fumigaplagas.operations.domain.model.Alert;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

/** operations.alert (fumiga-plagas-operations-db, 003-alerts.sql). */
public class JdbcAlertRepository implements AlertRepository {
    private static final String COLUMNS = "id, code, customer_id, site_id, customer_name, site_name, order_id, station_id, station_code, "
            + "type, severity, title, description, status, corrective_order_id, created_at, due_at, resolved_at, resolution_note";

    private final JdbcTemplate jdbc;

    public JdbcAlertRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean insert(Alert a) {
        try {
            jdbc.update("INSERT INTO operations.alert (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    a.id(), a.code(), a.customerId(), a.siteId(), a.customerName(), a.siteName(), a.orderId(), a.stationId(),
                    a.stationCode(), low(a.type()), low(a.severity()), a.title(), a.description(), low(a.status()),
                    a.correctiveOrderId(), ts(a.createdAt()), ts(a.dueAt()), ts(a.resolvedAt()), a.resolutionNote());
            return true;
        } catch (DuplicateKeyException e) {
            return false; // misma alerta automatica (orden, estacion, tipo): indice alert_auto_once
        }
    }

    @Override
    public void update(Alert a) {
        jdbc.update("UPDATE operations.alert SET status = ?, corrective_order_id = ?, resolved_at = ?, resolution_note = ? WHERE id = ?",
                low(a.status()), a.correctiveOrderId(), ts(a.resolvedAt()), a.resolutionNote(), a.id());
    }

    @Override
    public Optional<Alert> findById(UUID id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM operations.alert WHERE id = ?", (rs, i) -> map(rs), id).stream().findFirst();
    }

    @Override
    public List<Alert> search(Filter f) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        List<Object> args = new ArrayList<>();
        if (f.status() != null) { where.append(" AND status = ?"); args.add(low(f.status())); }
        if (f.severity() != null) { where.append(" AND severity = ?"); args.add(low(f.severity())); }
        if (f.customerId() != null) { where.append(" AND customer_id = ?"); args.add(f.customerId()); }
        // Primero lo abierto, por severidad y plazo; lo resuelto al final
        return jdbc.query("SELECT " + COLUMNS + " FROM operations.alert" + where
                        + " ORDER BY (status = 'resolved'), CASE severity WHEN 'high' THEN 0 WHEN 'medium' THEN 1 ELSE 2 END, due_at LIMIT 500",
                (rs, i) -> map(rs), args.toArray());
    }

    @Override
    public List<Alert> findByCorrectiveOrder(UUID orderId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM operations.alert WHERE corrective_order_id = ?", (rs, i) -> map(rs), orderId);
    }

    @Override
    public long nextSequence() {
        return jdbc.queryForObject("SELECT nextval('operations.alert_seq')", Long.class);
    }

    private static Alert map(ResultSet rs) throws SQLException {
        return new Alert(rs.getObject("id", UUID.class), rs.getString("code"), rs.getObject("customer_id", UUID.class),
                rs.getObject("site_id", UUID.class), rs.getString("customer_name"), rs.getString("site_name"),
                rs.getObject("order_id", UUID.class), rs.getObject("station_id", UUID.class), rs.getString("station_code"),
                Alert.Type.valueOf(rs.getString("type").toUpperCase(Locale.ROOT)),
                Alert.Severity.valueOf(rs.getString("severity").toUpperCase(Locale.ROOT)), rs.getString("title"),
                rs.getString("description"), Alert.Status.valueOf(rs.getString("status").toUpperCase(Locale.ROOT)),
                rs.getObject("corrective_order_id", UUID.class), rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("due_at").toInstant(), instant(rs.getTimestamp("resolved_at")), rs.getString("resolution_note"));
    }

    private static String low(Enum<?> e) {
        return e.name().toLowerCase(Locale.ROOT);
    }

    private static Timestamp ts(java.time.Instant i) {
        return i == null ? null : Timestamp.from(i);
    }

    private static java.time.Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
