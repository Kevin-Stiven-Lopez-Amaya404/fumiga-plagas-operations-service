package co.fumigaplagas.operations.application.usecase;

import co.fumigaplagas.operations.application.port.in.ScheduleOrdersUseCase;
import co.fumigaplagas.operations.application.port.out.CustomerCatalog;
import co.fumigaplagas.operations.application.port.out.CustomerCatalog.SiteInfo;
import co.fumigaplagas.operations.application.port.out.EventPublisher;
import co.fumigaplagas.operations.application.port.out.FieldRecords;
import co.fumigaplagas.operations.application.port.out.OrderRepository;
import co.fumigaplagas.operations.application.port.out.ProductRepository;
import co.fumigaplagas.operations.application.port.out.TechnicianRepository;
import co.fumigaplagas.operations.domain.OperationsException;
import co.fumigaplagas.operations.domain.model.License;
import co.fumigaplagas.operations.domain.model.Recurrence;
import co.fumigaplagas.operations.domain.model.ServiceOrder;
import co.fumigaplagas.operations.domain.model.ServiceOrder.PlannedProduct;
import co.fumigaplagas.operations.domain.model.ServiceOrder.ScopeStation;
import co.fumigaplagas.operations.domain.model.ServiceOrder.SiteSnapshot;
import co.fumigaplagas.operations.domain.model.Technician;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class ScheduleOrders implements ScheduleOrdersUseCase {
    private final OrderRepository orders;
    private final TechnicianRepository technicians;
    private final ProductRepository products;
    private final CustomerCatalog catalog;
    private final FieldRecords records;
    private final EventPublisher events;

    public ScheduleOrders(OrderRepository orders, TechnicianRepository technicians, ProductRepository products,
                          CustomerCatalog catalog, FieldRecords records, EventPublisher events) {
        this.orders = orders;
        this.technicians = technicians;
        this.products = products;
        this.catalog = catalog;
        this.records = records;
        this.events = events;
    }

    @Override
    public List<ServiceOrder> create(CreateCommand c) {
        SiteInfo site = catalog.site(c.customerId(), c.siteId())
                .orElseThrow(() -> OperationsException.notFound("OPS_SITE_NOT_FOUND", "La sede no existe o no pertenece al cliente"));
        if (!site.customerActive()) {
            throw OperationsException.conflict("OPS_CUSTOMER_INACTIVE", "El cliente esta inactivo: no recibe ordenes nuevas (RN-CUS-03)");
        }
        if (c.serviceType() == null || c.serviceType().isBlank()) {
            throw OperationsException.invalid("OPS_SERVICE_TYPE", "Indica el tipo de servicio");
        }
        List<ScopeStation> scope = scope(site, c.stationIds());
        List<PlannedProduct> planned = planned(c.products());

        Recurrence.Frequency freq = c.recurrence() == null ? Recurrence.Frequency.ONCE : c.recurrence();
        LocalDate until = c.until() != null ? c.until() : site.contractEndsOn();
        List<LocalDate> dates = Recurrence.dates(c.date(), freq, until);
        UUID group = dates.size() > 1 ? UUID.randomUUID() : null;

        SiteSnapshot snapshot = new SiteSnapshot(site.customerName(), site.siteName(), site.siteAddress(),
                site.contactName(), site.contactPhone());
        List<ServiceOrder> created = new ArrayList<>();
        for (LocalDate date : dates) {
            ServiceOrder order = new ServiceOrder(UUID.randomUUID(), orders.nextCode(date.getYear()), c.customerId(),
                    c.siteId(), snapshot, c.serviceType().trim(), date, c.slotStart(), c.slotEnd(), c.technicianId(),
                    ServiceOrder.Status.SCHEDULED, null, group, scope, planned);
            if (c.technicianId() != null) validateAssignment(order);
            orders.insert(order);
            if (c.priceCop() != null) orders.setPrice(order.id(), checkedPrice(c.priceCop()));
            events.publish("operations.order.scheduled", event(order));
            created.add(order);
        }
        return created;
    }

    @Override
    public ServiceOrder assign(UUID orderId, UUID technicianId, LocalDate date, LocalTime slotStart, LocalTime slotEnd) {
        ServiceOrder current = get(orderId);
        ServiceOrder updated = current.assign(technicianId,
                date == null ? current.date() : date,
                slotStart == null ? current.slotStart() : slotStart,
                slotEnd == null ? current.slotEnd() : slotEnd);
        if (technicianId != null) validateAssignment(updated);
        orders.update(updated);
        events.publish("operations.order.rescheduled", event(updated));
        return updated;
    }

    @Override
    public ServiceOrder cancel(UUID orderId, String reason) {
        ServiceOrder cancelled = get(orderId).cancel(reason);
        orders.update(cancelled);
        events.publish("operations.order.cancelled", event(cancelled));
        return cancelled;
    }

    @Override
    public List<ServiceOrder> search(OrderRepository.Filter filter) {
        return orders.search(filter);
    }

    @Override
    public OrderDetail detail(UUID orderId) {
        ServiceOrder order = get(orderId);
        return new OrderDetail(order, records.inspections(orderId), records.skipped(orderId), records.applications(orderId),
                records.signatures(orderId), records.photos(orderId), records.progress(orderId).missingToFinalize(order),
                records.visit(orderId), orders.priceOf(orderId));
    }

    @Override
    public OrderDetail setPrice(UUID orderId, long priceCop) {
        ServiceOrder order = get(orderId);
        Long current = orders.priceOf(orderId);
        if (order.status() == ServiceOrder.Status.CANCELLED
                || (order.status() == ServiceOrder.Status.FINALIZED && current != null)) {
            throw OperationsException.conflict("OPS_PRICE_LOCKED", order.status() == ServiceOrder.Status.CANCELLED
                    ? "La orden " + order.code() + " esta cancelada"
                    : "La orden " + order.code() + " ya se cobro con " + current + ": corrige la cuenta de cobro en Facturacion");
        }
        orders.setPrice(orderId, checkedPrice(priceCop));
        events.publish("operations.order.priced", Map.of("orderId", orderId.toString(), "code", order.code(),
                "priceCop", priceCop, "status", order.status().name()));
        return detail(orderId);
    }

    private static long checkedPrice(long priceCop) {
        if (priceCop < 0) throw OperationsException.invalid("OPS_PRICE", "El valor del servicio no puede ser negativo");
        return priceCop;
    }

    /** RN-OPS-02 (CAP vigente en la fecha) y RN-OPS-03 (sin cruces de franja y sin pasar la capacidad diaria). */
    private void validateAssignment(ServiceOrder order) {
        Technician tech = technicians.findById(order.technicianId())
                .orElseThrow(() -> OperationsException.notFound("OPS_TECH_NOT_FOUND", "Tecnico no encontrado"));
        License license = technicians.currentLicense(tech.id()).orElse(null);
        if (license == null || !license.isValidOn(order.date())) {
            throw OperationsException.conflict("OPS_LICENSE_EXPIRED",
                    tech.fullName() + " no tiene CAP vigente para el " + order.date() + " (RN-OPS-02)");
        }
        List<ServiceOrder> sameDay = orders.activeOfTechnicianOn(tech.id(), order.date()).stream()
                .filter(o -> !o.id().equals(order.id())).toList();
        sameDay.stream().filter(order::overlaps).findFirst().ifPresent(o -> {
            throw OperationsException.conflict("OPS_SCHEDULE_OVERLAP",
                    tech.fullName() + " ya tiene la orden " + o.code() + " de " + o.slotStart() + " a " + o.slotEnd() + " (RN-OPS-03)");
        });
        if (sameDay.size() >= tech.dailyCapacity()) {
            throw OperationsException.conflict("OPS_TECH_CAPACITY",
                    tech.fullName() + " ya tiene " + sameDay.size() + " ordenes ese dia (capacidad " + tech.dailyCapacity() + ")");
        }
    }

    private List<ScopeStation> scope(SiteInfo site, List<UUID> stationIds) {
        if (stationIds == null || stationIds.isEmpty()) return site.activeStations();
        Set<UUID> wanted = new HashSet<>(stationIds);
        List<ScopeStation> scope = site.activeStations().stream().filter(s -> wanted.contains(s.stationId())).toList();
        if (scope.size() != wanted.size()) {
            throw OperationsException.invalid("OPS_ORDER_SCOPE", "Alguna estacion no existe, esta retirada o no es de la sede");
        }
        return scope;
    }

    private List<PlannedProduct> planned(List<PlannedProductInput> inputs) {
        if (inputs == null) return List.of();
        return inputs.stream().map(p -> {
            var product = products.findById(p.productId())
                    .orElseThrow(() -> OperationsException.invalid("OPS_PRODUCT_NOT_FOUND", "Producto no encontrado"));
            return new PlannedProduct(product.id(), product.commercialName(), p.dose());
        }).toList();
    }

    private ServiceOrder get(UUID id) {
        return orders.findById(id).orElseThrow(() -> OperationsException.notFound("OPS_ORDER_NOT_FOUND", "Orden no encontrada"));
    }

    private static Map<String, Object> event(ServiceOrder o) {
        Map<String, Object> m = new HashMap<>();
        m.put("orderId", o.id().toString());
        m.put("code", o.code());
        m.put("customerId", o.customerId().toString());
        m.put("siteId", o.siteId().toString());
        m.put("date", o.date().toString());
        m.put("status", o.status().name());
        if (o.technicianId() != null) m.put("technicianId", o.technicianId().toString());
        return m;
    }
}
