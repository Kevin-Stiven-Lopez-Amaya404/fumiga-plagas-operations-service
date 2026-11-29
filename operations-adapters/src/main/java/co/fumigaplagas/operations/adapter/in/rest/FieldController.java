package co.fumigaplagas.operations.adapter.in.rest;

import co.fumigaplagas.operations.application.port.in.FieldWorkUseCase;
import co.fumigaplagas.operations.application.port.in.FieldWorkUseCase.FieldDay;
import co.fumigaplagas.operations.application.port.in.FieldWorkUseCase.SyncItem;
import co.fumigaplagas.operations.application.port.in.FieldWorkUseCase.SyncResult;
import co.fumigaplagas.platform.security.AuthUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** API de la app del tecnico: HU-TEC-002..009 y sincronizacion sin conexion (ADR-003). Solo TECHNICIAN. */
@RestController
@RequestMapping("/api/v1")
public class FieldController {
    private final FieldWorkUseCase field;
    private final TransactionTemplate tx;
    private final Clock clock;

    public FieldController(FieldWorkUseCase field, TransactionTemplate tx, Clock operationsClock) {
        this.field = field;
        this.tx = tx;
        this.clock = operationsClock;
    }

    public record SyncRequest(@NotNull @Size(max = 500) List<SyncItem> items) {}

    public record SyncResponse(List<SyncResult> results) {}

    /** Por defecto hoy y manana (ADR-003: lo que el tecnico descarga al iniciar el dia). */
    @GetMapping("/me/orders")
    public FieldDay myOrders(@AuthenticationPrincipal AuthUser user,
                             @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
        LocalDate today = LocalDate.now(clock);
        return field.myOrders(technician(user), from == null ? today : from, to == null ? today.plusDays(1) : to);
    }

    /** Una transaccion por elemento: un rechazo no deshace lo demas que ya se acepto. */
    @PostMapping("/sync")
    public SyncResponse sync(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody SyncRequest request) {
        UUID tech = technician(user);
        return new SyncResponse(request.items().stream()
                .map(item -> tx.execute(s -> field.syncOne(tech, item)))
                .toList());
    }

    @PostMapping("/orders/{orderId}/photos")
    @ResponseStatus(HttpStatus.CREATED)
    public void photo(@AuthenticationPrincipal AuthUser user, @PathVariable UUID orderId,
                      @RequestParam UUID photoId, @RequestParam(required = false) UUID stationId,
                      @RequestParam(required = false) Instant takenAt, @RequestPart("file") MultipartFile file)
            throws IOException {
        UUID tech = technician(user);
        byte[] bytes = file.getBytes();
        tx.executeWithoutResult(s -> field.addPhoto(tech, orderId, photoId, stationId, takenAt, bytes, file.getContentType()));
    }

    private static UUID technician(AuthUser user) {
        if (user == null || user.technicianId() == null) throw new AccessDeniedException("Solo para tecnicos");
        return user.technicianId();
    }
}
