package co.fumigaplagas.operations.adapter.in.rest;

import co.fumigaplagas.operations.domain.model.SurveyAspects;
import co.fumigaplagas.operations.domain.OperationsException;
import co.fumigaplagas.platform.security.AuthUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Cliente 2026-12-12: al terminar el servicio le llega al cliente una encuesta por WhatsApp y por correo.
 * El enlace es publico (sin iniciar sesion) y firmado; cada servicio se califica una sola vez, sea por la app o por el enlace.
 */
@RestController
@RequestMapping("/api/v1")
public class SurveyController {
    private final JdbcTemplate jdbc;
    private final String secret;
    private final String webUrl;

    public SurveyController(JdbcTemplate jdbc, @Value("${fumiga.jwt.secret}") String secret,
                            @Value("${fumiga.public-web-url:http://localhost:5173}") String webUrl) {
        this.jdbc = jdbc;
        this.secret = secret;
        this.webUrl = webUrl;
    }

    public record Survey(String orderCode, String customerName, String siteName, LocalDate date, String technicianName, boolean rated) {}

    /** liked / improve: aspectos de SurveyAspects (que le gusto y que se puede mejorar). */
    public record Answer(@Min(1) @Max(5) int stars, @Size(max = 500) String comment, @Size(max = 5) List<String> liked, @Size(max = 5) List<String> improve) {}

    /** Lo que el tecnico necesita para mandar la encuesta por WhatsApp desde su telefono. */
    public record Link(String url, String contactName, String contactPhone, String customerName) {}

    @GetMapping("/surveys/{token}")
    public Survey survey(@PathVariable String token) {
        UUID id = orderOf(token);
        List<Survey> s = jdbc.query("""
                SELECT o.code, o.customer_name, o.site_name, o.scheduled_date, t.full_name,
                       EXISTS (SELECT 1 FROM operations.service_rating r WHERE r.order_id = o.id) AS rated
                FROM operations.service_order o LEFT JOIN operations.technician t ON t.id = o.technician_id
                WHERE o.id = ? AND o.status = 'finalized'""",
                (rs, n) -> new Survey(rs.getString(1), rs.getString(2), rs.getString(3), rs.getDate(4).toLocalDate(), rs.getString(5), rs.getBoolean(6)), id);
        if (s.isEmpty()) throw notFound();
        return s.get(0);
    }

    @PostMapping("/surveys/{token}")
    @ResponseStatus(HttpStatus.CREATED)
    public void answer(@PathVariable String token, @Valid @RequestBody Answer a) {
        UUID id = orderOf(token);
        survey(token); // solo servicios finalizados
        String comment = a.comment() == null || a.comment().isBlank() ? null : a.comment().trim();
        int n = jdbc.update("""
                INSERT INTO operations.service_rating (order_id, stars, comment, liked, improve, rated_by, source)
                VALUES (?, ?, ?, ?, ?, NULL, 'LINK') ON CONFLICT (order_id) DO NOTHING""",
                id, a.stars(), comment, SurveyAspects.normalize(a.liked()), SurveyAspects.normalize(a.improve()));
        if (n == 0) throw OperationsException.conflict("OPS_RATING_EXISTS", "Este servicio ya fue calificado. ¡Gracias!");
    }

    @GetMapping("/me/orders/{id}/survey")
    public Link link(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id) {
        if (user == null || user.technicianId() == null) throw new AccessDeniedException("Solo para tecnicos");
        List<Link> l = jdbc.query("SELECT contact_name, contact_phone, customer_name FROM operations.service_order WHERE id = ? AND technician_id = ?",
                (rs, n) -> new Link(url(id), rs.getString(1), rs.getString(2), rs.getString(3)), id, user.technicianId());
        if (l.isEmpty()) throw OperationsException.notFound("OPS_ORDER_NOT_FOUND", "Orden no encontrada");
        return l.get(0);
    }

    private String url(UUID orderId) {
        return webUrl.replaceAll("/+$", "") + "/encuesta/" + SurveyLink.token(secret, orderId);
    }

    private UUID orderOf(String token) {
        return SurveyLink.verify(secret, token).orElseThrow(SurveyController::notFound);
    }

    private static OperationsException notFound() {
        return OperationsException.notFound("OPS_SURVEY_NOT_FOUND", "Encuesta no encontrada o el servicio aun no termina");
    }
}
