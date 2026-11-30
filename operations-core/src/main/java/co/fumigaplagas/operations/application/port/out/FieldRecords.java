package co.fumigaplagas.operations.application.port.out;

import co.fumigaplagas.operations.domain.model.OrderProgress;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Registros de campo de una orden (inspecciones, aplicaciones, firmas, fotos) y recibos de sincronizacion. */
public interface FieldRecords {
    Optional<String> receiptResult(UUID clientId);

    void saveReceipt(UUID clientId, UUID technicianId, String type, String result, String reason);

    /** Una inspeccion por estacion: si el tecnico la corrige, se reemplaza. */
    void upsertInspection(UUID id, UUID orderId, UUID stationId, String stationType, Map<String, Object> data,
                          String observation, Instant recordedAt);

    void skipStation(UUID orderId, UUID stationId, String reason);

    void insertApplication(UUID id, UUID orderId, UUID lotId, BigDecimal quantity, String area, Instant recordedAt);

    void setNoApplication(UUID orderId);

    void upsertSignature(UUID id, UUID orderId, String signer, String signerName, String signerRole, String svgPath, Instant signedAt);

    void insertPhoto(UUID id, UUID orderId, UUID stationId, String objectKey, String contentType, Instant takenAt);

    Optional<String> photoKey(UUID orderId, UUID photoId);

    void markTimestamps(UUID orderId, boolean started, boolean finalized);

    OrderProgress progress(UUID orderId);

    List<InspectionRecord> inspections(UUID orderId);

    List<ApplicationRecord> applications(UUID orderId);

    List<SignatureRecord> signatures(UUID orderId);

    List<PhotoRecord> photos(UUID orderId);

    Map<UUID, String> skipped(UUID orderId);

    record InspectionRecord(UUID id, UUID stationId, String stationType, Map<String, Object> data, String observation, Instant recordedAt) {}

    record ApplicationRecord(UUID id, String productName, String registryNumber, String lotNumber, BigDecimal quantity, String unit, String area) {}

    record SignatureRecord(String signer, String signerName, String signerRole, String svgPath, Instant signedAt) {}

    record PhotoRecord(UUID id, UUID stationId, Instant takenAt) {}
}
