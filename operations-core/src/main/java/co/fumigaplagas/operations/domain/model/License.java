package co.fumigaplagas.operations.domain.model;

import co.fumigaplagas.operations.domain.OperationsException;
import java.time.LocalDate;
import java.util.UUID;

/** Carne de aplicador de plaguicidas (CAP). RN-OPS-02: sin CAP vigente en la fecha de la orden no se asigna. */
public record License(UUID id, UUID technicianId, String number, String issuer, LocalDate issuedOn, LocalDate expiresOn) {

    public static final int WARNING_DAYS = 30;

    public enum Status { VALID, EXPIRING, EXPIRED }

    public License {
        if (number == null || number.isBlank() || issuer == null || issuer.isBlank()) {
            throw OperationsException.invalid("OPS_LICENSE_INVALID", "El CAP necesita numero y entidad emisora");
        }
        if (issuedOn == null || expiresOn == null || !expiresOn.isAfter(issuedOn)) {
            throw OperationsException.invalid("OPS_LICENSE_DATES", "El vencimiento del CAP debe ser posterior a su expedicion");
        }
    }

    /** Vigente en esa fecha (el dia de vencimiento todavia cuenta). */
    public boolean isValidOn(LocalDate date) {
        return !date.isBefore(issuedOn) && !date.isAfter(expiresOn);
    }

    public Status statusOn(LocalDate today) {
        if (today.isAfter(expiresOn)) return Status.EXPIRED;
        if (!today.plusDays(WARNING_DAYS).isBefore(expiresOn)) return Status.EXPIRING;
        return Status.VALID;
    }
}
