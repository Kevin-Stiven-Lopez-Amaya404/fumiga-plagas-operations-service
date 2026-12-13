package co.fumigaplagas.operations.adapter.in.rest;

import co.fumigaplagas.operations.domain.model.SurveyAspects;
import co.fumigaplagas.operations.application.port.in.FieldWorkUseCase;
import co.fumigaplagas.operations.application.port.in.ScheduleOrdersUseCase;
import co.fumigaplagas.operations.application.port.in.ScheduleOrdersUseCase.OrderDetail;
import co.fumigaplagas.operations.application.port.out.OrderRepository;
import co.fumigaplagas.operations.application.usecase.ManageAlerts;
import co.fumigaplagas.operations.domain.OperationsException;
import co.fumigaplagas.operations.domain.model.Alert;
import co.fumigaplagas.operations.domain.model.ServiceOrder;
import co.fumigaplagas.platform.security.AuthUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Portal del cliente en la app (solo CUSTOMER, siempre limitado a SU empresa, RN-IAM-02):
 * HU-CLI-002 servicios y detalle, HU-CLI-005 indicadores, HU-CLI-004/006 pedir una revision o un servicio.
 * Ademas, solo las sedes asignadas al usuario (claim "sites" del JWT).
 */
@RestController
@RequestMapping("/api/v1/me")
public class CustomerPortalController {
    private final ScheduleOrdersUseCase orders;
    private final ManageAlerts alerts;
    private final FieldWorkUseCase field;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;

    public CustomerPortalController(ScheduleOrdersUseCase orders, ManageAlerts alerts, FieldWorkUseCase field, JdbcTemplate jdbc, TransactionTemplate tx,
                                    Clock operationsClock) {
        this.orders = orders;
        this.alerts = alerts;
        this.field = field;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = operationsClock;
    }

    /** Servicios de los ultimos 6 meses y los proximos 2, los mas recientes primero. */
    /** La orden tal cual (mismo JSON de siempre) mas el nombre del tecnico asignado (Stitch "Mis servicios": "Tecnico: ..."). */
    public record PortalService(@com.fasterxml.jackson.annotation.JsonUnwrapped ServiceOrder order, String technicianName) {}

    @GetMapping("/services")
    public List<PortalService> services(@AuthenticationPrincipal AuthUser user) {
        LocalDate today = LocalDate.now(clock);
        Map<UUID, String> names = new java.util.HashMap<>();
        jdbc.query("SELECT id, full_name FROM operations.technician", rs -> { names.put(rs.getObject("id", UUID.class), rs.getString("full_name")); });
        return orders.search(new OrderRepository.Filter(today.minusMonths(6), today.plusMonths(2), null, null, customer(user), false)).stream()
                .filter(o -> o.status() != ServiceOrder.Status.CANCELLED && user.canSee(o.siteId()))
                .sorted(Comparator.comparing(ServiceOrder::date).reversed())
                .map(o -> new PortalService(o, o.technicianId() == null ? null : names.get(o.technicianId()))).toList();
    }

    @GetMapping("/services/{id}")
    public OrderDetail service(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id) {
        OrderDetail d = orders.detail(id);
        if (!d.order().customerId().equals(customer(user)) || !user.canSee(d.order().siteId())) throw OperationsException.notFound("OPS_ORDER_NOT_FOUND", "Orden no encontrada");
        return d;
    }

