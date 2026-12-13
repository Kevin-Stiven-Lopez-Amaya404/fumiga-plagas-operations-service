package co.fumigaplagas.operations.adapter.out.persistence;

import co.fumigaplagas.operations.application.usecase.MonthlySummaries;
import co.fumigaplagas.operations.application.usecase.MonthlySummaries.Summary;
import java.sql.Date;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Datos del resumen mensual por empresa: servicios, capturas (mismas especies que Indicadores) y alertas. */
public class JdbcMonthlySummarySource implements MonthlySummaries.Source {
    private static final String INSECTS = "COALESCE((i.data->>'flies')::int,0)+COALESCE((i.data->>'mosquitoes')::int,0)+COALESCE((i.data->>'moths')::int,0)+COALESCE((i.data->>'midges')::int,0)"
            + "+COALESCE((i.data->>'wasps')::int,0)+COALESCE((i.data->>'cockroaches')::int,0)+COALESCE((i.data->>'ants')::int,0)"
            + "+COALESCE((i.data->>'spiders')::int,0)+COALESCE((i.data->>'others')::int,0)";
    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    private final JdbcTemplate jdbc;

    public JdbcMonthlySummarySource(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Summary> forMonth(YearMonth month) {
        Date from = Date.valueOf(month.atDay(1));
        Date to = Date.valueOf(month.atEndOfMonth());
        var start = month.atDay(1).atStartOfDay(BOGOTA).toOffsetDateTime();
        var end = month.plusMonths(1).atDay(1).atStartOfDay(BOGOTA).toOffsetDateTime();
        return jdbc.query("""
                WITH orders AS (
                    SELECT o.customer_id, max(o.customer_name) AS customer_name, count(*) AS scheduled,
                           count(*) FILTER (WHERE o.status = 'finalized') AS finalized
                    FROM operations.service_order o
                    WHERE o.scheduled_date BETWEEN ? AND ? AND o.status <> 'cancelled' GROUP BY o.customer_id),
                captures AS (
                    SELECT o.customer_id, COALESCE(sum(%s), 0) AS insects,
                           count(*) FILTER (WHERE i.data->>'rodentCaptured' = 'true') AS rodents
                    FROM operations.inspection i JOIN operations.service_order o ON o.id = i.order_id
                    WHERE o.scheduled_date BETWEEN ? AND ? GROUP BY o.customer_id),
                alerts AS (
                    SELECT a.customer_id, max(a.customer_name) AS customer_name,
                           count(*) FILTER (WHERE a.created_at >= ? AND a.created_at < ?) AS opened,
                           count(*) FILTER (WHERE a.status <> 'resolved') AS still_open
                    FROM operations.alert a GROUP BY a.customer_id)
                SELECT COALESCE(o.customer_id, a.customer_id) AS customer_id, COALESCE(o.customer_name, a.customer_name) AS customer_name,
                       COALESCE(o.scheduled, 0) AS scheduled, COALESCE(o.finalized, 0) AS finalized,
                       COALESCE(c.insects, 0) AS insects, COALESCE(c.rodents, 0) AS rodents,
                       COALESCE(a.opened, 0) AS opened, COALESCE(a.still_open, 0) AS still_open
                FROM orders o FULL JOIN alerts a ON a.customer_id = o.customer_id
                LEFT JOIN captures c ON c.customer_id = COALESCE(o.customer_id, a.customer_id)""".formatted(INSECTS),
                (rs, n) -> new Summary(rs.getObject("customer_id", UUID.class), rs.getString("customer_name"), rs.getInt("scheduled"),
                        rs.getInt("finalized"), rs.getInt("insects"), rs.getInt("rodents"), rs.getInt("opened"), rs.getInt("still_open")),
                from, to, from, to, start, end);
    }

    @Override
    public boolean markSent(UUID customerId, YearMonth month) {
        return jdbc.update("INSERT INTO operations.monthly_summary_sent (customer_id, period) VALUES (?, ?) ON CONFLICT DO NOTHING",
                customerId, month.toString()) == 1;
    }
}
