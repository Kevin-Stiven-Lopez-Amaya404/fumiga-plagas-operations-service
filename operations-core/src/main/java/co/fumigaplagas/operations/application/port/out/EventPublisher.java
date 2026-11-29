package co.fumigaplagas.operations.application.port.out;

import java.util.Map;

/** Eventos de operations (Outbox en el esquema operations). */
public interface EventPublisher {
    void publish(String type, Map<String, Object> data);
}
