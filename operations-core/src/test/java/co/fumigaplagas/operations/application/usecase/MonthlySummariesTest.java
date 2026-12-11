package co.fumigaplagas.operations.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;

import co.fumigaplagas.operations.application.usecase.MonthlySummaries.Summary;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MonthlySummariesTest {
    final UUID active = UUID.randomUUID();
    final UUID idle = UUID.randomUUID();
    final List<Map<String, Object>> published = new ArrayList<>();
    final Set<String> sent = new HashSet<>();
    final List<YearMonth> asked = new ArrayList<>();
    // 1 de diciembre de 2026, 7:00 en Bogota: el resumen es de noviembre
    final Clock clock = Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneId.of("America/Bogota"));

    final MonthlySummaries summaries = new MonthlySummaries(new MonthlySummaries.Source() {
        public List<Summary> forMonth(YearMonth month) {
            asked.add(month);
            return List.of(new Summary(active, "Empresa Ejemplo S.A.", 2, 2, 37, 1, 1, 0),
                    new Summary(idle, "Sin Actividad S.A.S.", 0, 0, 0, 0, 0, 0));
        }

        public boolean markSent(UUID customerId, YearMonth month) {
            return sent.add(customerId + "/" + month);
        }
    }, (type, data) -> published.add(Map.of("type", type, "data", data)), clock);

    @Test
    void publicaElMesAnteriorSoloParaQuienTuvoActividadYUnaSolaVez() {
        assertEquals(1, summaries.run());
        assertEquals(0, summaries.run()); // el job corrio dos veces

        assertEquals(List.of(YearMonth.of(2026, 11), YearMonth.of(2026, 11)), asked);
        assertEquals(1, published.size());
        assertEquals(MonthlySummaries.EVENT, published.get(0).get("type"));
        @SuppressWarnings("unchecked") Map<String, Object> data = (Map<String, Object>) published.get(0).get("data");
        assertEquals(active.toString(), data.get("customerId"));
        assertEquals("2026-11", data.get("period"));
        assertEquals(37, data.get("insects"));
        assertEquals(2, data.get("servicesFinalized"));
    }
}
