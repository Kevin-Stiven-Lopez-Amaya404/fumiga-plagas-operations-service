package co.fumigaplagas.operations.adapter.in.rest;

import co.fumigaplagas.operations.domain.model.InspectionData;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * HU-ADM-015: tablero del dia y del mes (solo ADMIN). Es una consulta de lectura sobre el esquema operations (read model):
 * no tiene reglas de negocio, asi que no pasa por un caso de uso. Certificados y cartera los pide la web a sus servicios.
 */
@RestController
public class DashboardController {
    private static final int LICENSE_WARNING_DAYS = 30; // License.WARNING_DAYS

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public DashboardController(JdbcTemplate jdbc, Clock operationsClock) {
        this.jdbc = jdbc;
        this.clock = operationsClock;
    }

    /** rating: promedio de las calificaciones de los clientes en los ultimos 90 dias (null si no tiene). */
    public record TechnicianDay(String code, String fullName, int orders, int finalized, Double rating, int ratings) {}

    public record MonthCaptures(String month, int insects, int rodents) {}

    /** Lamparas UV del mes por rango de capturas (cliente 2026-12-12: "que me grafique"); los rangos sin datos van en 0. */
    public record RangeCount(String range, int lamps) {
        static List<RangeCount> of(JdbcTemplate jdbc, String where, Object... args) {
            Map<String, Integer> n = new LinkedHashMap<>();
            jdbc.query("SELECT i.data->>'catchRange' AS r, count(*) AS n FROM operations.inspection i JOIN operations.service_order o ON o.id = i.order_id"
                    + " WHERE i.data->>'catchRange' IS NOT NULL AND " + where + " GROUP BY 1", rs -> { n.put(rs.getString("r"), rs.getInt("n")); }, args);
            return InspectionData.CATCH_RANGES.stream().map(r -> new RangeCount(r, n.getOrDefault(r, 0))).toList();
        }
    }

    public record Dashboard(LocalDate today, Map<String, Integer> todayByStatus, List<TechnicianDay> technicians, int unassignedUpcoming,
                            int monthScheduled, int monthFinalized, Map<String, Integer> openAlertsBySeverity, int overdueAlerts,
                            List<Map<String, Object>> licenses, int lowStockProducts, List<MonthCaptures> captures, List<RangeCount> uvRanges) {}

    @GetMapping("/api/v1/dashboard")
    public Dashboard dashboard() {
        LocalDate today = LocalDate.now(clock);
        YearMonth month = YearMonth.from(today);
        Date day = Date.valueOf(today), first = Date.valueOf(month.atDay(1)), last = Date.valueOf(month.atEndOfMonth());

        Map<String, Integer> byStatus = new LinkedHashMap<>();
        jdbc.query("SELECT upper(status) AS s, count(*) AS n FROM operations.service_order WHERE scheduled_date = ? GROUP BY status",
                rs -> { byStatus.put(rs.getString("s"), rs.getInt("n")); }, day);

        List<TechnicianDay> techs = jdbc.query("""
                SELECT t.code, t.full_name, count(o.id) AS orders, count(o.id) FILTER (WHERE o.status = 'finalized') AS done,
                       (SELECT round(avg(r.stars), 1) FROM operations.service_rating r JOIN operations.service_order x ON x.id = r.order_id
                          WHERE x.technician_id = t.id AND r.rated_at >= now() - interval '90 days') AS rating,
                       (SELECT count(*) FROM operations.service_rating r JOIN operations.service_order x ON x.id = r.order_id
                          WHERE x.technician_id = t.id AND r.rated_at >= now() - interval '90 days') AS ratings
                FROM operations.technician t
                LEFT JOIN operations.service_order o ON o.technician_id = t.id AND o.scheduled_date = ? AND o.status <> 'cancelled'
                GROUP BY t.id, t.code, t.full_name ORDER BY orders DESC, t.code""",
                (rs, i) -> new TechnicianDay(rs.getString("code"), rs.getString("full_name"), rs.getInt("orders"), rs.getInt("done"),
                        rs.getObject("rating") == null ? null : rs.getDouble("rating"), rs.getInt("ratings")), day);

        int unassigned = count("SELECT count(*) FROM operations.service_order WHERE technician_id IS NULL AND status = 'scheduled' AND scheduled_date >= ?", day);
        int monthScheduled = count("SELECT count(*) FROM operations.service_order WHERE scheduled_date BETWEEN ? AND ? AND status <> 'cancelled'", first, last);
        int monthFinalized = count("SELECT count(*) FROM operations.service_order WHERE scheduled_date BETWEEN ? AND ? AND status = 'finalized'", first, last);

        Map<String, Integer> alerts = new LinkedHashMap<>(Map.of("HIGH", 0, "MEDIUM", 0, "LOW", 0));
        jdbc.query("SELECT upper(severity) AS s, count(*) AS n FROM operations.alert WHERE status <> 'resolved' GROUP BY severity",
                rs -> { alerts.put(rs.getString("s"), rs.getInt("n")); });
        int overdue = count("SELECT count(*) FROM operations.alert WHERE status <> 'resolved' AND due_at < now()");

        // RN-OPS-02: CAP vencido o por vencer (el mas reciente de cada tecnico)
        List<Map<String, Object>> licenses = jdbc.queryForList("""
                SELECT t.code, t.full_name AS "fullName", l.expires_on AS "expiresOn", (l.expires_on < ?) AS expired
                FROM operations.technician t
                JOIN LATERAL (SELECT expires_on FROM operations.license WHERE technician_id = t.id ORDER BY expires_on DESC LIMIT 1) l ON true
                WHERE l.expires_on <= ? ORDER BY l.expires_on""", day, Date.valueOf(today.plusDays(LICENSE_WARNING_DAYS)));

        int lowStock = count("""
                SELECT count(*) FROM operations.product p
                WHERE COALESCE((SELECT sum(stock) FROM operations.product_lot l WHERE l.product_id = p.id AND l.expires_on >= ?), 0) < p.min_stock""", day);

        // Tendencia de capturas de los ultimos 6 meses (insectos en UV/TP, roedores en EC)
        List<MonthCaptures> captures = jdbc.query("""
                SELECT to_char(date_trunc('month', o.scheduled_date), 'YYYY-MM') AS m,
                       sum(COALESCE((i.data->>'flies')::int, 0) + COALESCE((i.data->>'mosquitoes')::int, 0) + COALESCE((i.data->>'moths')::int, 0) + COALESCE((i.data->>'midges')::int, 0)
                         + COALESCE((i.data->>'wasps')::int, 0) + COALESCE((i.data->>'cockroaches')::int, 0) + COALESCE((i.data->>'ants')::int, 0)
                         + COALESCE((i.data->>'spiders')::int, 0) + COALESCE((i.data->>'others')::int, 0)) AS insects,
                       count(*) FILTER (WHERE i.data->>'rodentCaptured' = 'true') AS rodents
                FROM operations.inspection i JOIN operations.service_order o ON o.id = i.order_id
                WHERE o.scheduled_date >= ? GROUP BY 1 ORDER BY 1""",
                (rs, i) -> new MonthCaptures(rs.getString("m"), rs.getInt("insects"), rs.getInt("rodents")),
                Date.valueOf(month.minusMonths(5).atDay(1)));

        List<RangeCount> uvRanges = RangeCount.of(jdbc, "o.scheduled_date BETWEEN ? AND ?", first, last);
        return new Dashboard(today, byStatus, techs, unassigned, monthScheduled, monthFinalized, alerts, overdue, licenses, lowStock, captures, uvRanges);
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
