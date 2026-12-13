package co.fumigaplagas.operations.application.usecase;

import co.fumigaplagas.operations.application.port.in.ScheduleOrdersUseCase;
import co.fumigaplagas.operations.application.port.in.ScheduleOrdersUseCase.CreateCommand;
import co.fumigaplagas.operations.application.port.out.AlertRepository;
import co.fumigaplagas.operations.application.port.out.EventPublisher;
import co.fumigaplagas.operations.application.port.out.FieldRecords;
import co.fumigaplagas.operations.application.port.out.OrderFinalizedHook;
import co.fumigaplagas.operations.domain.OperationsException;
import co.fumigaplagas.operations.domain.model.Alert;
import co.fumigaplagas.operations.domain.model.Alert.Draft;
import co.fumigaplagas.operations.domain.model.AlertRules;
import co.fumigaplagas.operations.domain.model.Recurrence;
import co.fumigaplagas.operations.domain.model.ServiceOrder;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** HU-ADM-012 y HU-CLI-004: alertas automaticas y manuales, visita correctiva y cierre. */
public class ManageAlerts implements OrderFinalizedHook {
    private final AlertRepository alerts;
    private final FieldRecords records;
    private final ScheduleOrdersUseCase schedule;
    private final EventPublisher events;
    private final Clock clock;

    public ManageAlerts(AlertRepository alerts, FieldRecords records, ScheduleOrdersUseCase schedule, EventPublisher events, Clock clock) {
        this.alerts = alerts;
        this.records = records;
        this.schedule = schedule;
        this.events = events;
        this.clock = clock;
    }

    /** customerScope != null: un cliente solo ve las alertas de su empresa (RN-IAM-02). */
    public List<Alert> search(AlertRepository.Filter filter, UUID customerScope) {
        return alerts.search(customerScope == null ? filter : new AlertRepository.Filter(filter.status(), filter.severity(), customerScope));
    }

    public Alert get(UUID id, UUID customerScope) {
        return alerts.findById(id).filter(a -> customerScope == null || a.customerId().equals(customerScope))
                .orElseThrow(() -> OperationsException.notFound("OPS_ALERT_NOT_FOUND", "Alerta no encontrada"));
    }

    /**
     * Al finalizar, (1) se levantan las alertas de lo que encontro el tecnico (RN-OPS-08) y
     * (2) si era una visita correctiva (RN-OPS-09), sus alertas quedan resueltas.
     */
    @Override
    public void onFinalized(ServiceOrder order) {
        Instant now = clock.instant();
        for (Alert a : alerts.findByCorrectiveOrder(order.id())) {
            if (a.status() != Alert.Status.RESOLVED) alerts.update(a.resolved("Atendida en la visita correctiva " + order.code(), now));
        }
        Map<UUID, Map<String, Object>> inspections = new HashMap<>();
        records.inspections(order.id()).forEach(i -> inspections.put(i.stationId(), i.data()));
        for (Draft d : AlertRules.evaluate(order, inspections, records.skipped(order.id()))) {
            create(order.customerId(), order.siteId(), order.site().customerName(), order.site().siteName(), order.id(), d);
        }
    }

    public record ManualCommand(UUID customerId, UUID siteId, String customerName, String siteName, Alert.Severity severity,
                                String title, String description) {}

    /** Alerta manual del administrador, o solicitud de revision del cliente (type CUSTOMER_REQUEST). */
    public Alert createManual(ManualCommand c, Alert.Type type) {
        if (c.customerId() == null || c.siteId() == null) throw OperationsException.invalid("OPS_ALERT_SITE", "Indica el cliente y la sede");
        if (c.title() == null || c.title().isBlank()) throw OperationsException.invalid("OPS_ALERT_TITLE", "Describe la alerta en el titulo");
        Alert.Severity severity = c.severity() == null ? Alert.Severity.MEDIUM : c.severity();
        return create(c.customerId(), c.siteId(), nz(c.customerName()), nz(c.siteName()), null,
                new Draft(null, null, type, severity, c.title().trim(), c.description() == null ? null : c.description().trim()));
    }

    /** RN-OPS-09: programa una visita correctiva (una orden normal de la agenda, ligada a la alerta). */
    public ServiceOrder scheduleCorrectiveVisit(UUID alertId, LocalDate date, LocalTime start, LocalTime end, UUID technicianId) {
        Alert alert = get(alertId, null);
        if (alert.status() == Alert.Status.RESOLVED) throw OperationsException.conflict("OPS_ALERT_RESOLVED", "La alerta ya esta resuelta");
        List<UUID> stations = alert.stationId() == null ? null : List.of(alert.stationId());
        ServiceOrder order = schedule.create(new CreateCommand(alert.customerId(), alert.siteId(),
                "Visita correctiva " + alert.code() + ": " + alert.title(), date, start, end, technicianId, Recurrence.Frequency.ONCE, null,
                stations, List.of(), null)).get(0);
        alerts.update(alert.scheduled(order.id()));
        return order;
    }

    public Alert resolve(UUID alertId, String note) {
        Alert resolved = get(alertId, null).resolved(note, clock.instant());
        alerts.update(resolved);
        events.publish("operations.alert.resolved", Map.of("alertId", alertId.toString(), "code", resolved.code(),
                "customerId", resolved.customerId().toString()));
        return resolved;
    }

    private Alert create(UUID customerId, UUID siteId, String customerName, String siteName, UUID orderId, Draft d) {
        Instant now = clock.instant();
        Alert a = new Alert(UUID.randomUUID(), "ALT-%d-%04d".formatted(LocalDate.now(clock).getYear(), alerts.nextSequence()),
                customerId, siteId, customerName, siteName, orderId, d.stationId(), d.stationCode(), d.type(), d.severity(),
                d.title(), d.description(), Alert.Status.OPEN, null, now, now.plus(d.severity().sla), null, null);
        if (alerts.insert(a)) {
            events.publish("operations.alert.created", Map.of("alertId", a.id().toString(), "code", a.code(),
                    "severity", a.severity().name(), "customerId", customerId.toString(), "siteId", siteId.toString(), "title", a.title()));
        }
        return a;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
