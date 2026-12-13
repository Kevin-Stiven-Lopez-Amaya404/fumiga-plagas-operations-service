package co.fumigaplagas.operations.adapter.in.rest;

import co.fumigaplagas.operations.domain.model.SurveyAspects;
import java.sql.Date;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Encuesta de satisfaccion (dueño, 2026-12-13): lo que respondieron los clientes en los ultimos 90 dias. Que se puede mejorar,
 * contado por aspecto, y las ultimas respuestas con su comentario, para que la administracion actue.
 */
@RestController
public class SatisfactionController {
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public SatisfactionController(JdbcTemplate jdbc, Clock operationsClock) {
        this.jdbc = jdbc;
        this.clock = operationsClock;
    }

    public record Response(String orderCode, String customerName, String technicianName, int stars, List<String> liked,
                           List<String> improve, String comment, Instant ratedAt) {}

    public record Satisfaction(int responses, Double average, Map<String, Integer> liked, Map<String, Integer> improve, List<Response> latest) {}

    @GetMapping("/api/v1/dashboard/satisfaction")
    public Satisfaction satisfaction() {
        Date since = Date.valueOf(LocalDate.now(clock).minusDays(90));
        List<Response> all = jdbc.query("""
                SELECT o.code, o.customer_name, t.full_name, r.stars, r.liked, r.improve, r.comment, r.rated_at
                FROM operations.service_rating r JOIN operations.service_order o ON o.id = r.order_id
                LEFT JOIN operations.technician t ON t.id = o.technician_id
                WHERE r.rated_at >= ? ORDER BY r.rated_at DESC""",
                (rs, n) -> new Response(rs.getString(1), rs.getString(2), rs.getString(3), rs.getInt(4), SurveyAspects.parse(rs.getString(5)),
                        SurveyAspects.parse(rs.getString(6)), rs.getString(7), rs.getTimestamp(8).toInstant()), since);
        Map<String, Integer> liked = new LinkedHashMap<>(), improve = new LinkedHashMap<>();
        for (String a : SurveyAspects.ALL) {
            liked.put(a, (int) all.stream().filter(r -> r.liked().contains(a)).count());
            improve.put(a, (int) all.stream().filter(r -> r.improve().contains(a)).count());
        }
        Double avg = all.isEmpty() ? null : Math.round(all.stream().mapToInt(Response::stars).average().orElse(0) * 10) / 10.0;
        return new Satisfaction(all.size(), avg, liked, improve, all.stream().limit(10).toList());
    }
}
