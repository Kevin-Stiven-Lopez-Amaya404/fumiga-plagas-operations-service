package co.fumigaplagas.operations.domain.model;

import co.fumigaplagas.operations.domain.OperationsException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * Orden de servicio. Ciclo de vida (docs/02-domain): SCHEDULED -> EN_ROUTE -> IN_PROGRESS -> FINALIZED; CANCELLED desde
 * SCHEDULED/EN_ROUTE. Guarda una copia de los datos de la sede y del alcance (ADR-003: el tecnico trabaja sin conexion).
 */
public record ServiceOrder(UUID id, String code, UUID customerId, UUID siteId, SiteSnapshot site, String serviceType,
                           LocalDate date, LocalTime slotStart, LocalTime slotEnd, UUID technicianId, Status status,
                           String cancelReason, UUID recurrenceGroupId, List<ScopeStation> scope,
                           List<PlannedProduct> plannedProducts) {

    public enum Status { SCHEDULED, EN_ROUTE, IN_PROGRESS, FINALIZED, CANCELLED }

    public record SiteSnapshot(String customerName, String siteName, String siteAddress, String contactName, String contactPhone) {}

    public record ScopeStation(UUID stationId, String type, String code, String zone, String qrCode) {}

    public record PlannedProduct(UUID productId, String name, String dose) {}

    public ServiceOrder {
        if (slotStart == null || slotEnd == null || !slotEnd.isAfter(slotStart)) {
            throw OperationsException.invalid("OPS_ORDER_SLOT", "La franja debe terminar despues de empezar");
        }
        if (scope == null || scope.isEmpty()) {
            throw OperationsException.invalid("OPS_ORDER_SCOPE", "La orden necesita al menos una estacion en su alcance");
        }
        scope = List.copyOf(scope);
        plannedProducts = plannedProducts == null ? List.of() : List.copyOf(plannedProducts);
    }

    /** Solo se reasigna o reprograma lo que aun no empezo. */
    public boolean isPlannable() {
        return status == Status.SCHEDULED || status == Status.EN_ROUTE;
    }

    public ServiceOrder assign(UUID technician, LocalDate newDate, LocalTime start, LocalTime end) {
        if (!isPlannable()) {
            throw OperationsException.conflict("OPS_ORDER_NOT_PLANNABLE", "La orden " + code + " ya no se puede reprogramar (" + status + ")");
        }
        return new ServiceOrder(id, code, customerId, siteId, site, serviceType, newDate, start, end, technician,
                Status.SCHEDULED, null, recurrenceGroupId, scope, plannedProducts);
    }

    public ServiceOrder cancel(String reason) {
        if (!isPlannable()) throw OperationsException.conflict("OPS_ORDER_NOT_CANCELLABLE", "La orden " + code + " no se puede cancelar (" + status + ")");
        if (reason == null || reason.isBlank()) throw OperationsException.invalid("OPS_CANCEL_REASON", "Indica el motivo de la cancelacion");
        return withStatus(Status.CANCELLED, reason.trim());
    }

    /** El tecnico sale hacia la sede ("Voy en camino"): empieza el seguimiento en vivo. Reintentar no es error. */
    public ServiceOrder enRoute(UUID technician) {
        requireAssignedTo(technician);
        if (status == Status.EN_ROUTE || status == Status.IN_PROGRESS) return this;
        if (status != Status.SCHEDULED) throw OperationsException.conflict("OPS_ORDER_NOT_STARTABLE", "La orden " + code + " no se puede iniciar (" + status + ")");
        return withStatus(Status.EN_ROUTE, null);
    }

    /** El tecnico asignado inicia la orden (HU-TEC-003). Reintentar sobre una orden ya iniciada no es error. */
    public ServiceOrder start(UUID technician) {
        requireAssignedTo(technician);
        if (status == Status.IN_PROGRESS) return this;
        if (!isPlannable()) throw OperationsException.conflict("OPS_ORDER_NOT_STARTABLE", "La orden " + code + " no se puede iniciar (" + status + ")");
        return withStatus(Status.IN_PROGRESS, null);
    }

    public ServiceOrder finalizeOrder() {
        if (status != Status.IN_PROGRESS) throw OperationsException.conflict("OPS_ORDER_NOT_IN_PROGRESS", "Solo se finaliza una orden en ejecucion");
        return withStatus(Status.FINALIZED, null);
    }

    public void requireAssignedTo(UUID technician) {
        if (technicianId == null || !technicianId.equals(technician)) {
            throw OperationsException.conflict("OPS_ORDER_NOT_YOURS", "La orden " + code + " no esta asignada a este tecnico (requiere revision)");
        }
    }

    public void requireInProgress() {
        if (status != Status.IN_PROGRESS) throw OperationsException.conflict("OPS_ORDER_NOT_IN_PROGRESS", "Inicia la orden " + code + " antes de registrar");
    }

    public ScopeStation station(UUID stationId) {
        return scope.stream().filter(s -> s.stationId().equals(stationId)).findFirst()
                .orElseThrow(() -> OperationsException.invalid("OPS_STATION_NOT_IN_SCOPE", "La estacion no pertenece al alcance de la orden " + code));
    }

    /** RN-OPS-03: dos ordenes del mismo tecnico, el mismo dia, con franjas que se cruzan. */
    public boolean overlaps(ServiceOrder other) {
        return date.equals(other.date) && slotStart.isBefore(other.slotEnd) && other.slotStart.isBefore(slotEnd);
    }

    public boolean isActive() {
        return status != Status.CANCELLED;
    }

    private ServiceOrder withStatus(Status s, String reason) {
        return new ServiceOrder(id, code, customerId, siteId, site, serviceType, date, slotStart, slotEnd, technicianId, s,
                reason, recurrenceGroupId, scope, plannedProducts);
    }
}
