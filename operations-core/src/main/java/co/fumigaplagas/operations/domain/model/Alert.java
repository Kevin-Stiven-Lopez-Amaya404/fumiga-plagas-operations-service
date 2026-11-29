package co.fumigaplagas.operations.domain.model;

import co.fumigaplagas.operations.domain.OperationsException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** Alerta de plagas en una sede (HU-ADM-012). Ciclo: OPEN -> SCHEDULED (visita correctiva) -> RESOLVED. */
public record Alert(UUID id, String code, UUID customerId, UUID siteId, String customerName, String siteName, UUID orderId,
                    UUID stationId, String stationCode, Type type, Severity severity, String title, String description,
                    Status status, UUID correctiveOrderId, Instant createdAt, Instant dueAt, Instant resolvedAt,
                    String resolutionNote) {

    public enum Type { RODENT_CAPTURED, STRUCTURAL_BREACH, HIGH_BAIT_CONSUMPTION, HIGH_CAPTURES, STATION_DAMAGED, STATION_MISSING, LAMP_FAILURE, STATION_NOT_INSPECTED, MANUAL, CUSTOMER_REQUEST }

    /** RN-OPS-13: plazo de atencion segun la severidad. */
    public enum Severity {
        HIGH(Duration.ofHours(24)), MEDIUM(Duration.ofHours(72)), LOW(Duration.ofDays(7));

        public final Duration sla;

        Severity(Duration sla) {
            this.sla = sla;
        }
    }

    public enum Status { OPEN, SCHEDULED, RESOLVED }

    public boolean isOverdue(Instant now) {
        return status != Status.RESOLVED && now.isAfter(dueAt);
    }

    public Alert scheduled(UUID correctiveOrder) {
        if (status == Status.RESOLVED) throw OperationsException.conflict("OPS_ALERT_RESOLVED", "La alerta " + code + " ya esta resuelta");
        return new Alert(id, code, customerId, siteId, customerName, siteName, orderId, stationId, stationCode, type, severity, title,
                description, Status.SCHEDULED, correctiveOrder, createdAt, dueAt, null, null);
    }

    public Alert resolved(String note, Instant at) {
        if (status == Status.RESOLVED) throw OperationsException.conflict("OPS_ALERT_RESOLVED", "La alerta " + code + " ya esta resuelta");
        if (note == null || note.isBlank()) throw OperationsException.invalid("OPS_ALERT_NOTE", "Indica como se resolvio la alerta");
        return new Alert(id, code, customerId, siteId, customerName, siteName, orderId, stationId, stationCode, type, severity, title,
                description, Status.RESOLVED, correctiveOrderId, createdAt, dueAt, at, note.trim());
    }

    /** Lo que propone la regla antes de tener id y codigo. */
    public record Draft(UUID stationId, String stationCode, Type type, Severity severity, String title, String description) {}
}
