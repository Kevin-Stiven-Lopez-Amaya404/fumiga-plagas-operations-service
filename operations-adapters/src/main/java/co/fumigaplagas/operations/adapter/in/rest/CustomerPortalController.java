package co.fumigaplagas.operations.adapter.in.rest;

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
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;

    public CustomerPortalController(ScheduleOrdersUseCase orders, ManageAlerts alerts, JdbcTemplate jdbc, TransactionTemplate tx,
                                    Clock operationsClock) {
        this.orders = orders;
        this.alerts = alerts;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = operationsClock;
    }

    /** Servicios de los ultimos 6 meses y los proximos 2, los mas recientes primero. */
    @GetMapping("/services")
    public List<ServiceOrder> services(@AuthenticationPrincipal AuthUser user) {
        LocalDate today = LocalDate.now(clock);
        return orders.search(new OrderRepository.Filter(today.minusMonths(6), today.plusMonths(2), null, null, customer(user), false)).stream()
                .filter(o -> o.status() != ServiceOrder.Status.CANCELLED && user.canSee(o.siteId()))
                .sorted(Comparator.comparing(ServiceOrder::date).reversed()).toList();
    }

    @GetMapping("/services/{id}")
    public OrderDetail service(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id) {
        OrderDetail d = orders.detail(id);
        if (!d.order().customerId().equals(customer(user)) || !user.canSee(d.order().siteId())) throw OperationsException.notFound("OPS_ORDER_NOT_FOUND", "Orden no encontrada");
        return d;
    }

    public record SiteIndicator(UUID siteId, String siteName, int stations, int services, int insects, int rodents) {}

    public record MonthIndicator(String month, int insects, int rodents) {}

    public record Indicators(int servicesThisMonth, int servicesFinalizedThisMonth, int openAlerts, List<SiteIndicator> sites,
                             List<MonthIndicator> months) {}

    /** HU-CLI-005: capturas por sede y por mes (ultimos 6 meses), servicios del mes y alertas abiertas. */
    @GetMapping("/indicators")
    public Indicators indicators(@AuthenticationPrincipal AuthUser user) {
        UUID c = customer(user);
        UUID[] allowed = user.siteIds().toArray(new UUID[0]); // RN-IAM-02
        LocalDate today = LocalDate.now(clock);
        YearMonth month = YearMonth.from(today);
        Date since = Date.valueOf(month.minusMonths(5).atDay(1));
        String insects = "COALESCE((i.data->>'flies')::int,0)+COALESCE((i.data->>'mosquitoes')::int,0)+COALESCE((i.data->>'moths')::int,0)"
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
        return new Indicators(scheduled, finalized, open, sites, months);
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
