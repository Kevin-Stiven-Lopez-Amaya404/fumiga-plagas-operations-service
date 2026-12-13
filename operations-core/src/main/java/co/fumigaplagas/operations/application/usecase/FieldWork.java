package co.fumigaplagas.operations.application.usecase;

import co.fumigaplagas.operations.application.port.in.FieldWorkUseCase;
import co.fumigaplagas.operations.application.port.out.EventPublisher;
import co.fumigaplagas.operations.application.port.out.FieldRecords;
import co.fumigaplagas.operations.application.port.out.FileStorage;
import co.fumigaplagas.operations.application.port.out.OrderFinalizedHook;
import co.fumigaplagas.operations.application.port.out.OrderRepository;
import co.fumigaplagas.operations.application.port.out.ProductRepository;
import co.fumigaplagas.operations.application.port.out.TechnicianRepository;
import co.fumigaplagas.operations.domain.OperationsException;
import co.fumigaplagas.operations.domain.model.InspectionData;
import co.fumigaplagas.operations.domain.model.License;
import co.fumigaplagas.operations.domain.model.Ppe;
import co.fumigaplagas.operations.domain.model.Product;
import co.fumigaplagas.operations.domain.model.ProductLot;
import co.fumigaplagas.operations.domain.model.ServiceOrder;
import co.fumigaplagas.operations.domain.model.ServiceOrder.ScopeStation;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class FieldWork implements FieldWorkUseCase {
    /** RNF-05: las fotos llegan comprimidas (~500 KB); se rechaza lo que pase de 3 MB. */
    static final int MAX_PHOTO_BYTES = 3 * 1024 * 1024;
    private static final Set<String> PHOTO_TYPES = Set.of("image/jpeg", "image/png", "image/webp");
    private static final Set<String> INFESTATION = Set.of("HIGH", "MEDIUM", "LOW", "NONE");

    private final OrderRepository orders;
    private final ProductRepository products;
    private final TechnicianRepository technicians;
    private final FieldRecords records;
    private final FileStorage files;
    private final EventPublisher events;
    private final Clock clock;
    private final OrderFinalizedHook onFinalized;

    public FieldWork(OrderRepository orders, ProductRepository products, TechnicianRepository technicians, FieldRecords records,
                     FileStorage files,
                     EventPublisher events, Clock clock, OrderFinalizedHook onFinalized) {
        this.orders = orders;
        this.products = products;
        this.technicians = technicians;
        this.records = records;
        this.files = files;
        this.events = events;
        this.clock = clock;
        this.onFinalized = onFinalized;
    }

    @Override
    public FieldDay myOrders(UUID technicianId, LocalDate from, LocalDate to) {
        List<ServiceOrder> mine = orders.search(new OrderRepository.Filter(from, to, null, technicianId, null, false)).stream()
                .filter(ServiceOrder::isActive).toList();
        LocalDate today = LocalDate.now(clock);
        List<LotOption> lots = products.findAll().stream()
                .flatMap(p -> products.lotsOf(p.id()).stream()
                        .filter(l -> !l.isExpiredOn(today) && l.stock().signum() > 0)
                        .map(l -> new LotOption(l.id(), p.id(), p.commercialName(), p.registryNumber(), l.lotNumber(),
                                p.unit(), l.expiresOn(), l.stock())))
                .toList();
        Map<UUID, List<String>> ppe = new LinkedHashMap<>();
        for (ServiceOrder o : mine) {
            ppe.put(o.id(), Ppe.forCategories(o.plannedProducts().stream()
                    .map(pp -> products.findById(pp.productId()).map(Product::category).orElse(null)).toList()));
        }
        TechnicianCard me = technicians.findById(technicianId).map(t -> {
            License l = technicians.currentLicense(technicianId).orElse(null);
            return new TechnicianCard(t.code(), t.fullName(), l == null ? null : l.number(), l == null ? null : l.issuer(),
                    l == null ? null : l.expiresOn(), l == null ? null : l.statusOn(today));
        }).orElse(null);
        return new FieldDay(mine, lots, me, ppe);
    }

    @Override
    public SyncResult syncOne(UUID technicianId, SyncItem item) {
        if (item.clientId() == null || item.type() == null || item.orderId() == null) {
            return new SyncResult(item.clientId(), "REJECTED", "Elemento incompleto (clientId, type y orderId son obligatorios)");
        }
        if (records.receiptResult(item.clientId()).isPresent()) {
            return new SyncResult(item.clientId(), "DUPLICATE", null);
        }
        try {
            apply(technicianId, item);
            // Solo se guarda recibo de lo ACEPTADO: un rechazo (p. ej. "orden no iniciada") puede reenviarse luego con el mismo id.
            records.saveReceipt(item.clientId(), technicianId, item.type(), "ACCEPTED", null);
            return new SyncResult(item.clientId(), "ACCEPTED", null);
        } catch (OperationsException e) {
            return new SyncResult(item.clientId(), "REJECTED", e.getMessage());
        }
    }

    private void apply(UUID technicianId, SyncItem item) {
        ServiceOrder order = orders.findById(item.orderId())
                .orElseThrow(() -> OperationsException.notFound("OPS_ORDER_NOT_FOUND", "Orden no encontrada"));
        Map<String, Object> p = item.payload() == null ? Map.of() : item.payload();
        Instant at = item.deviceTime() == null ? clock.instant() : item.deviceTime();

        if (item.type().equals("EN_ROUTE")) {
            ServiceOrder onTheWay = order.enRoute(technicianId);
            if (onTheWay != order) {
                orders.update(onTheWay);
                // notifications-service avisa por correo al cliente que el tecnico va en camino
                events.publish("operations.order.en-route", Map.of("orderId", order.id().toString(), "code", order.code(),
                        "customerId", order.customerId().toString(), "siteId", order.siteId().toString(),
                        "siteName", order.site().siteName(), "serviceType", order.serviceType()));
            }
            return;
        }
        if (item.type().equals("START")) {
            ServiceOrder started = order.start(technicianId);
            if (started != order) {
                orders.update(started);
                records.markTimestamps(order.id(), true, false);
                events.publish("operations.order.started", Map.of("orderId", order.id().toString(), "code", order.code(),
                        "customerId", order.customerId().toString(), "siteId", order.siteId().toString()));
            }
            return;
        }
        order.requireAssignedTo(technicianId);
        order.requireInProgress();

        switch (item.type()) {
            case "INSPECTION" -> {
                ScopeStation station = order.station(uuid(p, "stationId"));
                @SuppressWarnings("unchecked")
                Map<String, Object> data = p.get("data") instanceof Map<?, ?> m ? (Map<String, Object>) m : null;
                records.upsertInspection(item.clientId(), order.id(), station.stationId(), station.type(),
                        InspectionData.validate(station.type(), data), text(p, "observation", 1000), at);
            }
            case "SKIP_STATION" -> {
                ScopeStation station = order.station(uuid(p, "stationId"));
                String reason = text(p, "reason", 300);
                if (reason == null) throw OperationsException.invalid("OPS_SKIP_REASON", "Indica por que no se inspecciono " + station.code());
                records.skipStation(order.id(), station.stationId(), reason);
            }
            case "APPLICATION" -> applyProduct(order, item.clientId(), p, at);
            case "NO_APPLICATION" -> records.setNoApplication(order.id());
            case "SIGNATURE" -> {
                String signer = String.valueOf(p.get("signer"));
                if (!signer.equals("TECHNICIAN") && !signer.equals("CUSTOMER")) {
                    throw OperationsException.invalid("OPS_SIGNER", "Firmante invalido: TECHNICIAN o CUSTOMER");
                }
                String name = text(p, "signerName", 150);
                String svg = text(p, "svgPath", 200_000);
                if (name == null || svg == null) throw OperationsException.invalid("OPS_SIGNATURE", "La firma necesita nombre y trazo");
                String document = text(p, "signerDocument", 20);
                if (document != null && !document.matches("[0-9A-Za-z.\\- ]+")) {
                    throw OperationsException.invalid("OPS_SIGNATURE", "Documento invalido: solo numeros y letras");
                }
                records.upsertSignature(item.clientId(), order.id(), signer.toLowerCase(), name, text(p, "signerRole", 100), document, svg, at);
            }
            case "FINDINGS" -> {
                String level = text(p, "infestationLevel", 6);
                if (level == null || !INFESTATION.contains(level)) {
                    throw OperationsException.invalid("OPS_INFESTATION", "Percepcion de infestacion: HIGH, MEDIUM, LOW o NONE");
                }
                records.saveFindings(order.id(), level, text(p, "findings", 2000));
            }
            case "FINALIZE" -> {
                List<String> missing = records.progress(order.id()).missingToFinalize(order);
                if (!missing.isEmpty()) {
                    throw OperationsException.invalid("OPS_ORDER_INCOMPLETE", "Falta: " + String.join("; ", missing) + " (RN-OPS-06)");
                }
                orders.update(order.finalizeOrder());
                records.markTimestamps(order.id(), false, true);
                onFinalized.onFinalized(order); // RN-OPS-08: alertas, en la misma transaccion
                events.publish("operations.order.finalized", Map.of("orderId", order.id().toString(), "code", order.code(),
                        "customerId", order.customerId().toString(), "siteId", order.siteId().toString(),
                        "technicianId", technicianId.toString(), "finalizedAt", clock.instant().toString()));
            }
            default -> throw OperationsException.invalid("OPS_SYNC_TYPE", "Tipo de elemento desconocido: " + item.type());
        }
    }

    /** RN-OPS-07: no se aplica un lote vencido (a la fecha de la orden) y cada aplicacion descuenta su stock. */
    private void applyProduct(ServiceOrder order, UUID clientId, Map<String, Object> p, Instant at) {
        ProductLot lot = products.findLot(uuid(p, "lotId"))
                .orElseThrow(() -> OperationsException.invalid("OPS_LOT_NOT_FOUND", "Lote no encontrado"));
        if (lot.isExpiredOn(order.date())) {
            throw OperationsException.invalid("OPS_LOT_EXPIRED", "El lote " + lot.lotNumber() + " esta vencido (RN-OPS-07)");
        }
        BigDecimal qty;
        try {
            qty = new BigDecimal(String.valueOf(p.get("quantity")));
        } catch (NumberFormatException e) {
            throw OperationsException.invalid("OPS_QUANTITY", "Cantidad invalida");
        }
        if (qty.signum() <= 0) throw OperationsException.invalid("OPS_QUANTITY", "La cantidad debe ser mayor a cero");
        if (lot.stock().compareTo(qty) < 0) {
            throw OperationsException.invalid("OPS_LOT_STOCK", "El lote " + lot.lotNumber() + " solo tiene " + lot.stock() + " disponibles");
        }
        String controlType = text(p, "controlType", 8);
        if (controlType != null && !controlType.equals("CHEMICAL") && !controlType.equals("PHYSICAL")) {
            throw OperationsException.invalid("OPS_CONTROL_TYPE", "Tipo de control: CHEMICAL o PHYSICAL");
        }
        products.updateLotStock(lot.id(), lot.stock().subtract(qty));
        records.insertApplication(clientId, order.id(), lot.id(), qty, text(p, "area", 200), text(p, "targetPest", 100),
                text(p, "method", 60), controlType, at);
    }

    @Override
    public void addPhoto(UUID technicianId, UUID orderId, UUID photoId, UUID stationId, Instant takenAt, byte[] content,
                         String contentType) {
        ServiceOrder order = orders.findById(orderId)
                .orElseThrow(() -> OperationsException.notFound("OPS_ORDER_NOT_FOUND", "Orden no encontrada"));
        order.requireAssignedTo(technicianId);
        if (records.photoKey(orderId, photoId).isPresent()) return; // reenvio de la misma foto: idempotente
        if (order.status() != ServiceOrder.Status.IN_PROGRESS && order.status() != ServiceOrder.Status.FINALIZED) {
            throw OperationsException.conflict("OPS_ORDER_NOT_IN_PROGRESS", "La orden " + order.code() + " no esta en ejecucion");
        }
        if (stationId != null) order.station(stationId);
        if (content == null || content.length == 0 || content.length > MAX_PHOTO_BYTES) {
            throw OperationsException.invalid("OPS_PHOTO_SIZE", "La foto debe pesar entre 1 byte y 3 MB");
        }
        if (!PHOTO_TYPES.contains(contentType)) throw OperationsException.invalid("OPS_PHOTO_TYPE", "Formato de foto no permitido");
        String key = "orders/" + orderId + "/" + photoId;
        files.store(key, content);
        records.insertPhoto(photoId, orderId, stationId, key, contentType, takenAt == null ? clock.instant() : takenAt);
    }

    @Override
    public byte[] photo(UUID orderId, UUID photoId) {
        return files.read(records.photoKey(orderId, photoId)
                .orElseThrow(() -> OperationsException.notFound("OPS_PHOTO_NOT_FOUND", "Foto no encontrada")));
    }

    private static UUID uuid(Map<String, Object> p, String key) {
        try {
            return UUID.fromString(String.valueOf(p.get(key)));
        } catch (IllegalArgumentException e) {
            throw OperationsException.invalid("OPS_SYNC_PAYLOAD", "Falta o es invalido '" + key + "'");
        }
    }

    private static String text(Map<String, Object> p, String key, int max) {
        Object v = p.get(key);
        if (v == null || String.valueOf(v).isBlank()) return null;
        String s = String.valueOf(v).trim();
        if (s.length() > max) throw OperationsException.invalid("OPS_SYNC_PAYLOAD", "'" + key + "' es demasiado largo");
        return s;
    }
}
