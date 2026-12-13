package co.fumigaplagas.operations.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.fumigaplagas.operations.application.port.in.FieldWorkUseCase.SyncItem;
import co.fumigaplagas.operations.application.port.in.FieldWorkUseCase.SyncResult;
import co.fumigaplagas.operations.application.port.in.ScheduleOrdersUseCase.CreateCommand;
import co.fumigaplagas.operations.domain.OperationsException;
import co.fumigaplagas.operations.domain.model.InspectionData;
import co.fumigaplagas.operations.domain.model.License;
import co.fumigaplagas.operations.domain.model.Ppe;
import co.fumigaplagas.operations.domain.model.Product;
import co.fumigaplagas.operations.domain.model.ProductLot;
import co.fumigaplagas.operations.domain.model.Recurrence;
import co.fumigaplagas.operations.domain.model.ServiceOrder;
import co.fumigaplagas.operations.domain.model.Technician;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OrdersR2Test {
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 20);
    private static final Clock CLOCK = Clock.fixed(TODAY.atTime(8, 0).atZone(ZoneId.of("America/Bogota")).toInstant(), ZoneId.of("America/Bogota"));
    private static final LocalTime NINE = LocalTime.of(9, 0), ELEVEN = LocalTime.of(11, 0);

    private final InMemoryOperations db = new InMemoryOperations();
    private final ScheduleOrders schedule = new ScheduleOrders(db.orderRepo, db.techRepo, db.productRepo, db.catalog, db.records, db.bus);
    private final FieldWork field = new FieldWork(db.orderRepo, db.productRepo, db.techRepo, db.records, db.files, db.bus, CLOCK, o -> {});

    private final UUID customer = UUID.randomUUID();

    private CreateCommand once(UUID site, UUID tech, LocalDate date, LocalTime start, LocalTime end) {
        return new CreateCommand(customer, site, "Control integral de roedores", date, start, end, tech,
                Recurrence.Frequency.ONCE, null, null, List.of(), null);
    }

    // ---------- Programacion (HU-ADM-008 / 010) ----------

    @Test
    void creaOrdenConCodigoConsecutivoYCopiaDelAlcance() {
        UUID site = db.addSite(true, 28, LocalDate.of(2026, 12, 31));
        ServiceOrder o = schedule.create(once(site, null, TODAY, NINE, ELEVEN)).get(0);
        assertEquals("OS-2026-131", o.code());
        assertEquals(28, o.scope().size());
        assertEquals("Bodega 42", o.site().siteName());
        assertNull(o.technicianId());
        assertEquals(List.of("operations.order.scheduled"), db.events);
    }

    @Test
    void cadaOrdenLlevaSuValorQueSeCorrigeMientrasNoEsteCancelada() {
        UUID site = db.addSite(true, 3, LocalDate.of(2026, 12, 31));
        var c = once(site, null, TODAY, NINE, ELEVEN);
        ServiceOrder o = schedule.create(new CreateCommand(c.customerId(), c.siteId(), c.serviceType(), c.date(), c.slotStart(), c.slotEnd(),
                null, c.recurrence(), null, null, List.of(), 180_000L)).get(0);
        assertEquals(180_000L, schedule.detail(o.id()).priceCop());
        assertEquals(250_000L, schedule.setPrice(o.id(), 250_000).priceCop());
        assertTrue(db.events.contains("operations.order.priced"));
        assertEquals("OPS_PRICE", assertThrows(OperationsException.class, () -> schedule.setPrice(o.id(), -1)).code());
        schedule.cancel(o.id(), "El cliente no estaba");
        assertEquals("OPS_PRICE_LOCKED", assertThrows(OperationsException.class, () -> schedule.setPrice(o.id(), 1)).code());
        assertNull(schedule.detail(schedule.create(once(site, null, TODAY, NINE, ELEVEN)).get(0).id()).priceCop()); // sin valor
    }

    @Test
    void rn_cus_03_clienteInactivoNoRecibeOrdenes() {
        UUID site = db.addSite(false, 3, LocalDate.of(2026, 12, 31));
        assertEquals("OPS_CUSTOMER_INACTIVE", assertThrows(OperationsException.class,
                () -> schedule.create(once(site, null, TODAY, NINE, ELEVEN))).code());
    }

    @Test
    void rn_ops_04_recurrenciaQuincenalHastaElFinDelContrato() {
        UUID site = db.addSite(true, 3, LocalDate.of(2026, 12, 31));
        var orders = schedule.create(new CreateCommand(customer, site, "Control", TODAY, NINE, ELEVEN, null,
                Recurrence.Frequency.BIWEEKLY, null, null, List.of(), null));
        assertEquals(List.of(TODAY, TODAY.plusWeeks(2), TODAY.plusWeeks(4), TODAY.plusWeeks(6), TODAY.plusWeeks(8), TODAY.plusWeeks(10)),
                orders.stream().map(ServiceOrder::date).toList());
        assertTrue(orders.stream().allMatch(o -> o.recurrenceGroupId() != null && o.recurrenceGroupId().equals(orders.get(0).recurrenceGroupId())));
    }

    @Test
    void recurrenciaMensualSeAnclaAlDiaOriginal() {
        assertEquals(List.of(LocalDate.of(2026, 1, 31), LocalDate.of(2026, 2, 28), LocalDate.of(2026, 3, 31)),
                Recurrence.dates(LocalDate.of(2026, 1, 31), Recurrence.Frequency.MONTHLY, LocalDate.of(2026, 3, 31)));
    }

    @Test
    void rn_ops_02_noSeAsignaTecnicoConCapVencidoEnLaFecha() {
        UUID site = db.addSite(true, 3, LocalDate.of(2026, 12, 31));
        Technician t = db.addTech(4, TODAY.plusDays(5));
        schedule.create(once(site, t.id(), TODAY.plusDays(5), NINE, ELEVEN)); // vence ese dia: todavia vale
        assertEquals("OPS_LICENSE_EXPIRED", assertThrows(OperationsException.class,
                () -> schedule.create(once(site, t.id(), TODAY.plusDays(6), NINE, ELEVEN))).code());
    }

    @Test
    void rn_ops_03_sinCrucesDeFranjaNiSobreCapacidad() {
        UUID site = db.addSite(true, 3, LocalDate.of(2026, 12, 31));
        Technician t = db.addTech(2, LocalDate.of(2028, 1, 1));
        schedule.create(once(site, t.id(), TODAY, NINE, ELEVEN));
        assertEquals("OPS_SCHEDULE_OVERLAP", assertThrows(OperationsException.class,
                () -> schedule.create(once(site, t.id(), TODAY, LocalTime.of(10, 0), LocalTime.of(12, 0)))).code());
        schedule.create(once(site, t.id(), TODAY, ELEVEN, LocalTime.of(13, 0))); // pegada, no se cruza
        assertEquals("OPS_TECH_CAPACITY", assertThrows(OperationsException.class,
                () -> schedule.create(once(site, t.id(), TODAY, LocalTime.of(14, 0), LocalTime.of(16, 0)))).code());
    }

    @Test
    void reasignarDesdeLaAgendaYCancelar() {
        UUID site = db.addSite(true, 3, LocalDate.of(2026, 12, 31));
        Technician t = db.addTech(4, LocalDate.of(2028, 1, 1));
        ServiceOrder o = schedule.create(once(site, null, TODAY, NINE, ELEVEN)).get(0);
        ServiceOrder moved = schedule.assign(o.id(), t.id(), TODAY.plusDays(1), LocalTime.of(14, 0), LocalTime.of(16, 0));
        assertEquals(t.id(), moved.technicianId());
        assertEquals(TODAY.plusDays(1), moved.date());
        assertEquals("OPS_CANCEL_REASON", assertThrows(OperationsException.class, () -> schedule.cancel(o.id(), " ")).code());
        assertEquals(ServiceOrder.Status.CANCELLED, schedule.cancel(o.id(), "Lluvia").status());
        assertEquals("OPS_ORDER_NOT_PLANNABLE", assertThrows(OperationsException.class,
                () -> schedule.assign(o.id(), t.id(), TODAY, NINE, ELEVEN)).code());
    }

    // ---------- Campo (HU-TEC-003..009) y sincronizacion (ADR-003) ----------

    private record Fixture(Technician tech, ServiceOrder order, ProductLot lot) {}

    private Fixture inProgressOrder(int stations) {
        UUID site = db.addSite(true, stations, LocalDate.of(2026, 12, 31));
        Technician t = db.addTech(4, LocalDate.of(2028, 1, 1));
        ServiceOrder o = schedule.create(once(site, t.id(), TODAY, NINE, ELEVEN)).get(0);
        Product p = new Product(UUID.randomUUID(), "Bromadiolona", "Bromadiolona", "ICA 4821", "Rodenticida", "kg", BigDecimal.ONE);
        db.productList.add(p);
        ProductLot lot = new ProductLot(UUID.randomUUID(), p.id(), "BR-2025-09", LocalDate.of(2027, 1, 1), new BigDecimal("2.0"));
        db.lots.put(lot.id(), lot);
        assertEquals("ACCEPTED", sync(t, o, "START", Map.of()).result());
        return new Fixture(t, db.orders.get(o.id()), lot);
    }

    private SyncResult sync(Technician t, ServiceOrder o, String type, Map<String, Object> payload) {
        return field.syncOne(t.id(), new SyncItem(UUID.randomUUID(), type, o.id(), payload, CLOCK.instant()));
    }

    private static Map<String, Object> ecData() {
        return Map.of("baitConsumptionPct", 25, "rodentCaptured", false, "baitReplaced", true, "stationStatus", "GOOD");
    }

    @Test
    void vayEnCaminoPasaAEnRutaAvisaYLuegoSePuedeIniciar() {
        UUID site = db.addSite(true, 1, LocalDate.of(2026, 12, 31));
        Technician t = db.addTech(4, LocalDate.of(2028, 1, 1));
        Technician other = db.addTech(5, LocalDate.of(2028, 1, 1));
        ServiceOrder o = schedule.create(once(site, t.id(), TODAY, NINE, ELEVEN)).get(0);

        assertTrue(sync(other, o, "EN_ROUTE", Map.of()).reason().contains("no esta asignada"));
        assertEquals("ACCEPTED", sync(t, o, "EN_ROUTE", Map.of()).result());
        assertEquals(ServiceOrder.Status.EN_ROUTE, db.orders.get(o.id()).status());
        assertTrue(db.events.contains("operations.order.en-route"));
        assertEquals("ACCEPTED", sync(t, o, "EN_ROUTE", Map.of()).result(), "reintentar no es error");
        assertEquals("ACCEPTED", sync(t, o, "START", Map.of()).result());
        assertEquals(ServiceOrder.Status.IN_PROGRESS, db.orders.get(o.id()).status());
    }

    @Test
    void unaCasaSinEstacionesSeProgramaYSeFinalizaConLasFirmas() {
        Fixture f = inProgressOrder(0);
        Technician t = f.tech();
        ServiceOrder o = f.order();
        assertTrue(o.scope().isEmpty());
        assertEquals("ACCEPTED", sync(t, o, "APPLICATION", Map.of("lotId", f.lot().id().toString(), "quantity", "0.2", "area", "Toda la casa")).result());
        sync(t, o, "SIGNATURE", Map.of("signer", "TECHNICIAN", "signerName", "Roberto Mendoza", "svgPath", "M1 1 L2 2"));
        sync(t, o, "SIGNATURE", Map.of("signer", "CUSTOMER", "signerName", "Pedro Perez", "svgPath", "M1 1 L3 3"));
        assertEquals("ACCEPTED", sync(t, o, "FINALIZE", Map.of()).result());
        assertEquals(ServiceOrder.Status.FINALIZED, db.orders.get(o.id()).status());
    }

    @Test
    void flujoCompletoHastaFinalizarYPublicarEvento() {
        Fixture f = inProgressOrder(2);
        var st = f.order().scope();
        assertEquals("ACCEPTED", sync(f.tech(), f.order(), "INSPECTION", Map.of("stationId", st.get(0).stationId().toString(), "data", ecData())).result());
        assertEquals("ACCEPTED", sync(f.tech(), f.order(), "SKIP_STATION", Map.of("stationId", st.get(1).stationId().toString(), "reason", "Area cerrada por produccion")).result());
        assertEquals("ACCEPTED", sync(f.tech(), f.order(), "APPLICATION", Map.of("lotId", f.lot().id().toString(), "quantity", "0.56", "area", "Perimetro")).result());
        assertEquals(0, new BigDecimal("1.44").compareTo(db.lots.get(f.lot().id()).stock()));
        sync(f.tech(), f.order(), "SIGNATURE", Map.of("signer", "TECHNICIAN", "signerName", "Roberto Mendoza", "svgPath", "M1 1 L2 2"));
        sync(f.tech(), f.order(), "SIGNATURE", Map.of("signer", "CUSTOMER", "signerName", "Carlos Mendoza", "svgPath", "M1 1 L3 3"));

        assertEquals("ACCEPTED", sync(f.tech(), f.order(), "FINALIZE", Map.of()).result());
        assertEquals(ServiceOrder.Status.FINALIZED, db.orders.get(f.order().id()).status());
        assertTrue(db.events.contains("operations.order.finalized"));
    }

    @Test
    void formatoOrdenDeServicio_aplicacionInfestacionYCedula() {
        // FMP-SST-F-037: organismo objetivo, metodo, quimico/fisico; percepcion de infestacion; CC de quien firma
        Fixture f = inProgressOrder(1);
        assertEquals("ACCEPTED", sync(f.tech(), f.order(), "APPLICATION", Map.of("lotId", f.lot().id().toString(), "quantity", "0.2",
                "area", "Areas totales", "targetPest", "Roedores", "method", "Aspersion", "controlType", "CHEMICAL")).result());
        assertEquals("REJECTED", sync(f.tech(), f.order(), "APPLICATION", Map.of("lotId", f.lot().id().toString(), "quantity", "0.1",
                "controlType", "BIOLOGICO")).result());
        assertEquals("REJECTED", sync(f.tech(), f.order(), "FINDINGS", Map.of("infestationLevel", "ALTA")).result());
        assertEquals("ACCEPTED", sync(f.tech(), f.order(), "FINDINGS", Map.of("infestationLevel", "NONE", "findings", "Sin evidencia")).result());
        assertEquals("Sin evidencia", db.records.visit(f.order().id()).findings());
        assertEquals("ACCEPTED", sync(f.tech(), f.order(), "SIGNATURE", Map.of("signer", "CUSTOMER", "signerName", "Encargado",
                "signerDocument", "1077840532", "svgPath", "M1 1 L2 2")).result());
        assertEquals("REJECTED", sync(f.tech(), f.order(), "SIGNATURE", Map.of("signer", "CUSTOMER", "signerName", "Encargado",
                "signerDocument", "<script>", "svgPath", "M1 1 L2 2")).result());
    }

    @Test
    void rn_ops_06_noSeFinalizaIncompletaYDiceQueFalta() {
        Fixture f = inProgressOrder(3);
        SyncResult r = sync(f.tech(), f.order(), "FINALIZE", Map.of());
        assertEquals("REJECTED", r.result());
        assertTrue(r.reason().contains("3 estacion(es) sin inspeccionar"));
        assertTrue(r.reason().contains("firma del cliente"));
    }

    @Test
    void adr003_reenviarElMismoElementoEsDuplicadoYNoDescuentaDosVeces() {
        Fixture f = inProgressOrder(1);
        var item = new SyncItem(UUID.randomUUID(), "APPLICATION", f.order().id(),
                Map.of("lotId", f.lot().id().toString(), "quantity", "0.5"), CLOCK.instant());
        assertEquals("ACCEPTED", field.syncOne(f.tech().id(), item).result());
        assertEquals("DUPLICATE", field.syncOne(f.tech().id(), item).result());
        assertEquals(0, new BigDecimal("1.5").compareTo(db.lots.get(f.lot().id()).stock()));
    }

    @Test
    void rn_ops_07_sinStockOLoteVencidoSeRechaza() {
        Fixture f = inProgressOrder(1);
        assertEquals("REJECTED", sync(f.tech(), f.order(), "APPLICATION", Map.of("lotId", f.lot().id().toString(), "quantity", "5")).result());
        ProductLot old = new ProductLot(UUID.randomUUID(), f.lot().productId(), "BR-OLD", TODAY.minusDays(1), BigDecimal.TEN);
        db.lots.put(old.id(), old);
        assertTrue(sync(f.tech(), f.order(), "APPLICATION", Map.of("lotId", old.id().toString(), "quantity", "1")).reason().contains("vencido"));
    }

    @Test
    void otroTecnicoOrdenNoIniciadaYEstacionAjenaSeRechazan() {
        Fixture f = inProgressOrder(1);
        Technician other = db.addTech(4, LocalDate.of(2028, 1, 1));
        assertTrue(sync(other, f.order(), "START", Map.of()).reason().contains("no esta asignada"));
        assertTrue(sync(f.tech(), f.order(), "INSPECTION", Map.of("stationId", UUID.randomUUID().toString(), "data", ecData()))
                .reason().contains("no pertenece al alcance"));

        UUID site = db.addSite(true, 1, LocalDate.of(2026, 12, 31));
        ServiceOrder notStarted = schedule.create(once(site, f.tech().id(), TODAY, LocalTime.of(14, 0), LocalTime.of(15, 0))).get(0);
        assertTrue(sync(f.tech(), notStarted, "NO_APPLICATION", Map.of()).reason().contains("Inicia la orden"));
    }

    @Test
    void rn_ops_05_datosDeInspeccionSegunElTipo() {
        assertEquals(25, InspectionData.validate("EC", ecData()).get("baitConsumptionPct"));
        assertThrows(OperationsException.class, () -> InspectionData.validate("EC",
                Map.of("baitConsumptionPct", 30, "rodentCaptured", false, "baitReplaced", false, "stationStatus", "GOOD")));
        assertEquals(0, InspectionData.validate("TP", Map.of("cockroaches", 2)).get("ants"));
        assertThrows(OperationsException.class, () -> InspectionData.validate("UV", Map.of("flies", -1, "lampStatus", "OK")));
        assertThrows(OperationsException.class, () -> InspectionData.validate("UV", Map.of("flies", 3)));
    }

    @Test
    void formatosEnPapel_pesoDelCeboEspeciesYRangoAutomatico() {
        // FMP-SST-F-036: 5 g -> 2 g = 60 % consumido; evidencia muerto = capturado; caja suelta
        var ec = InspectionData.validate("EC", Map.of("baitInitialG", 5.0, "baitFinalG", 2, "evidence", "DEAD", "baitReplaced", true,
                "baitNewG", 5, "rodenticide", "Brodifacoum", "rodenticideSince", "2026-11-15", "stationStatus", "LOOSE"));
        assertEquals(60, ec.get("baitConsumptionPct"));
        assertEquals(true, ec.get("rodentCaptured"));
        assertEquals("Brodifacoum", ec.get("rodenticide"));
        assertEquals(0, InspectionData.consumedPct(5, 5.4)); // pesa mas por humedad: 0 %, no negativo
        assertThrows(OperationsException.class, () -> InspectionData.validate("EC", Map.of("baitInitialG", 0, "baitFinalG", 0,
                "evidence", "NONE", "baitReplaced", false, "stationStatus", "GOOD")));
        assertThrows(OperationsException.class, () -> InspectionData.validate("EC", Map.of("baitInitialG", 5, "baitFinalG", 2,
                "evidence", "NONE", "baitReplaced", false, "rodenticideSince", "15/11/2026", "stationStatus", "GOOD")));
        // FMP-SST-F-034: conteo por especie (mosca 150, polilla 8) y el rango se calcula solo
        var uv = InspectionData.validate("UV", Map.of("flies", 150, "moths", 8, "unitCleaned", true, "lampStatus", "OK"));
        assertEquals("100+", uv.get("catchRange"));
        assertEquals(0, uv.get("midges"));
        assertEquals("26-50", InspectionData.rangeOf(26));
        assertEquals("1-25", InspectionData.rangeOf(25));
        // la visita siguiente precarga: si se cambio el cebo, el peso nuevo y la fecha de esa visita
        var next = InspectionData.nextReading(ec, java.time.LocalDate.of(2026, 11, 30));
        assertEquals(5.0, next.baitInitialG());
        assertEquals("2026-11-30", next.rodenticideSince());
        var kept = InspectionData.nextReading(InspectionData.validate("EC", Map.of("baitInitialG", 5, "baitFinalG", 3.5, "evidence", "NONE",
                "baitReplaced", false, "rodenticide", "Brodifacoum", "rodenticideSince", "2026-11-15", "stationStatus", "GOOD")), java.time.LocalDate.of(2026, 11, 30));
        assertEquals(3.5, kept.baitInitialG());
        assertEquals("2026-11-15", kept.rodenticideSince());
    }

    @Test
    void fotosIdempotentesYConLimiteDeTamano() {
        Fixture f = inProgressOrder(1);
        UUID photo = UUID.randomUUID();
        field.addPhoto(f.tech().id(), f.order().id(), photo, null, null, new byte[] {1, 2, 3}, "image/jpeg");
        field.addPhoto(f.tech().id(), f.order().id(), photo, null, null, new byte[] {9}, "image/jpeg");
        assertEquals(3, field.photo(f.order().id(), photo).length);
        assertEquals("OPS_PHOTO_SIZE", assertThrows(OperationsException.class, () -> field.addPhoto(f.tech().id(), f.order().id(),
                UUID.randomUUID(), null, null, new byte[FieldWork.MAX_PHOTO_BYTES + 1], "image/jpeg")).code());
    }

    @Test
    void misOrdenesExcluyeCanceladasEIncluyeLotesUtilizables() {
        Fixture f = inProgressOrder(1);
        UUID site = db.addSite(true, 1, LocalDate.of(2026, 12, 31));
        ServiceOrder other = schedule.create(once(site, f.tech().id(), TODAY.plusDays(1), NINE, ELEVEN)).get(0);
        schedule.cancel(other.id(), "Cliente reprogramo");
        var day = field.myOrders(f.tech().id(), TODAY, TODAY.plusDays(1));
        assertEquals(1, day.orders().size());
        assertEquals("BR-2025-09", day.lots().get(0).lotNumber());
        // HU-TEC-010: su CAP; HU-TEC-003: EPP de la orden (RN-OPS-12)
        assertEquals(f.tech().code(), day.me().code());
        assertEquals(License.Status.VALID, day.me().licenseStatus());
        assertEquals(Ppe.BASE, day.ppe().get(f.order().id()));
    }
}