    /** Fotos del servicio para el cliente (evidencia de su propia orden). */
    @GetMapping("/services/{id}/photos/{photoId}")
    public ResponseEntity<byte[]> photo(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id, @PathVariable UUID photoId) {
        service(user, id); // 404 si la orden no es de su empresa o de una sede que no puede ver
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).body(field.photo(id, photoId));
    }

    public record SiteIndicator(UUID siteId, String siteName, int stations, int services, int insects, int rodents) {}

    public record MonthIndicator(String month, int insects, int rodents) {}

    /** Capturas de una especie este mes y el anterior (Stitch "Capturas del mes por especie"). */
    public record SpeciesIndicator(String key, int thisMonth, int lastMonth) {}

    public record Indicators(int servicesThisMonth, int servicesFinalizedThisMonth, int openAlerts, List<SiteIndicator> sites,
                             List<MonthIndicator> months, List<SpeciesIndicator> species, Integer baitAvgPct,
                             List<DashboardController.RangeCount> uvRanges) {}

    private static final List<String> SPECIES = List.of("flies", "mosquitoes", "midges", "moths", "wasps", "cockroaches", "ants", "spiders", "others");

    /** HU-CLI-005: capturas por sede y por mes (ultimos 6 meses), servicios del mes y alertas abiertas. */
    @GetMapping("/indicators")
    public Indicators indicators(@AuthenticationPrincipal AuthUser user, @RequestParam(required = false) UUID siteId) {
        UUID c = customer(user);
        if (siteId != null && !user.canSee(siteId)) throw OperationsException.notFound("OPS_SITE_NOT_FOUND", "Sede no encontrada");
        UUID[] allowed = siteId != null ? new UUID[] {siteId} : user.siteIds().toArray(new UUID[0]); // RN-IAM-02
        LocalDate today = LocalDate.now(clock);
        YearMonth month = YearMonth.from(today);
        Date since = Date.valueOf(month.minusMonths(5).atDay(1));
        String insects = "COALESCE((i.data->>'flies')::int,0)+COALESCE((i.data->>'mosquitoes')::int,0)+COALESCE((i.data->>'moths')::int,0)+COALESCE((i.data->>'midges')::int,0)"
                + "+COALESCE((i.data->>'wasps')::int,0)+COALESCE((i.data->>'cockroaches')::int,0)+COALESCE((i.data->>'ants')::int,0)"
                + "+COALESCE((i.data->>'spiders')::int,0)+COALESCE((i.data->>'others')::int,0)";
        List<SiteIndicator> sites = jdbc.query("""
                SELECT o.site_id, max(o.site_name) AS site_name,
                       (SELECT count(*) FROM operations.order_station s WHERE s.order_id = (SELECT id FROM operations.service_order x
                          WHERE x.site_id = o.site_id ORDER BY x.scheduled_date DESC LIMIT 1)) AS stations,
                       count(DISTINCT o.id) FILTER (WHERE o.status = 'finalized') AS services,
                       COALESCE(sum(%s), 0) AS insects, count(i.id) FILTER (WHERE i.data->>'rodentCaptured' = 'true') AS rodents
                FROM operations.service_order o LEFT JOIN operations.inspection i ON i.order_id = o.id
                WHERE o.customer_id = ? AND o.site_id = ANY (?) AND o.scheduled_date >= ? AND o.status <> 'cancelled'
                GROUP BY o.site_id ORDER BY site_name""".formatted(insects),
                (rs, n) -> new SiteIndicator(rs.getObject("site_id", UUID.class), rs.getString("site_name"), rs.getInt("stations"),
                        rs.getInt("services"), rs.getInt("insects"), rs.getInt("rodents")), c, allowed, since);
        List<MonthIndicator> months = jdbc.query("""
                SELECT to_char(date_trunc('month', o.scheduled_date), 'YYYY-MM') AS m, COALESCE(sum(%s), 0) AS insects,
                       count(*) FILTER (WHERE i.data->>'rodentCaptured' = 'true') AS rodents
                FROM operations.inspection i JOIN operations.service_order o ON o.id = i.order_id
                WHERE o.customer_id = ? AND o.site_id = ANY (?) AND o.scheduled_date >= ? GROUP BY 1 ORDER BY 1""".formatted(insects),
                (rs, n) -> new MonthIndicator(rs.getString("m"), rs.getInt("insects"), rs.getInt("rodents")), c, allowed, since);
        Integer scheduled = jdbc.queryForObject("SELECT count(*) FROM operations.service_order WHERE customer_id = ? AND site_id = ANY (?) AND scheduled_date BETWEEN ? AND ? AND status <> 'cancelled'",
                Integer.class, c, allowed, Date.valueOf(month.atDay(1)), Date.valueOf(month.atEndOfMonth()));
        Integer finalized = jdbc.queryForObject("SELECT count(*) FROM operations.service_order WHERE customer_id = ? AND site_id = ANY (?) AND scheduled_date BETWEEN ? AND ? AND status = 'finalized'",
                Integer.class, c, allowed, Date.valueOf(month.atDay(1)), Date.valueOf(month.atEndOfMonth()));
        Integer open = jdbc.queryForObject("SELECT count(*) FROM operations.alert WHERE customer_id = ? AND site_id = ANY (?) AND status <> 'resolved'", Integer.class, c, allowed);
        Date thisStart = Date.valueOf(month.atDay(1));
        Date prevStart = Date.valueOf(month.minusMonths(1).atDay(1));
        List<SpeciesIndicator> species = jdbc.query("""
                SELECT k, COALESCE(sum(COALESCE((i.data->>k)::int, 0)) FILTER (WHERE o.scheduled_date >= ?), 0) AS cur,
                          COALESCE(sum(COALESCE((i.data->>k)::int, 0)) FILTER (WHERE o.scheduled_date < ?), 0) AS prev
                FROM operations.inspection i JOIN operations.service_order o ON o.id = i.order_id
                CROSS JOIN unnest(?::text[]) AS k
                WHERE o.customer_id = ? AND o.site_id = ANY (?) AND o.scheduled_date >= ? AND o.scheduled_date <= ?
                GROUP BY k""",
                (rs, n) -> new SpeciesIndicator(rs.getString("k"), rs.getInt("cur"), rs.getInt("prev")),
                thisStart, thisStart, SPECIES.toArray(new String[0]), c, allowed, prevStart, Date.valueOf(month.atEndOfMonth()));
        Map<String, Object> rodents = jdbc.queryForMap("""
                SELECT count(*) FILTER (WHERE o.scheduled_date >= ? AND i.data->>'rodentCaptured' = 'true') AS cur,
                       count(*) FILTER (WHERE o.scheduled_date < ? AND i.data->>'rodentCaptured' = 'true') AS prev,
                       round(avg((i.data->>'baitConsumptionPct')::int) FILTER (WHERE o.scheduled_date >= ? AND i.data->>'baitConsumptionPct' IS NOT NULL)) AS bait
                FROM operations.inspection i JOIN operations.service_order o ON o.id = i.order_id
                WHERE o.customer_id = ? AND o.site_id = ANY (?) AND o.scheduled_date >= ? AND o.scheduled_date <= ?""",
                thisStart, thisStart, thisStart, c, allowed, prevStart, Date.valueOf(month.atEndOfMonth()));
        List<SpeciesIndicator> all = new java.util.ArrayList<>(SPECIES.stream()
                .map(k -> species.stream().filter(s -> s.key().equals(k)).findFirst().orElse(new SpeciesIndicator(k, 0, 0))).toList());
        all.add(new SpeciesIndicator("rodents", ((Number) rodents.get("cur")).intValue(), ((Number) rodents.get("prev")).intValue()));
        Integer bait = rodents.get("bait") == null ? null : ((Number) rodents.get("bait")).intValue();
        var uvRanges = DashboardController.RangeCount.of(jdbc, "o.customer_id = ? AND o.site_id = ANY (?) AND o.scheduled_date >= ?", c, allowed, thisStart);
        return new Indicators(scheduled, finalized, open, sites, months, all, bait, uvRanges);
    }

    public record Rating(int stars, String comment, List<String> liked, List<String> improve, java.time.Instant ratedAt) {}

    public record RatingDto(@jakarta.validation.constraints.Min(1) @jakarta.validation.constraints.Max(5) int stars,
                            @jakarta.validation.constraints.Size(max = 500) String comment,
                            @jakarta.validation.constraints.Size(max = 5) List<String> liked, @jakarta.validation.constraints.Size(max = 5) List<String> improve) {}

    /** Calificacion que el cliente dio a un servicio (404 si aun no lo califica). */
    @GetMapping("/services/{id}/rating")
    public ResponseEntity<Rating> rating(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id) {
        service(user, id);
        List<Rating> r = jdbc.query("SELECT stars, comment, liked, improve, rated_at FROM operations.service_rating WHERE order_id = ?",
                (rs, n) -> new Rating(rs.getInt("stars"), rs.getString("comment"), SurveyAspects.parse(rs.getString("liked")),
                        SurveyAspects.parse(rs.getString("improve")), rs.getTimestamp("rated_at").toInstant()), id);
        return r.isEmpty() ? ResponseEntity.notFound().build() : ResponseEntity.ok(r.get(0));
    }

    /** El cliente califica un servicio finalizado, una sola vez (1 a 5 y comentario opcional). */
    @PostMapping("/services/{id}/rating")
    public ResponseEntity<Rating> rate(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id, @Valid @RequestBody RatingDto r) {
        OrderDetail d = service(user, id);
        if (d.order().status() != ServiceOrder.Status.FINALIZED) throw OperationsException.invalid("OPS_RATING_NOT_FINALIZED", "Solo se califica un servicio finalizado");
        String comment = r.comment() == null || r.comment().isBlank() ? null : r.comment().trim();
        String liked = SurveyAspects.normalize(r.liked()), improve = SurveyAspects.normalize(r.improve());
        int n = jdbc.update("""
                INSERT INTO operations.service_rating (order_id, stars, comment, liked, improve, rated_by) VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (order_id) DO NOTHING""", id, r.stars(), comment, liked, improve, user.userId());
        if (n == 0) throw OperationsException.conflict("OPS_RATING_EXISTS", "Este servicio ya fue calificado");
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new Rating(r.stars(), comment, SurveyAspects.parse(liked), SurveyAspects.parse(improve), clock.instant()));
    }

    public record RequestBodyDto(@NotNull UUID siteId, @NotBlank String title, String description, boolean urgent) {}

    /** HU-CLI-004 / HU-CLI-006: el cliente pide una revision o un servicio. Llega al administrador como alerta. */
    @PostMapping("/alerts")
    public ResponseEntity<Alert> request(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody RequestBodyDto r) {
        UUID c = customer(user);
        if (!user.canSee(r.siteId())) throw OperationsException.invalid("OPS_SITE_NOT_YOURS", "Esa sede no esta asignada a tu usuario");
        // La sede tiene que ser de su empresa: se valida con sus propias ordenes (operations no lee el esquema customers).
        List<Map<String, Object>> site = jdbc.queryForList(
                "SELECT customer_name, site_name FROM operations.service_order WHERE customer_id = ? AND site_id = ? ORDER BY scheduled_date DESC LIMIT 1",
                c, r.siteId());
        if (site.isEmpty()) throw OperationsException.invalid("OPS_SITE_NOT_YOURS", "Esa sede no pertenece a tu empresa");
        Alert a = tx.execute(s -> alerts.createManual(new ManageAlerts.ManualCommand(c, r.siteId(), (String) site.get(0).get("customer_name"),
                (String) site.get(0).get("site_name"), r.urgent() ? Alert.Severity.HIGH : Alert.Severity.MEDIUM, r.title(), r.description()),
                Alert.Type.CUSTOMER_REQUEST));
        return ResponseEntity.status(HttpStatus.CREATED).body(a);
    }

    private static UUID customer(AuthUser user) {
        if (user == null || user.customerId() == null) throw new AccessDeniedException("Solo para clientes");
        return user.customerId();
    }
}
