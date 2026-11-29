package co.fumigaplagas.operations.adapter.out.persistence;

import co.fumigaplagas.operations.application.port.out.ProductRepository;
import co.fumigaplagas.operations.domain.model.Product;
import co.fumigaplagas.operations.domain.model.ProductLot;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

public class JdbcProductRepository implements ProductRepository {
    private static final RowMapper<Product> PRODUCT = (rs, i) -> new Product(rs.getObject("id", UUID.class),
            rs.getString("commercial_name"), rs.getString("active_ingredient"), rs.getString("registry_number"),
            rs.getString("category"), rs.getString("unit"), rs.getBigDecimal("min_stock"));
    private static final RowMapper<ProductLot> LOT = (rs, i) -> new ProductLot(rs.getObject("id", UUID.class),
            rs.getObject("product_id", UUID.class), rs.getString("lot_number"), rs.getDate("expires_on").toLocalDate(),
            rs.getBigDecimal("stock"));

    private final JdbcTemplate jdbc;

    public JdbcProductRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean existsByRegistry(String registryNumber) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM operations.product WHERE registry_number = ?)", Boolean.class, registryNumber));
    }

    @Override
    public void insert(Product p) {
        jdbc.update("""
                INSERT INTO operations.product (id, commercial_name, active_ingredient, registry_number, category, unit, min_stock)
                VALUES (?, ?, ?, ?, ?, ?, ?)""",
                p.id(), p.commercialName(), p.activeIngredient(), p.registryNumber(), p.category(), p.unit(), p.minStock());
    }

    @Override
    public Optional<Product> findById(UUID id) {
        return jdbc.query("SELECT * FROM operations.product WHERE id = ?", PRODUCT, id).stream().findFirst();
    }

    @Override
    public List<Product> findAll() {
        return jdbc.query("SELECT * FROM operations.product ORDER BY commercial_name", PRODUCT);
    }

    @Override
    public boolean lotExists(UUID productId, String lotNumber) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM operations.product_lot WHERE product_id = ? AND lot_number = ?)",
                Boolean.class, productId, lotNumber));
    }

    @Override
    public void insertLot(ProductLot l) {
        jdbc.update("INSERT INTO operations.product_lot (id, product_id, lot_number, expires_on, stock) VALUES (?, ?, ?, ?, ?)",
                l.id(), l.productId(), l.lotNumber(), l.expiresOn(), l.stock());
    }

    @Override
    public Optional<ProductLot> findLot(UUID lotId) {
        // FOR UPDATE: dos aplicaciones simultaneas del mismo lote no pueden leer el mismo stock (RN-OPS-07).
        return jdbc.query("SELECT * FROM operations.product_lot WHERE id = ? FOR UPDATE", LOT, lotId).stream().findFirst();
    }

    @Override
    public void updateLotStock(UUID lotId, java.math.BigDecimal stock) {
        jdbc.update("UPDATE operations.product_lot SET stock = ? WHERE id = ?", stock, lotId);
    }

    @Override
    public List<ProductLot> lotsOf(UUID productId) {
        return jdbc.query("SELECT * FROM operations.product_lot WHERE product_id = ? ORDER BY expires_on", LOT, productId);
    }
}
