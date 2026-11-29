package co.fumigaplagas.operations.domain.model;

import co.fumigaplagas.operations.domain.OperationsException;
import java.math.BigDecimal;
import java.util.UUID;

/** Producto quimico. registryNumber = registro ICA o INVIMA (lo exige la auditoria). */
public record Product(UUID id, String commercialName, String activeIngredient, String registryNumber, String category,
                      String unit, BigDecimal minStock) {
    public Product {
        if (commercialName == null || commercialName.isBlank() || registryNumber == null || registryNumber.isBlank()) {
            throw OperationsException.invalid("OPS_PRODUCT_INVALID", "El producto necesita nombre comercial y registro sanitario");
        }
        if (unit == null || unit.isBlank()) throw OperationsException.invalid("OPS_PRODUCT_UNIT", "Indica la unidad (kg, L, und)");
        if (minStock == null || minStock.signum() < 0) {
            throw OperationsException.invalid("OPS_PRODUCT_MIN", "El stock minimo no puede ser negativo");
        }
    }
}
