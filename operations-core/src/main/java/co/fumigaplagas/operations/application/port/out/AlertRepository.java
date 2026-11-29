package co.fumigaplagas.operations.application.port.out;

import co.fumigaplagas.operations.domain.model.Alert;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AlertRepository {
    /** false si ya existia una alerta automatica igual (misma orden, estacion y tipo). */
    boolean insert(Alert alert);

    void update(Alert alert);

    Optional<Alert> findById(UUID id);

    List<Alert> search(Filter filter);

    List<Alert> findByCorrectiveOrder(UUID orderId);

    long nextSequence();

    record Filter(Alert.Status status, Alert.Severity severity, UUID customerId) {}
}
