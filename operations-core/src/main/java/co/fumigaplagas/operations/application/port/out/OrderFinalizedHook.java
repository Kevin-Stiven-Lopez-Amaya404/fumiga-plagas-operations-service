package co.fumigaplagas.operations.application.port.out;

import co.fumigaplagas.operations.domain.model.ServiceOrder;

/** Lo que pasa en el mismo momento en que se finaliza una orden (p. ej. levantar alertas, RN-OPS-09). */
@FunctionalInterface
public interface OrderFinalizedHook {
    void onFinalized(ServiceOrder order);
}
