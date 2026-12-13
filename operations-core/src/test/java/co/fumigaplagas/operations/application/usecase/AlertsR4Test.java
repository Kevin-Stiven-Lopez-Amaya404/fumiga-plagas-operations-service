package co.fumigaplagas.operations.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.fumigaplagas.operations.application.port.in.FieldWorkUseCase.SyncItem;
import co.fumigaplagas.operations.application.port.in.ScheduleOrdersUseCase.CreateCommand;
import co.fumigaplagas.operations.application.port.out.AlertRepository;
import co.fumigaplagas.operations.domain.OperationsException;
import co.fumigaplagas.operations.domain.model.Alert;
import co.fumigaplagas.operations.domain.model.AlertRules;
import co.fumigaplagas.operations.domain.model.Recurrence;
import co.fumigaplagas.operations.domain.model.ServiceOrder;
import co.fumigaplagas.operations.domain.model.ServiceOrder.ScopeStation;
import co.fumigaplagas.operations.domain.model.Technician;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class AlertsR4Test {
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 20);
    private static final Clock CLOCK = Clock.fixed(TODAY.atTime(8, 0).atZone(ZoneId.of("America/Bogota")).toInstant(), ZoneId.of("America/Bogota"));

    private final InMemoryOperations db = new InMemoryOperations();
    private final Map<UUID, Alert> stored = new HashMap<>();
    private final AtomicLong seq = new AtomicLong();
    private final AlertRepository repo = new AlertRepository() {
        public boolean insert(Alert a) {
            boolean dup = a.orderId() != null && a.stationId() != null && stored.values().stream().anyMatch(x ->
                    a.orderId().equals(x.orderId()) && a.stationId().equals(x.stationId()) && a.type() == x.type());
            if (!dup) stored.put(a.id(), a);
            return !dup;
        }
        public void update(Alert a) { stored.put(a.id(), a); }
        public Optional<Alert> findById(UUID id) { return Optional.ofNullable(stored.get(id)); }
        public List<Alert> search(Filter f) {
            return stored.values().stream().filter(a -> (f.status() == null || a.status() == f.status())
                    && (f.customerId() == null || a.customerId().equals(f.customerId()))).toList();
        }
        public List<Alert> findByCorrectiveOrder(UUID orderId) { return stored.values().stream().filter(a -> orderId.equals(a.correctiveOrderId())).toList(); }
        public long nextSequence() { return seq.incrementAndGet(); }
    };
    private final ScheduleOrders schedule = new ScheduleOrders(db.orderRepo, db.techRepo, db.productRepo, db.catalog, db.records, db.bus);
    private final ManageAlerts alerts = new ManageAlerts(repo, db.records, schedule, db.bus, CLOCK);
    private final FieldWork field = new FieldWork(db.orderRepo, db.productRepo, db.techRepo, db.records, db.files, db.bus, CLOCK, alerts);
    private final UUID customer = UUID.randomUUID();

    private ServiceOrder finalizeWith(int stations, Map<String, Object> firstStation) {
        UUID site = db.addSite(true, stations, LocalDate.of(2026, 12, 31));
        Technician t = db.addTech(4, LocalDate.of(2028, 1, 1));
        ServiceOrder o = schedule.create(new CreateCommand(customer, site, "Control", TODAY, LocalTime.of(9, 0), LocalTime.of(11, 0), t.id(),
                Recurrence.Frequency.ONCE, null, null, List.of())).get(0);
        sync(t, o, "START", Map.of());
        List<ScopeStation> scope = db.orders.get(o.id()).scope();
        sync(t, o, "INSPECTION", Map.of("stationId", scope.get(0).stationId().toString(), "data", firstStation));
        for (int i = 1; i < scope.size(); i++) sync(t, o, "SKIP_STATION", Map.of("stationId", scope.get(i).stationId().toString(), "reason", "Bodega cerrada"));
        sync(t, o, "NO_APPLICATION", Map.of());
        sync(t, o, "SIGNATURE", Map.of("signer", "TECHNICIAN", "signerName", "Roberto", "svgPath", "M1 1 L2 2"));
        sync(t, o, "SIGNATURE", Map.of("signer", "CUSTOMER", "signerName", "Carlos", "svgPath", "M1 1 L2 2"));
        assertEquals("ACCEPTED", sync(t, o, "FINALIZE", Map.of()).result());
        return db.orders.get(o.id());
    }

    private co.fumigaplagas.operations.application.port.in.FieldWorkUseCase.SyncResult sync(Technician t, ServiceOrder o, String type, Map<String, Object> p) {
        return field.syncOne(t.id(), new SyncItem(UUID.randomUUID(), type, o.id(), p, CLOCK.instant()));
    }

    @Test
    void alFinalizarSeLevantanLasAlertasDeLoQueEncontroElTecnico() {
        finalizeWith(2, Map.of("baitConsumptionPct", 100, "rodentCaptured", true, "baitReplaced", true, "stationStatus", "DAMAGED"));

        List<Alert> open = alerts.search(new AlertRepository.Filter(Alert.Status.OPEN, null, null), null);
        assertEquals(4, open.size()); // roedor (alta), cebo 100 % (media), danada (media), sin inspeccionar (baja)
        assertTrue(open.stream().anyMatch(a -> a.type() == Alert.Type.HIGH_BAIT_CONSUMPTION && a.severity() == Alert.Severity.MEDIUM));
        Alert rodent = open.stream().filter(a -> a.type() == Alert.Type.RODENT_CAPTURED).findFirst().orElseThrow();
        assertEquals(Alert.Severity.HIGH, rodent.severity());
        assertEquals(CLOCK.instant().plus(Duration.ofHours(24)), rodent.dueAt()); // RN-OPS-13
        assertTrue(rodent.code().startsWith("ALT-2026-"));
        assertTrue(open.stream().anyMatch(a -> a.type() == Alert.Type.STATION_DAMAGED && a.severity() == Alert.Severity.MEDIUM));
        assertTrue(open.stream().anyMatch(a -> a.type() == Alert.Type.STATION_NOT_INSPECTED && a.severity() == Alert.Severity.LOW));
    }

    @Test
    void laVisitaCorrectivaFinalizadaResuelveLaAlerta() {
        finalizeWith(1, Map.of("baitConsumptionPct", 50, "rodentCaptured", true, "baitReplaced", true, "stationStatus", "GOOD"));
        Alert rodent = alerts.search(new AlertRepository.Filter(null, null, null), null).get(0);

        ServiceOrder visit = alerts.scheduleCorrectiveVisit(rodent.id(), TODAY, LocalTime.of(14, 0), LocalTime.of(15, 0), null);
        assertEquals(Alert.Status.SCHEDULED, stored.get(rodent.id()).status());
        assertEquals(1, visit.scope().size()); // solo la estacion de la alerta

        alerts.onFinalized(visit);
        Alert done = stored.get(rodent.id());
        assertEquals(Alert.Status.RESOLVED, done.status());
        assertTrue(done.resolutionNote().contains(visit.code()));
        assertThrows(OperationsException.class, () -> alerts.resolve(rodent.id(), "otra vez"));
    }

    @Test
    void alertaManualYClienteSoloVeLasSuyas() {
        Alert manual = alerts.createManual(new ManageAlerts.ManualCommand(customer, UUID.randomUUID(), "Empresa", "Sede", null,
                "Avistamiento de cucarachas en cocina", null), Alert.Type.CUSTOMER_REQUEST);
        assertEquals(Alert.Severity.MEDIUM, manual.severity());
        assertEquals(1, alerts.search(new AlertRepository.Filter(null, null, null), customer).size());
        assertEquals(0, alerts.search(new AlertRepository.Filter(null, null, null), UUID.randomUUID()).size());
        assertThrows(OperationsException.class, () -> alerts.get(manual.id(), UUID.randomUUID()));
        assertEquals("OPS_ALERT_NOTE", assertThrows(OperationsException.class, () -> alerts.resolve(manual.id(), " ")).code());
    }

    @Test
    void reglasUvYTp() {
        UUID uv = UUID.randomUUID(), tp = UUID.randomUUID();
        ServiceOrder order = new ServiceOrder(UUID.randomUUID(), "OS-1", customer, UUID.randomUUID(),
                new ServiceOrder.SiteSnapshot("E", "S", "D", null, null), "Control", TODAY, LocalTime.of(9, 0), LocalTime.of(10, 0), null,
                ServiceOrder.Status.IN_PROGRESS, null, null,
                List.of(new ScopeStation(uv, "UV", "UV-01", "Cocina", "q1"), new ScopeStation(tp, "TP", "TP-01", "Cocina", "q2")), List.of());
        var drafts = AlertRules.evaluate(order, Map.of(
                uv, Map.of("flies", 15, "moths", 5, "lampStatus", "NEEDS_CLEANING"),
                tp, Map.of("cockroaches", 9, "structuralBreach", true)), Map.of());
        assertEquals(List.of(Alert.Type.HIGH_CAPTURES, Alert.Type.LAMP_FAILURE, Alert.Type.STRUCTURAL_BREACH), new ArrayList<>(drafts.stream().map(Alert.Draft::type).toList()));
        assertEquals(Alert.Severity.HIGH, drafts.get(2).severity()); // RN-OPS-08: brecha estructural = alta
        assertEquals(Alert.Severity.LOW, drafts.get(1).severity()); // limpieza = baja
    }

    @Test
    void rangoUvAltoGeneraAlerta() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        ServiceOrder order = new ServiceOrder(UUID.randomUUID(), "OS-1", customer, UUID.randomUUID(),
                new ServiceOrder.SiteSnapshot("E", "S", "D", null, null), "Control", TODAY, LocalTime.of(9, 0), LocalTime.of(10, 0), null,
                ServiceOrder.Status.IN_PROGRESS, null, null,
                List.of(new ScopeStation(a, "UV", "UV-01", null, "q1"), new ScopeStation(b, "UV", "UV-02", null, "q2")), List.of());
        var drafts = AlertRules.evaluate(order, Map.of(
                a, Map.of("catchRange", "1-25", "lampStatus", "OK"),
                b, Map.of("catchRange", "51-75", "lampStatus", "OK")), Map.of());
        assertEquals(1, drafts.size());
        assertEquals("51-75 capturas en la lampara UV-02", drafts.get(0).title());
    }
}
