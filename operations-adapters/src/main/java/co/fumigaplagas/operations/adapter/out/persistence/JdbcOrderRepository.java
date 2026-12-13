package co.fumigaplagas.operations.adapter.out.persistence;

import co.fumigaplagas.operations.application.port.out.OrderRepository;
import co.fumigaplagas.operations.domain.model.ServiceOrder;
import co.fumigaplagas.operations.domain.model.ServiceOrder.PlannedProduct;
import co.fumigaplagas.operations.domain.model.ServiceOrder.ScopeStation;
import co.fumigaplagas.operations.domain.model.ServiceOrder.SiteSnapshot;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

public class JdbcOrderRepository implements OrderRepository {
    private final JdbcTemplate jdbc;

    public JdbcOrderRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String nextCode(int year) {
        Long n = jdbc.queryForObject("SELECT nextval('operations.order_code_seq')", Long.class);
        return "OS-" + year + "-" + n;
    }

    @Override
    public void insert(ServiceOrder o) {
        SiteSnapshot s = o.site();
        jdbc.update("""
                INSERT INTO operations.service_order (id, code, customer_id, site_id, customer_name, site_name, site_address,
                  contact_name, contact_phone, service_type, scheduled_date, slot_start, slot_end, technician_id, status,
                  cancel_reason, recurrence_group_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                o.id(), o.code(), o.customerId(), o.siteId(), s.customerName(), s.siteName(), s.siteAddress(),
                s.contactName(), s.contactPhone(), o.serviceType(), Date.valueOf(o.date()), Time.valueOf(o.slotStart()),
                Time.valueOf(o.slotEnd()), o.technicianId(), status(o), o.cancelReason(), o.recurrenceGroupId());
        for (ScopeStation st : o.scope()) {
            jdbc.update("INSERT INTO operations.order_station (order_id, station_id, type, code, zone, qr_code) VALUES (?, ?, ?, ?, ?, ?)",
                    o.id(), st.stationId(), st.type(), st.code(), st.zone(), st.qrCode());
        }
        for (PlannedProduct p : o.plannedProducts()) {
            jdbc.update("INSERT INTO operations.order_planned_product (order_id, product_id, dose) VALUES (?, ?, ?)",
                    o.id(), p.productId(), p.dose());
        }
    }

    @Override
    public void update(ServiceOrder o) {
        jdbc.update("""
                UPDATE operations.service_order SET scheduled_date = ?, slot_start = ?, slot_end = ?, technician_id = ?,
                  status = ?, cancel_reason = ?, updated_at = now() WHERE id = ?""",
                Date.valueOf(o.date()), Time.valueOf(o.slotStart()), Time.valueOf(o.slotEnd()), o.technicianId(), status(o),
                o.cancelReason(), o.id());
    }

    @Override
    public Long priceOf(UUID orderId) {
        // queryForList: price_cop NULL (orden sin valor) no puede ir en un Optional
        List<Long> price = jdbc.queryForList("SELECT price_cop FROM operations.service_order WHERE id = ?", Long.class, orderId);
        return price.isEmpty() ? null : price.get(0);
    }

    @Override
    public void setPrice(UUID orderId, Long priceCop) {
        jdbc.update("UPDATE operations.service_order SET price_cop = ?, updated_at = now() WHERE id = ?", priceCop, orderId);
    }

    @Override
    public Optional<ServiceOrder> findById(UUID id) {
        return jdbc.query("SELECT * FROM operations.service_order WHERE id = ?", (rs, i) -> order(rs), id).stream().findFirst();
    }

    @Override
    public List<ServiceOrder> activeOfTechnicianOn(UUID technicianId, java.time.LocalDate date) {
        return jdbc.query("""
                SELECT * FROM operations.service_order
                WHERE technician_id = ? AND scheduled_date = ? AND status <> 'cancelled'""",
                (rs, i) -> order(rs), technicianId, Date.valueOf(date));
    }

    @Override
    public List<ServiceOrder> search(Filter f) {
        StringBuilder sql = new StringBuilder("SELECT * FROM operations.service_order WHERE 1 = 1");
        List<Object> args = new ArrayList<>();
        if (f.from() != null) { sql.append(" AND scheduled_date >= ?"); args.add(Date.valueOf(f.from())); }
        if (f.to() != null) { sql.append(" AND scheduled_date <= ?"); args.add(Date.valueOf(f.to())); }
        if (f.status() != null) { sql.append(" AND status = ?"); args.add(f.status().name().toLowerCase(Locale.ROOT)); }
        if (f.technicianId() != null) { sql.append(" AND technician_id = ?"); args.add(f.technicianId()); }
        if (f.customerId() != null) { sql.append(" AND customer_id = ?"); args.add(f.customerId()); }
        if (f.unassignedOnly()) sql.append(" AND technician_id IS NULL");
        sql.append(" ORDER BY scheduled_date, slot_start, code LIMIT 500");
        // shortcut: carga alcance y productos por orden (N+1); con miles de ordenes por pantalla, pasar a una consulta agrupada.
        return jdbc.query(sql.toString(), (rs, i) -> order(rs), args.toArray());
    }

    private ServiceOrder order(ResultSet rs) throws SQLException {
        UUID id = rs.getObject("id", UUID.class);
        List<ScopeStation> scope = jdbc.query("""
                SELECT station_id, type, code, zone, qr_code FROM operations.order_station WHERE order_id = ?
                ORDER BY type, code""",
                (r, i) -> new ScopeStation(r.getObject("station_id", UUID.class), r.getString("type"), r.getString("code"),
                        r.getString("zone"), r.getString("qr_code")), id);
        List<PlannedProduct> planned = jdbc.query("""
                SELECT pp.product_id, p.commercial_name, pp.dose FROM operations.order_planned_product pp
                JOIN operations.product p ON p.id = pp.product_id WHERE pp.order_id = ? ORDER BY p.commercial_name""",
                (r, i) -> new PlannedProduct(r.getObject("product_id", UUID.class), r.getString("commercial_name"),
                        r.getString("dose")), id);
        return new ServiceOrder(id, rs.getString("code"), rs.getObject("customer_id", UUID.class),
                rs.getObject("site_id", UUID.class),
                new SiteSnapshot(rs.getString("customer_name"), rs.getString("site_name"), rs.getString("site_address"),
                        rs.getString("contact_name"), rs.getString("contact_phone")),
                rs.getString("service_type"), rs.getDate("scheduled_date").toLocalDate(),
                rs.getTime("slot_start").toLocalTime(), rs.getTime("slot_end").toLocalTime(),
                rs.getObject("technician_id", UUID.class),
                ServiceOrder.Status.valueOf(rs.getString("status").toUpperCase(Locale.ROOT)), rs.getString("cancel_reason"),
                rs.getObject("recurrence_group_id", UUID.class), scope, planned);
    }

    private static String status(ServiceOrder o) {
        return o.status().name().toLowerCase(Locale.ROOT);
    }
}
