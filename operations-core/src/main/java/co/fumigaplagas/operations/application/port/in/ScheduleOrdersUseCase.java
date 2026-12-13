package co.fumigaplagas.operations.application.port.in;

import co.fumigaplagas.operations.application.port.out.FieldRecords.ApplicationRecord;
import co.fumigaplagas.operations.application.port.out.FieldRecords.Visit;
import co.fumigaplagas.operations.application.port.out.FieldRecords.InspectionRecord;
import co.fumigaplagas.operations.application.port.out.FieldRecords.PhotoRecord;
import co.fumigaplagas.operations.application.port.out.FieldRecords.SignatureRecord;
import co.fumigaplagas.operations.application.port.out.OrderRepository;
import co.fumigaplagas.operations.domain.model.Recurrence;
import co.fumigaplagas.operations.domain.model.ServiceOrder;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** HU-ADM-008 (crear con recurrencia), HU-ADM-009 (ver/filtrar/detalle), HU-ADM-010 (asignar/reprogramar en la agenda). */
public interface ScheduleOrdersUseCase {

    List<ServiceOrder> create(CreateCommand command);

    ServiceOrder assign(UUID orderId, UUID technicianId, LocalDate date, LocalTime slotStart, LocalTime slotEnd);

    ServiceOrder cancel(UUID orderId, String reason);

    List<ServiceOrder> search(OrderRepository.Filter filter);

    OrderDetail detail(UUID orderId);

    /** Valor del servicio; cancelada nunca (OPS_PRICE_LOCKED). Ya cobrada: billing solo cobra de nuevo si se anulo la cuenta. */
    OrderDetail setPrice(UUID orderId, long priceCop);

    /** stationIds null = todas las estaciones activas de la sede. until null con ONCE; con recurrencia, null = fin del contrato. */
    record CreateCommand(UUID customerId, UUID siteId, String serviceType, LocalDate date, LocalTime slotStart,
                         LocalTime slotEnd, UUID technicianId, Recurrence.Frequency recurrence, LocalDate until,
                         List<UUID> stationIds, List<PlannedProductInput> products, Long priceCop) {}

    record PlannedProductInput(UUID productId, String dose) {}

    record OrderDetail(ServiceOrder order, List<InspectionRecord> inspections, Map<UUID, String> skippedStations,
                       List<ApplicationRecord> applications, List<SignatureRecord> signatures, List<PhotoRecord> photos,
                       List<String> missingToFinalize, Visit visit, Long priceCop) {}
}
