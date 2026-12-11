package co.fumigaplagas.operations.application.usecase;

import co.fumigaplagas.operations.application.port.out.EventPublisher;
import java.time.Clock;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Resumen mensual al cliente (Stitch "Configuración" → "Resumen mensual por email", HU-CLI-007).
 * El dia 1 de cada mes publica, por empresa con actividad, el resumen del mes anterior; notifications envia el correo
 * (si la empresa no lo apago). Cada empresa recibe un solo resumen por mes aunque el job corra varias veces.
 */
public class MonthlySummaries {
    public static final String EVENT = "operations.customer.monthly-summary";

    /** Actividad de una empresa en un mes. */
    public record Summary(UUID customerId, String customerName, int servicesScheduled, int servicesFinalized,
                          int insects, int rodents, int alertsOpened, int alertsOpen) {
        boolean hadActivity() { return servicesScheduled > 0 || alertsOpened > 0; }
    }

    public interface Source {
        List<Summary> forMonth(YearMonth month);

        /** true si es la primera vez que se publica el resumen de esa empresa para ese mes. */
        boolean markSent(UUID customerId, YearMonth month);
    }

    private final Source source;
    private final EventPublisher events;
    private final Clock clock;

    public MonthlySummaries(Source source, EventPublisher events, Clock clock) {
        this.source = source;
        this.events = events;
        this.clock = clock;
    }

    /** Publica los resúmenes del mes anterior. Devuelve cuántos publicó. */
    public int run() {
        YearMonth month = YearMonth.now(clock).minusMonths(1);
        int sent = 0;
        for (Summary s : source.forMonth(month)) {
            if (!s.hadActivity() || !source.markSent(s.customerId(), month)) continue;
            events.publish(EVENT, Map.of(
                    "customerId", s.customerId().toString(), "customerName", s.customerName(), "period", month.toString(),
                    "servicesScheduled", s.servicesScheduled(), "servicesFinalized", s.servicesFinalized(),
                    "insects", s.insects(), "rodents", s.rodents(), "alertsOpened", s.alertsOpened(), "alertsOpen", s.alertsOpen()));
            sent++;
        }
        return sent;
    }
}
