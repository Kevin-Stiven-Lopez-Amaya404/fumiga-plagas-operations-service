package co.fumigaplagas.operations.application.port.in;

import co.fumigaplagas.operations.domain.model.ServiceOrder;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** App del tecnico: HU-TEC-002..009 con sincronizacion idempotente (ADR-003). */
public interface FieldWorkUseCase {

    /** Ordenes del tecnico en el rango (hoy y manana al iniciar el dia) + lotes utilizables para registrar aplicaciones. */
    FieldDay myOrders(UUID technicianId, LocalDate from, LocalDate to);

    /** Procesa UN elemento de la cola del telefono. El adaptador abre una transaccion por elemento. */
    SyncResult syncOne(UUID technicianId, SyncItem item);

    void addPhoto(UUID technicianId, UUID orderId, UUID photoId, UUID stationId, Instant takenAt, byte[] content, String contentType);

    byte[] photo(UUID orderId, UUID photoId);

    record FieldDay(List<ServiceOrder> orders, List<LotOption> lots) {}

    record LotOption(UUID lotId, UUID productId, String productName, String registryNumber, String lotNumber, String unit,
                     LocalDate expiresOn, BigDecimal stock) {}

    /** type: START | INSPECTION | SKIP_STATION | APPLICATION | NO_APPLICATION | SIGNATURE | FINALIZE */
    record SyncItem(UUID clientId, String type, UUID orderId, Map<String, Object> payload, Instant deviceTime) {}

    /** result: ACCEPTED | DUPLICATE | REJECTED */
    record SyncResult(UUID clientId, String result, String reason) {}
}
