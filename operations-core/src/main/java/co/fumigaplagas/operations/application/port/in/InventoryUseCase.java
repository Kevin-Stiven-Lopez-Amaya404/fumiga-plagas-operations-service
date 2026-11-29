package co.fumigaplagas.operations.application.port.in;

import co.fumigaplagas.operations.domain.model.Product;
import co.fumigaplagas.operations.domain.model.ProductLot;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** HU-ADM-007: productos y lotes, con stock utilizable, stock bajo y proximos vencimientos. */
public interface InventoryUseCase {

    Product registerProduct(ProductData data);

    ProductLot addLot(UUID productId, String lotNumber, LocalDate expiresOn, BigDecimal stock);

    List<ProductSummary> list();

    record ProductData(String commercialName, String activeIngredient, String registryNumber, String category, String unit,
                       BigDecimal minStock) {}

    /** usableStock excluye lotes vencidos (RN-OPS-07). lowStock = usableStock < minStock (RN-OPS-10). */
    record ProductSummary(Product product, List<ProductLot> lots, BigDecimal usableStock, boolean lowStock,
                          LocalDate nextExpiry) {}
}
