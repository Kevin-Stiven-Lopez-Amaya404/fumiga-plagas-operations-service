package co.fumigaplagas.operations.adapter.in.rest;

import co.fumigaplagas.operations.domain.model.InspectionData;
import co.fumigaplagas.platform.security.AuthUser;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * FMP-SST-F-036 (formato en papel del cliente): por cada estacion de cebo de las ordenes del tecnico, lo que dejo la ultima
 * visita finalizada, para precargar el peso inicial, el rodenticida y su fecha de inicio. La app lo guarda para trabajar sin senal.
 */
@RestController
@RequestMapping("/api/v1")
public class LastReadingsController {
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    public LastReadingsController(JdbcTemplate jdbc, ObjectMapper json, Clock operationsClock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = operationsClock;
    }

    public record Reading(UUID stationId, Double baitInitialG, String rodenticide, String rodenticideSince) {}

    @GetMapping("/me/last-readings")
    public List<Reading> lastReadings(@AuthenticationPrincipal AuthUser user) {
        if (user == null || user.technicianId() == null) throw new AccessDeniedException("Solo para tecnicos");
        LocalDate today = LocalDate.now(clock);
        return jdbc.query("""
                SELECT DISTINCT ON (i.station_id) i.station_id, i.data::text AS data, o.scheduled_date
                FROM operations.inspection i JOIN operations.service_order o ON o.id = i.order_id
                WHERE i.station_type = 'EC' AND o.status = 'finalized'
                  AND i.station_id IN (SELECT s.station_id FROM operations.order_station s JOIN operations.service_order x ON x.id = s.order_id
                                       WHERE x.technician_id = ? AND x.scheduled_date BETWEEN ? AND ? AND x.status <> 'finalized' AND s.type = 'EC')
                ORDER BY i.station_id, o.scheduled_date DESC, i.device_recorded_at DESC""",
                (rs, n) -> {
                    var next = InspectionData.nextReading(read(rs.getString("data")), rs.getDate("scheduled_date").toLocalDate());
                    return new Reading(rs.getObject("station_id", UUID.class), next.baitInitialG(), next.rodenticide(), next.rodenticideSince());
                }, user.technicianId(), Date.valueOf(today.minusDays(14)), Date.valueOf(today.plusDays(1)));
    }

    private Map<String, Object> read(String data) {
        try {
            return json.readValue(data, MAP);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
