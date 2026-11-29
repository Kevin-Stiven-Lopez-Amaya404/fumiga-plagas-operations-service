package co.fumigaplagas.operations.application.usecase;

import co.fumigaplagas.operations.application.port.in.TechniciansUseCase;
import co.fumigaplagas.operations.application.port.out.TechnicianRepository;
import co.fumigaplagas.operations.domain.OperationsException;
import co.fumigaplagas.operations.domain.model.License;
import co.fumigaplagas.operations.domain.model.Technician;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

public final class ManageTechnicians implements TechniciansUseCase {
    private final TechnicianRepository technicians;
    private final Clock clock;

    public ManageTechnicians(TechnicianRepository technicians, Clock clock) {
        this.technicians = technicians;
        this.clock = clock;
    }

    @Override
    public Technician register(RegisterCommand c) {
        if (technicians.existsByDocument(c.document())) {
            throw OperationsException.conflict("OPS_TECH_DUPLICATE", "Ya existe un tecnico con el documento " + c.document());
        }
        if (c.license() == null) {
            throw OperationsException.invalid("OPS_LICENSE_REQUIRED", "El tecnico debe registrarse con su CAP");
        }
        Technician t = new Technician(UUID.randomUUID(), Technician.codeFor(technicians.maxCodeNumber() + 1), c.fullName(),
                c.document(), c.phone(), c.email(), c.zone(), c.dailyCapacity());
        License license = newLicense(t.id(), c.license());
        if (license.statusOn(today()) == License.Status.EXPIRED) {
            throw OperationsException.invalid("OPS_LICENSE_EXPIRED", "No se registra un tecnico con el CAP vencido");
        }
        technicians.insert(t);
        technicians.insertLicense(license);
        return t;
    }

    @Override
    public License renewLicense(UUID technicianId, LicenseData data) {
        technicians.findById(technicianId)
                .orElseThrow(() -> OperationsException.notFound("OPS_TECH_NOT_FOUND", "Tecnico no encontrado"));
        License license = newLicense(technicianId, data);
        technicians.insertLicense(license);
        return license;
    }

    @Override
    public List<TechnicianSummary> list() {
        LocalDate today = today();
        return technicians.findAll().stream()
                .sorted(Comparator.comparing(Technician::code))
                .map(t -> {
                    // RN-OPS-02: EXPIRING = vence en 30 dias o menos. El evento operations.license.expiring lo emitira una tarea diaria (R5).
                    License l = technicians.currentLicense(t.id()).orElse(null);
                    return new TechnicianSummary(t, l, l == null ? null : l.statusOn(today));
                })
                .toList();
    }

    private static License newLicense(UUID technicianId, LicenseData d) {
        return new License(UUID.randomUUID(), technicianId, d.number(), d.issuer(), d.issuedOn(), d.expiresOn());
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }
}
