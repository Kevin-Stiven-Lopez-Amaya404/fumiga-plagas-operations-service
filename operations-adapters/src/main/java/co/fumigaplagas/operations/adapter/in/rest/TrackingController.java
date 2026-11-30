package co.fumigaplagas.operations.adapter.in.rest;

import co.fumigaplagas.operations.domain.OperationsException;
import co.fumigaplagas.platform.security.AuthUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Seguimiento en vivo del tecnico (decision del dueno 2026-11-30): solo mientras la orden esta en camino o en ejecucion.
 * Se guarda la ultima posicion por orden (operations.order_tracking); al finalizar o cancelar la orden la base la borra.
 */
@RestController
@RequestMapping("/api/v1")
public class TrackingController {
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public TrackingController(JdbcTemplate jdbc, Clock operationsClock) {
        this.jdbc = jdbc;
        this.clock = operationsClock;
    }

    public record LocationRequest(@NotNull UUID orderId,
                                  @NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
                                  @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng,
                                  @PositiveOrZero Integer accuracyM, Instant recordedAt) {}

    public record Position(UUID orderId, String orderCode, String status, String technicianName, String customerName,
                           String siteName, String siteAddress, double lat, double lng, Integer accuracyM, Instant recordedAt) {}

    private static final String SELECT = """
            SELECT o.id, o.code, upper(o.status) AS status, t.full_name, o.customer_name, o.site_name, o.site_address,
                   k.lat, k.lng, k.accuracy_m, k.recorded_at
            FROM operations.order_tracking k
            JOIN operations.service_order o ON o.id = k.order_id
            JOIN operations.technician t ON t.id = k.technician_id
            WHERE o.status IN ('en_route', 'in_progress')""";

    private static final RowMapper<Position> ROW = (rs, n) -> new Position(rs.getObject("id", UUID.class), rs.getString("code"),
            rs.getString("status"), rs.getString("full_name"), rs.getString("customer_name"), rs.getString("site_name"),
            rs.getString("site_address"), rs.getDouble("lat"), rs.getDouble("lng"), (Integer) rs.getObject("accuracy_m"),
            rs.getTimestamp("recorded_at").toInstant());

    /** El telefono del tecnico envia su posicion. 409 si la orden ya no esta activa: la app deja de enviar. */
    @PostMapping("/me/location")
    public ResponseEntity<Void> report(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody LocationRequest r) {
        if (user == null || user.technicianId() == null) throw new AccessDeniedException("Solo para tecnicos");
        Integer active = jdbc.queryForObject("""
                SELECT count(*) FROM operations.service_order
                WHERE id = ? AND technician_id = ? AND status IN ('en_route', 'in_progress')""", Integer.class, r.orderId(), user.technicianId());
        if (active == null || active == 0) {
            throw OperationsException.conflict("OPS_TRACKING_NOT_ACTIVE", "La orden no esta en camino ni en ejecucion: no se comparte la ubicacion");
        }
        Instant now = clock.instant();
        Instant at = r.recordedAt() == null || r.recordedAt().isAfter(now) ? now : r.recordedAt();
        // Una posicion vieja que llega tarde no reemplaza a una mas nueva.
        jdbc.update("""
                INSERT INTO operations.order_tracking (order_id, technician_id, lat, lng, accuracy_m, recorded_at)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (order_id) DO UPDATE SET lat = EXCLUDED.lat, lng = EXCLUDED.lng, accuracy_m = EXCLUDED.accuracy_m,
                    recorded_at = EXCLUDED.recorded_at, received_at = now()
                WHERE operations.order_tracking.recorded_at <= EXCLUDED.recorded_at""",
                r.orderId(), user.technicianId(), r.lat(), r.lng(), r.accuracyM(), Timestamp.from(at));
        return ResponseEntity.noContent().build();
    }

    /** El cliente ve al tecnico que va hacia SU sede (RN-IAM-02), solo mientras la visita esta activa. */
    @GetMapping("/me/services/{id}/tracking")
    public Position forCustomer(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id) {
        if (user == null || user.customerId() == null) throw new AccessDeniedException("Solo para clientes");
        List<Map<String, Object>> order = jdbc.queryForList("SELECT site_id FROM operations.service_order WHERE id = ? AND customer_id = ?",
                id, user.customerId());
        if (order.isEmpty() || !user.canSee((UUID) order.get(0).get("site_id"))) {
            throw OperationsException.notFound("OPS_ORDER_NOT_FOUND", "Orden no encontrada");
        }
        return jdbc.query(SELECT + " AND o.id = ?", ROW, id).stream().findFirst()
                .orElseThrow(() -> OperationsException.notFound("OPS_TRACKING_NOT_AVAILABLE", "El técnico aún no comparte su ubicación para esta visita"));
    }

    /** El administrador ve a los tecnicos que estan en camino o en una sede ahora mismo. */
    @GetMapping("/orders/tracking")
    public List<Position> forAdmin() {
        return jdbc.query(SELECT + " ORDER BY k.recorded_at DESC", ROW);
    }
}
