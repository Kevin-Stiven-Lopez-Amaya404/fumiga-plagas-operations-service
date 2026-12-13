package co.fumigaplagas.operations.application.usecase;

import co.fumigaplagas.operations.application.port.out.CustomerCatalog;
import co.fumigaplagas.operations.application.port.out.EventPublisher;
import co.fumigaplagas.operations.application.port.out.FieldRecords;
import co.fumigaplagas.operations.application.port.out.FileStorage;
import co.fumigaplagas.operations.application.port.out.OrderRepository;
import co.fumigaplagas.operations.application.port.out.ProductRepository;
import co.fumigaplagas.operations.application.port.out.TechnicianRepository;
import co.fumigaplagas.operations.domain.model.License;
import co.fumigaplagas.operations.domain.model.OrderProgress;
import co.fumigaplagas.operations.domain.model.Product;
import co.fumigaplagas.operations.domain.model.ProductLot;
import co.fumigaplagas.operations.domain.model.ServiceOrder;
import co.fumigaplagas.operations.domain.model.ServiceOrder.ScopeStation;
import co.fumigaplagas.operations.domain.model.Technician;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/** Fakes en memoria de todos los puertos de salida de operations (R2). */
final class InMemoryOperations {
    final Map<UUID, ServiceOrder> orders = new LinkedHashMap<>();
    final Map<UUID, Long> prices = new HashMap<>();
    final List<Technician> techs = new ArrayList<>();
    final List<License> licenses = new ArrayList<>();
    final List<Product> productList = new ArrayList<>();
    final Map<UUID, ProductLot> lots = new LinkedHashMap<>();
    final Map<UUID, String> receipts = new HashMap<>();
    final Map<UUID, Map<UUID, Map<String, Object>>> inspections = new HashMap<>();
    final Map<UUID, Map<UUID, String>> skipped = new HashMap<>();
    final Map<UUID, Integer> applications = new HashMap<>();
    final Set<UUID> noApplication = new HashSet<>();
    final Map<UUID, FieldRecords.Visit> findings = new HashMap<>();
    final Map<UUID, Set<String>> signers = new HashMap<>();
    final Map<String, byte[]> blobs = new HashMap<>();
    final Map<UUID, String> photoKeys = new HashMap<>();
    final List<String> events = new ArrayList<>();
    final Map<UUID, CustomerCatalog.SiteInfo> sites = new HashMap<>();
    private final AtomicInteger seq = new AtomicInteger(131);

    final OrderRepository orderRepo = new OrderRepository() {
        @Override public String nextCode(int year) { return "OS-" + year + "-" + seq.getAndIncrement(); }
        @Override public void insert(ServiceOrder o) { orders.put(o.id(), o); }
        @Override public void update(ServiceOrder o) { orders.put(o.id(), o); }
        @Override public Optional<ServiceOrder> findById(UUID id) { return Optional.ofNullable(orders.get(id)); }
        @Override public Long priceOf(UUID id) { return prices.get(id); }
        @Override public void setPrice(UUID id, Long p) { prices.put(id, p); }
        @Override public List<ServiceOrder> activeOfTechnicianOn(UUID t, LocalDate d) {
            return orders.values().stream().filter(o -> t.equals(o.technicianId()) && o.date().equals(d) && o.isActive()).toList();
        }
        @Override public List<ServiceOrder> search(Filter f) {
            return orders.values().stream()
                    .filter(o -> f.technicianId() == null || f.technicianId().equals(o.technicianId()))
                    .filter(o -> f.from() == null || !o.date().isBefore(f.from()))
                    .filter(o -> f.to() == null || !o.date().isAfter(f.to()))
                    .toList();
        }
    };

    final TechnicianRepository techRepo = new TechnicianRepository() {
        @Override public int maxCodeNumber() { return 401; }
        @Override public boolean existsByDocument(String d) { return false; }
        @Override public void insert(Technician t) { techs.add(t); }
        @Override public Optional<Technician> findById(UUID id) { return techs.stream().filter(t -> t.id().equals(id)).findFirst(); }
        @Override public List<Technician> findAll() { return techs; }
        @Override public void insertLicense(License l) { licenses.add(l); }
        @Override public Optional<License> currentLicense(UUID id) {
            return licenses.stream().filter(l -> l.technicianId().equals(id)).max(Comparator.comparing(License::expiresOn));
        }
    };

