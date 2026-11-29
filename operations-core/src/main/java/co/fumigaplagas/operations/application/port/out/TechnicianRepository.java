package co.fumigaplagas.operations.application.port.out;

import co.fumigaplagas.operations.domain.model.License;
import co.fumigaplagas.operations.domain.model.Technician;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TechnicianRepository {
    int maxCodeNumber();

    boolean existsByDocument(String document);

    void insert(Technician technician);

    Optional<Technician> findById(UUID id);

    List<Technician> findAll();

    void insertLicense(License license);

    /** El CAP con vencimiento mas lejano (el vigente o el ultimo). */
    Optional<License> currentLicense(UUID technicianId);
}
