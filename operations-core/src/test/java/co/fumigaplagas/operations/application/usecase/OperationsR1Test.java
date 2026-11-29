package co.fumigaplagas.operations.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.fumigaplagas.operations.application.port.in.InventoryUseCase.ProductData;
import co.fumigaplagas.operations.application.port.in.TechniciansUseCase.LicenseData;
import co.fumigaplagas.operations.application.port.in.TechniciansUseCase.RegisterCommand;
import co.fumigaplagas.operations.application.port.out.ProductRepository;
import co.fumigaplagas.operations.application.port.out.TechnicianRepository;
import co.fumigaplagas.operations.domain.OperationsException;
import co.fumigaplagas.operations.domain.model.License;
import co.fumigaplagas.operations.domain.model.Product;
import co.fumigaplagas.operations.domain.model.ProductLot;
import co.fumigaplagas.operations.domain.model.Technician;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OperationsR1Test {
    // "Hoy" del escenario de demostracion (docs/06-data): martes 20 oct 2026.
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 20);
    private static final Clock CLOCK = Clock.fixed(TODAY.atStartOfDay(ZoneId.of("America/Bogota")).toInstant(), ZoneId.of("America/Bogota"));

    private final List<Technician> techs = new ArrayList<>();
    private final List<License> licenses = new ArrayList<>();
    private final TechnicianRepository techRepo = new TechnicianRepository() {
        @Override public int maxCodeNumber() { return techs.stream().mapToInt(t -> Integer.parseInt(t.code().substring(4))).max().orElse(401); }
        @Override public boolean existsByDocument(String d) { return techs.stream().anyMatch(t -> t.document().equals(d)); }
        @Override public void insert(Technician t) { techs.add(t); }
        @Override public Optional<Technician> findById(UUID id) { return techs.stream().filter(t -> t.id().equals(id)).findFirst(); }
        @Override public List<Technician> findAll() { return techs; }
        @Override public void insertLicense(License l) { licenses.add(l); }
        @Override public Optional<License> currentLicense(UUID id) {
            return licenses.stream().filter(l -> l.technicianId().equals(id)).max(Comparator.comparing(License::expiresOn));
        }
    };

    private final List<Product> products = new ArrayList<>();
    private final List<ProductLot> lots = new ArrayList<>();
    private final ProductRepository productRepo = new ProductRepository() {
        @Override public boolean existsByRegistry(String r) { return products.stream().anyMatch(p -> p.registryNumber().equals(r)); }
        @Override public void insert(Product p) { products.add(p); }
        @Override public Optional<Product> findById(UUID id) { return products.stream().filter(p -> p.id().equals(id)).findFirst(); }
        @Override public List<Product> findAll() { return products; }
        @Override public boolean lotExists(UUID pid, String n) { return lots.stream().anyMatch(l -> l.productId().equals(pid) && l.lotNumber().equals(n)); }
        @Override public void insertLot(ProductLot l) { lots.add(l); }
        @Override public List<ProductLot> lotsOf(UUID pid) { return lots.stream().filter(l -> l.productId().equals(pid)).toList(); }
        @Override public Optional<ProductLot> findLot(UUID id) { return lots.stream().filter(l -> l.id().equals(id)).findFirst(); }
        @Override public void updateLotStock(UUID id, BigDecimal stock) { }
    };

    private final ManageTechnicians technicians = new ManageTechnicians(techRepo, CLOCK);
    private final ManageInventory inventory = new ManageInventory(productRepo, CLOCK);

    private RegisterCommand tech(String doc, LocalDate expires) {
        return new RegisterCommand("Roberto Mendoza", doc, "3001112233", "roberto@fumigaplagas.co", "Norte", 4,
                new LicenseData("CAP-2024-892", "Secretaria Distrital de Salud", LocalDate.of(2024, 11, 1), expires));
    }

    @Test
    void registraTecnicoConCodigoConsecutivo() {
        assertEquals("TEC-402", technicians.register(tech("80100200", LocalDate.of(2027, 11, 30))).code());
        assertEquals("TEC-403", technicians.register(tech("80100201", LocalDate.of(2027, 11, 30))).code());
        assertEquals("OPS_TECH_DUPLICATE", assertThrows(OperationsException.class,
                () -> technicians.register(tech("80100200", LocalDate.of(2027, 11, 30)))).code());
    }

    @Test
    void rn_ops_02_estadoDelCap() {
        technicians.register(tech("1", LocalDate.of(2027, 11, 30)));   // vigente
        technicians.register(tech("2", LocalDate.of(2026, 11, 15)));   // vence en 26 dias
        var list = technicians.list();
        assertEquals(License.Status.VALID, list.get(0).licenseStatus());
        assertEquals(License.Status.EXPIRING, list.get(1).licenseStatus());
        assertEquals("OPS_LICENSE_EXPIRED", assertThrows(OperationsException.class,
                () -> technicians.register(tech("3", LocalDate.of(2026, 9, 30)))).code());
    }

    @Test
    void elCapEsValidoHastaSuDiaDeVencimiento() {
        License l = new License(UUID.randomUUID(), UUID.randomUUID(), "CAP-1", "SDS", LocalDate.of(2025, 1, 1), LocalDate.of(2026, 10, 20));
        assertTrue(l.isValidOn(TODAY));
        assertFalse(l.isValidOn(TODAY.plusDays(1)));
    }

    @Test
    void renovarCapActualizaElEstado() {
        Technician t = technicians.register(tech("4", LocalDate.of(2026, 11, 15)));
        technicians.renewLicense(t.id(), new LicenseData("CAP-2026-001", "SDS", LocalDate.of(2026, 10, 1), LocalDate.of(2028, 10, 1)));
        assertEquals(License.Status.VALID, technicians.list().get(0).licenseStatus());
    }

    @Test
    void rn_ops_07_y_10_stockUtilizableExcluyeVencidosYMarcaStockBajo() {
        Product delta = inventory.registerProduct(new ProductData("Deltametrina 2.5% EC", "Deltametrina", "Reg. ICA 9104-CO",
                "Insecticida", "L", new BigDecimal("8.0")));
        inventory.addLot(delta.id(), "DL-2024-11", LocalDate.of(2026, 12, 15), new BigDecimal("2.0"));
        lots.add(new ProductLot(UUID.randomUUID(), delta.id(), "DL-2023-01", LocalDate.of(2026, 1, 1), new BigDecimal("50"))); // vencido
        var summary = inventory.list().get(0);
        assertEquals(0, new BigDecimal("2.0").compareTo(summary.usableStock()));
        assertTrue(summary.lowStock());
        assertEquals(LocalDate.of(2026, 12, 15), summary.nextExpiry());
    }

    @Test
    void noSeIngresanLotesVencidosNiDuplicados() {
        Product p = inventory.registerProduct(new ProductData("Gel Fipronil", "Fipronil 0.05%", "Reg. ICA 3390-CO", "Gel", "und", BigDecimal.TEN));
        assertEquals("OPS_LOT_EXPIRED", assertThrows(OperationsException.class,
                () -> inventory.addLot(p.id(), "FP-OLD", LocalDate.of(2026, 10, 19), BigDecimal.ONE)).code());
        inventory.addLot(p.id(), "FP-2025-04", LocalDate.of(2028, 3, 4), new BigDecimal("35"));
        assertEquals("OPS_LOT_DUPLICATE", assertThrows(OperationsException.class,
                () -> inventory.addLot(p.id(), "FP-2025-04", LocalDate.of(2028, 3, 4), BigDecimal.ONE)).code());
        assertFalse(inventory.list().get(0).lowStock());
    }

    @Test
    void productoSinLotesTieneStockCero() {
        inventory.registerProduct(new ProductData("Cipermetrina 200 EC", "Cipermetrina", "Reg. ICA 7812-CO", "Insecticida", "L", BigDecimal.ONE));
        var s = inventory.list().get(0);
        assertEquals(0, BigDecimal.ZERO.compareTo(s.usableStock()));
        assertNull(s.nextExpiry());
    }
}