    final ProductRepository productRepo = new ProductRepository() {
        @Override public boolean existsByRegistry(String r) { return false; }
        @Override public void insert(Product p) { productList.add(p); }
        @Override public Optional<Product> findById(UUID id) { return productList.stream().filter(p -> p.id().equals(id)).findFirst(); }
        @Override public List<Product> findAll() { return productList; }
        @Override public boolean lotExists(UUID p, String n) { return false; }
        @Override public void insertLot(ProductLot l) { lots.put(l.id(), l); }
        @Override public List<ProductLot> lotsOf(UUID p) { return lots.values().stream().filter(l -> l.productId().equals(p)).toList(); }
        @Override public Optional<ProductLot> findLot(UUID id) { return Optional.ofNullable(lots.get(id)); }
        @Override public void updateLotStock(UUID id, BigDecimal stock) {
            ProductLot l = lots.get(id);
            lots.put(id, new ProductLot(l.id(), l.productId(), l.lotNumber(), l.expiresOn(), stock));
        }
    };

    final FieldRecords records = new FieldRecords() {
        @Override public Optional<String> receiptResult(UUID c) { return Optional.ofNullable(receipts.get(c)); }
        @Override public void saveReceipt(UUID c, UUID t, String type, String r, String reason) { receipts.put(c, r); }
        @Override public void upsertInspection(UUID id, UUID o, UUID s, String type, Map<String, Object> d, String obs, Instant at) {
            inspections.computeIfAbsent(o, k -> new HashMap<>()).put(s, d);
        }
        @Override public void skipStation(UUID o, UUID s, String r) { skipped.computeIfAbsent(o, k -> new HashMap<>()).put(s, r); }
        @Override public void insertApplication(UUID id, UUID o, UUID lot, BigDecimal q, String a, String pest, String m, String ct, Instant at) {
            applications.merge(o, 1, Integer::sum);
        }
        @Override public void setNoApplication(UUID o) { noApplication.add(o); }
        @Override public void saveFindings(UUID o, String level, String text) { findings.put(o, new FieldRecords.Visit(level, text, null, null)); }
        @Override public FieldRecords.Visit visit(UUID o) { return findings.getOrDefault(o, new FieldRecords.Visit(null, null, null, null)); }
        @Override public void upsertSignature(UUID id, UUID o, String signer, String n, String role, String doc, String svg, Instant at) {
            signers.computeIfAbsent(o, k -> new HashSet<>()).add(signer.toUpperCase());
        }
        @Override public void insertPhoto(UUID id, UUID o, UUID s, String key, String ct, Instant at) { photoKeys.put(id, key); }
        @Override public Optional<String> photoKey(UUID o, UUID p) { return Optional.ofNullable(photoKeys.get(p)); }
        @Override public void markTimestamps(UUID o, boolean s, boolean f) { }
        @Override public OrderProgress progress(UUID o) {
            return new OrderProgress(inspections.getOrDefault(o, Map.of()).keySet(), skipped.getOrDefault(o, Map.of()).keySet(),
                    applications.getOrDefault(o, 0), noApplication.contains(o), signers.getOrDefault(o, Set.of()));
        }
        @Override public List<InspectionRecord> inspections(UUID o) {
            return inspections.getOrDefault(o, Map.of()).entrySet().stream()
                    .map(e -> new InspectionRecord(UUID.randomUUID(), e.getKey(), null, e.getValue(), null, null)).toList();
        }
        @Override public List<ApplicationRecord> applications(UUID o) { return List.of(); }
        @Override public List<SignatureRecord> signatures(UUID o) { return List.of(); }
        @Override public List<PhotoRecord> photos(UUID o) { return List.of(); }
        @Override public Map<UUID, String> skipped(UUID o) { return skipped.getOrDefault(o, Map.of()); }
    };

    final CustomerCatalog catalog = (customerId, siteId) -> Optional.ofNullable(sites.get(siteId));
    final FileStorage files = new FileStorage() {
        @Override public void store(String key, byte[] content) { blobs.put(key, content); }
        @Override public byte[] read(String key) { return blobs.get(key); }
    };
    final EventPublisher bus = (type, data) -> events.add(type);

    /** Sede con n estaciones EC activas. */
    UUID addSite(boolean customerActive, int stations, LocalDate contractEnd) {
        UUID siteId = UUID.randomUUID();
        List<ScopeStation> scope = new ArrayList<>();
        for (int i = 1; i <= stations; i++) {
            scope.add(new ScopeStation(UUID.randomUUID(), "EC", String.format("EC-%02d", i), "Perimetro", "FP-" + i));
        }
        sites.put(siteId, new CustomerCatalog.SiteInfo("Empresa Ejemplo S.A.", customerActive, "Bodega 42",
                "Parque Industrial Norte", "Carlos Mendoza", "3001112233", "BIWEEKLY", contractEnd, scope));
        return siteId;
    }

    Technician addTech(int capacity, LocalDate licenseExpires) {
        Technician t = new Technician(UUID.randomUUID(), "TEC-" + (402 + techs.size()), "Roberto Mendoza", "doc" + techs.size(),
                null, null, "Norte", capacity);
        techs.add(t);
        licenses.add(new License(UUID.randomUUID(), t.id(), "CAP-1", "SDS", LocalDate.of(2024, 1, 1), licenseExpires));
        return t;
    }
}
