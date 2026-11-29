package co.fumigaplagas.operations.application.port.out;

import co.fumigaplagas.operations.domain.model.Product;
import co.fumigaplagas.operations.domain.model.ProductLot;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProductRepository {
    boolean existsByRegistry(String registryNumber);

    void insert(Product product);

    Optional<Product> findById(UUID id);

    List<Product> findAll();

    boolean lotExists(UUID productId, String lotNumber);

    void insertLot(ProductLot lot);

    List<ProductLot> lotsOf(UUID productId);

    Optional<ProductLot> findLot(UUID lotId);

    void updateLotStock(UUID lotId, java.math.BigDecimal stock);
}
