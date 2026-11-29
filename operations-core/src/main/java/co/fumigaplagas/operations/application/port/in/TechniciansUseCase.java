package co.fumigaplagas.operations.application.port.in;

import co.fumigaplagas.operations.domain.model.License;
import co.fumigaplagas.operations.domain.model.Technician;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** HU-ADM-006: registrar tecnicos con su CAP y ver el estado de los carnes. */
public interface TechniciansUseCase {

    Technician register(RegisterCommand command);

    License renewLicense(UUID technicianId, LicenseData license);

    List<TechnicianSummary> list();

    record LicenseData(String number, String issuer, LocalDate issuedOn, LocalDate expiresOn) {}

    record RegisterCommand(String fullName, String document, String phone, String email, String zone, int dailyCapacity,
                           LicenseData license) {}

    /** licenseStatus null = sin CAP registrado (no puede recibir ordenes). */
    record TechnicianSummary(Technician technician, License license, License.Status licenseStatus) {}
}
