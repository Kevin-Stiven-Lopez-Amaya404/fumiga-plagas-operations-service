package co.fumigaplagas.operations.application.usecase;

import co.fumigaplagas.operations.application.port.in.InventoryUseCase;
import co.fumigaplagas.operations.application.port.out.ProductRepository;
import co.fumigaplagas.operations.domain.OperationsException;
import co.fumigaplagas.operations.domain.model.Product;
import co.fumigaplagas.operations.domain.model.ProductLot;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

public final class ManageInventory implements InventoryUseCase {
    private final ProductRepository products;
    private final Clock clock;

    public ManageInventory(ProductRepository products, Clock clock) {
        this.products = products;
        this.clock = clock;
    }

    @Override
    public Product registerProduct(ProductData d) {
        if (d.registryNumber() != null && products.existsByRegistry(d.registryNumber().trim())) {
            throw OperationsException.conflict("OPS_PRODUCT_DUPLICATE", "Ya existe un producto con el registro " + d.registryNumber());
        }
        Product p = new Product(UUID.randomUUID(), d.commercialName(), d.activeIngredient(),
                d.registryNumber() == null ? null : d.registryNumber().trim(), d.category(), d.unit(), d.minStock());
        products.insert(p);
        return p;
    }

    @Override
    public ProductLot addLot(UUID productId, String lotNumber, LocalDate expiresOn, BigDecimal stock) {
        products.findById(productId)
                .orElseThrow(() -> OperationsException.notFound("OPS_PRODUCT_NOT_FOUND", "Producto no encontrado"));
        ProductLot lot = new ProductLot(UUID.randomUUID(), productId, lotNumber == null ? null : lotNumber.trim(), expiresOn, stock);
        if (lot.isExpiredOn(LocalDate.now(clock))) {
            throw OperationsException.invalid("OPS_LOT_EXPIRED", "No se ingresa un lote ya vencido");
        }
        if (products.lotExists(productId, lot.lotNumber())) {
            throw OperationsException.conflict("OPS_LOT_DUPLICATE", "El lote " + lot.lotNumber() + " ya existe para este producto");
        }
        products.insertLot(lot);
        return lot;
    }

    @Override
    public List<ProductSummary> list() {
        LocalDate today = LocalDate.now(clock);
        return products.findAll().stream()
                .sorted(Comparator.comparing(Product::commercialName))
                .map(p -> {
                    List<ProductLot> lots = products.lotsOf(p.id());
                    List<ProductLot> usable = lots.stream().filter(l -> !l.isExpiredOn(today)).toList();
                    BigDecimal stock = usable.stream().map(ProductLot::stock).reduce(BigDecimal.ZERO, BigDecimal::add);
                    LocalDate nextExpiry = usable.stream().map(ProductLot::expiresOn).min(LocalDate::compareTo).orElse(null);
                    return new ProductSummary(p, lots, stock, stock.compareTo(p.minStock()) < 0, nextExpiry);
                })
                .toList();
    }
}
