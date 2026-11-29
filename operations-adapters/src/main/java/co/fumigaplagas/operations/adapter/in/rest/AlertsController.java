package co.fumigaplagas.operations.adapter.in.rest;

import co.fumigaplagas.operations.application.port.out.AlertRepository;
import co.fumigaplagas.operations.application.usecase.ManageAlerts;
import co.fumigaplagas.operations.domain.model.Alert;
import co.fumigaplagas.operations.domain.model.ServiceOrder;
import co.fumigaplagas.platform.security.AuthUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** HU-ADM-012 (ADMIN) y HU-CLI-004 (CUSTOMER: solo las de su empresa). Errores: OperationsErrors. */
@RestController
@RequestMapping("/api/v1/alerts")
public class AlertsController {
    private final ManageAlerts alerts;
    private final TransactionTemplate tx;
    private final Clock clock;

    public AlertsController(ManageAlerts alerts, TransactionTemplate tx, Clock operationsClock) {
        this.alerts = alerts;
        this.tx = tx;
        this.clock = operationsClock;
    }

    public record AlertView(Alert alert, boolean overdue) {}

    public record ManualRequest(@NotNull UUID customerId, @NotNull UUID siteId, String customerName, String siteName,
                                Alert.Severity severity, @NotBlank String title, String description) {}

    public record VisitRequest(@NotNull LocalDate date, @NotNull LocalTime slotStart, @NotNull LocalTime slotEnd, UUID technicianId) {}

    public record ResolveRequest(@NotBlank String note) {}

    @GetMapping
    public List<AlertView> search(@AuthenticationPrincipal AuthUser user, @RequestParam(required = false) Alert.Status status,
                                  @RequestParam(required = false) Alert.Severity severity, @RequestParam(required = false) UUID customerId) {
        return alerts.search(new AlertRepository.Filter(status, severity, customerId), scope(user)).stream()
                .filter(a -> user == null || user.canSee(a.siteId())) // RN-IAM-02: un cliente, solo sus sedes
                .map(this::view).toList();
    }

    @GetMapping("/{id}")
    public AlertView detail(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id) {
        Alert a = alerts.get(id, scope(user));
        if (user != null && !user.canSee(a.siteId())) throw co.fumigaplagas.operations.domain.OperationsException.notFound("OPS_ALERT_NOT_FOUND", "Alerta no encontrada");
        return view(a);
    }

    @PostMapping
    public ResponseEntity<AlertView> create(@Valid @RequestBody ManualRequest r) {
        Alert a = tx.execute(s -> alerts.createManual(new ManageAlerts.ManualCommand(r.customerId(), r.siteId(), r.customerName(),
                r.siteName(), r.severity(), r.title(), r.description()), Alert.Type.MANUAL));
        return ResponseEntity.status(HttpStatus.CREATED).body(view(a));
    }

    @PostMapping("/{id}/corrective-visit")
    public ResponseEntity<ServiceOrder> correctiveVisit(@PathVariable UUID id, @Valid @RequestBody VisitRequest r) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(tx.execute(s -> alerts.scheduleCorrectiveVisit(id, r.date(), r.slotStart(), r.slotEnd(), r.technicianId())));
    }

    @PostMapping("/{id}/resolve")
    public AlertView resolve(@PathVariable UUID id, @Valid @RequestBody ResolveRequest r) {
        return view(tx.execute(s -> alerts.resolve(id, r.note())));
    }

    private AlertView view(Alert a) {
        return new AlertView(a, a.isOverdue(clock.instant()));
    }

    private static UUID scope(AuthUser user) {
        return user != null && "CUSTOMER".equals(user.role()) ? user.customerId() : null;
    }
}
