package co.fumigaplagas.operations.domain.model;

import co.fumigaplagas.operations.domain.OperationsException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Lote de un producto. RN-OPS-07: un lote vencido no se aplica (y no cuenta como stock utilizable). */
public record ProductLot(UUID id, UUID productId, String lotNumber, LocalDate expiresOn, BigDecimal stock) {
    public ProductLot {
        if (lotNumber == null || lotNumber.isBlank() || expiresOn == null) {
            throw OperationsException.invalid("OPS_LOT_INVALID", "El lote necesita numero y fecha de vencimiento");
        }
        if (stock == null || stock.signum() < 0) throw OperationsException.invalid("OPS_LOT_STOCK", "El stock no puede ser negativo");
    }

    public boolean isExpiredOn(LocalDate date) {
        return date.isAfter(expiresOn);
    }
}
