package co.fumigaplagas.operations.adapter.in.rest;

import co.fumigaplagas.operations.application.port.in.FieldWorkUseCase;
import co.fumigaplagas.operations.application.port.in.ScheduleOrdersUseCase;
import co.fumigaplagas.operations.application.port.in.ScheduleOrdersUseCase.CreateCommand;
import co.fumigaplagas.operations.application.port.in.ScheduleOrdersUseCase.OrderDetail;
import co.fumigaplagas.operations.application.port.in.ScheduleOrdersUseCase.PlannedProductInput;
import co.fumigaplagas.operations.application.port.out.OrderRepository;
import co.fumigaplagas.operations.domain.model.Recurrence;
import co.fumigaplagas.operations.domain.model.ServiceOrder;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** API del administrador para ordenes y agenda: HU-ADM-008, 009, 010. */
@RestController
@RequestMapping("/api/v1/orders")
public class OrdersController {
    private final ScheduleOrdersUseCase schedule;
    private final FieldWorkUseCase field;
    private final TransactionTemplate tx;

    public OrdersController(ScheduleOrdersUseCase schedule, FieldWorkUseCase field, TransactionTemplate tx) {
        this.schedule = schedule;
        this.field = field;
        this.tx = tx;
    }

    public record ProductRequest(@NotNull UUID productId, String dose) {}

    public record CreateOrderRequest(@NotNull UUID customerId, @NotNull UUID siteId, @NotBlank String serviceType,
                                     @NotNull LocalDate date, @NotNull LocalTime slotStart, @NotNull LocalTime slotEnd,
                                     UUID technicianId, Recurrence.Frequency recurrence, LocalDate until,
                                     List<UUID> stationIds, List<@Valid ProductRequest> products, @PositiveOrZero Long priceCop) {}

    public record PriceRequest(@NotNull @PositiveOrZero Long priceCop) {}

    public record AssignmentRequest(UUID technicianId, LocalDate date, LocalTime slotStart, LocalTime slotEnd) {}

    public record CancelRequest(@NotBlank String reason) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public List<ServiceOrder> create(@Valid @RequestBody CreateOrderRequest r) {
        var products = r.products() == null ? List.<PlannedProductInput>of()
                : r.products().stream().map(p -> new PlannedProductInput(p.productId(), p.dose())).toList();
        var cmd = new CreateCommand(r.customerId(), r.siteId(), r.serviceType(), r.date(), r.slotStart(), r.slotEnd(),
                r.technicianId(), r.recurrence(), r.until(), r.stationIds(), products, r.priceCop());
        // Toda la serie recurrente en una transaccion: o se crean todas las visitas o ninguna.
        return tx.execute(s -> schedule.create(cmd));
    }

    @GetMapping
    public List<ServiceOrder> search(@RequestParam(required = false) LocalDate from,
                                     @RequestParam(required = false) LocalDate to,
                                     @RequestParam(required = false) ServiceOrder.Status status,
                                     @RequestParam(required = false) UUID technicianId,
                                     @RequestParam(required = false) UUID customerId,
                                     @RequestParam(defaultValue = "false") boolean unassigned) {
        return schedule.search(new OrderRepository.Filter(from, to, status, technicianId, customerId, unassigned));
    }

    @GetMapping("/{id}")
    public OrderDetail detail(@PathVariable UUID id) {
        return schedule.detail(id);
    }

    @PutMapping("/{id}/price")
    public OrderDetail price(@PathVariable UUID id, @Valid @RequestBody PriceRequest r) {
        return tx.execute(s -> schedule.setPrice(id, r.priceCop()));
    }

    @PatchMapping("/{id}/assignment")
    public ServiceOrder assign(@PathVariable UUID id, @RequestBody AssignmentRequest r) {
        return tx.execute(s -> schedule.assign(id, r.technicianId(), r.date(), r.slotStart(), r.slotEnd()));
    }

    @PostMapping("/{id}/cancel")
    public ServiceOrder cancel(@PathVariable UUID id, @Valid @RequestBody CancelRequest r) {
        return tx.execute(s -> schedule.cancel(id, r.reason()));
    }

    /** Admin y tecnico (SecurityConfig). */
    @GetMapping("/{id}/photos/{photoId}")
    public ResponseEntity<byte[]> photo(@PathVariable UUID id, @PathVariable UUID photoId) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).body(field.photo(id, photoId));
    }
}
