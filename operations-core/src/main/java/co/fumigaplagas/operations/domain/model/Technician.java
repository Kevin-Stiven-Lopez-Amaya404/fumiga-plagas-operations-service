package co.fumigaplagas.operations.domain.model;

import co.fumigaplagas.operations.domain.OperationsException;
import java.util.UUID;

/** Tecnico de campo. Codigo TEC-NNN. La capacidad diaria la usa RN-OPS-03 (R2). */
public record Technician(UUID id, String code, String fullName, String document, String phone, String email, String zone,
                         int dailyCapacity) {
    public Technician {
        if (fullName == null || fullName.isBlank() || document == null || document.isBlank()) {
            throw OperationsException.invalid("OPS_TECH_INVALID", "El tecnico necesita nombre y documento");
        }
        if (dailyCapacity < 1 || dailyCapacity > 8) {
            throw OperationsException.invalid("OPS_TECH_CAPACITY", "La capacidad diaria debe estar entre 1 y 8 ordenes");
        }
    }

    public static String codeFor(int number) {
        return String.format("TEC-%03d", number);
    }
}
