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

    /** FMP-SST-F-037: ademas de dosis (quantity) y sitio (area), organismo objetivo, metodo y tipo de control. */
    void insertApplication(UUID id, UUID orderId, UUID lotId, BigDecimal quantity, String area, String targetPest, String method,
                           String controlType, Instant recordedAt);

    void setNoApplication(UUID orderId);

    void upsertSignature(UUID id, UUID orderId, String signer, String signerName, String signerRole, String signerDocument, String svgPath,
                         Instant signedAt);

    /** FMP-SST-F-037: percepcion de infestacion (HIGH|MEDIUM|LOW|NONE) y hallazgos generales de la visita. */
    void saveFindings(UUID orderId, String infestationLevel, String findings);

    Visit visit(UUID orderId);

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

    record ApplicationRecord(UUID id, String productName, String activeIngredient, String registryNumber, String lotNumber, BigDecimal quantity,
                             String unit, String area, String targetPest, String method, String controlType) {}

    record SignatureRecord(String signer, String signerName, String signerRole, String signerDocument, String svgPath, Instant signedAt) {}

    /** Datos de la visita para el formato FMP-SST-F-037: percepcion, hallazgos y hora real de inicio y cierre. */
    record Visit(String infestationLevel, String findings, Instant startedAt, Instant finalizedAt) {}

    record PhotoRecord(UUID id, UUID stationId, Instant takenAt) {}
}
