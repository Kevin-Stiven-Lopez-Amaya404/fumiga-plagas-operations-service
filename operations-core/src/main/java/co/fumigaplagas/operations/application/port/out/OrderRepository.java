package co.fumigaplagas.operations.application.port.out;

import co.fumigaplagas.operations.domain.model.ServiceOrder;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository {
    /** Siguiente codigo OS-AAAA-NNN (secuencia en BD: unico aun con usuarios concurrentes). */
    String nextCode(int year);

    void insert(ServiceOrder order);

    /** Persiste estado, asignacion, fecha/franja y motivo de cancelacion. */
    void update(ServiceOrder order);

    Optional<ServiceOrder> findById(UUID id);

    /** Ordenes activas (no canceladas) de un tecnico en un dia: RN-OPS-03. */
    List<ServiceOrder> activeOfTechnicianOn(UUID technicianId, LocalDate date);

    List<ServiceOrder> search(Filter filter);

    /** Cobro por servicio (2026-12-13): valor antes de IVA, fuera de ServiceOrder para que no llegue al tecnico. null = sin valor. */
    Long priceOf(UUID orderId);

    void setPrice(UUID orderId, Long priceCop);

    record Filter(LocalDate from, LocalDate to, ServiceOrder.Status status, UUID technicianId, UUID customerId, boolean unassignedOnly) {}
}
