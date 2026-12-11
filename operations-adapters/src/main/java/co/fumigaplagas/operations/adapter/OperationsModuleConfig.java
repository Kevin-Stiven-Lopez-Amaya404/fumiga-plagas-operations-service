package co.fumigaplagas.operations.adapter;

import co.fumigaplagas.operations.adapter.out.customers.HttpCustomerCatalog;
import co.fumigaplagas.operations.adapter.out.persistence.JdbcAlertRepository;
import co.fumigaplagas.operations.adapter.out.persistence.JdbcFieldRecords;
import co.fumigaplagas.operations.adapter.out.persistence.JdbcOrderRepository;
import co.fumigaplagas.operations.adapter.out.persistence.JdbcProductRepository;
import co.fumigaplagas.operations.adapter.out.persistence.JdbcTechnicianRepository;
import co.fumigaplagas.operations.adapter.out.storage.LocalFileStorage;
import co.fumigaplagas.operations.application.port.in.FieldWorkUseCase;
import co.fumigaplagas.operations.application.port.in.InventoryUseCase;
import co.fumigaplagas.operations.application.port.in.ScheduleOrdersUseCase;
import co.fumigaplagas.operations.application.port.in.TechniciansUseCase;
import co.fumigaplagas.operations.application.port.out.CustomerCatalog;
import co.fumigaplagas.operations.application.port.out.EventPublisher;
import co.fumigaplagas.operations.application.usecase.FieldWork;
import co.fumigaplagas.operations.application.usecase.ManageAlerts;
import co.fumigaplagas.operations.application.usecase.ManageInventory;
import co.fumigaplagas.operations.application.usecase.ManageTechnicians;
import co.fumigaplagas.operations.application.usecase.ScheduleOrders;
import co.fumigaplagas.platform.outbox.JdbcOutbox;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;

/**
 * Wiring del modulo operations. Las fechas de negocio se evaluan en hora de Colombia (RNF-02).
 * CustomerCatalog llama a customers-service por HTTP (ADR-004).
 */
@Configuration
public class OperationsModuleConfig {

    @Bean
    Clock operationsClock() {
        return Clock.system(ZoneId.of("America/Bogota"));
    }

    @Bean
    JdbcTechnicianRepository technicianRepository(JdbcTemplate jdbc) { return new JdbcTechnicianRepository(jdbc); }

    @Bean
    JdbcProductRepository productRepository(JdbcTemplate jdbc) { return new JdbcProductRepository(jdbc); }

    @Bean
    JdbcOrderRepository orderRepository(JdbcTemplate jdbc) { return new JdbcOrderRepository(jdbc); }

    @Bean
    JdbcFieldRecords fieldRecords(JdbcTemplate jdbc, ObjectMapper json) { return new JdbcFieldRecords(jdbc, json); }

    @Bean
    EventPublisher operationsEvents(JdbcTemplate jdbc, ObjectMapper json) {
        return new JdbcOutbox(jdbc, json, "operations")::record;
    }

    @Bean
    TechniciansUseCase manageTechnicians(JdbcTechnicianRepository techs, Clock operationsClock) {
        return new ManageTechnicians(techs, operationsClock);
    }

    @Bean
    InventoryUseCase manageInventory(JdbcProductRepository products, Clock operationsClock) {
        return new ManageInventory(products, operationsClock);
    }

    @Bean
    CustomerCatalog customerCatalog(RestClient.Builder http, @Value("${fumiga.customers.url}") String customersUrl) {
        return new HttpCustomerCatalog(http, customersUrl);
    }

    @Bean
    ScheduleOrdersUseCase scheduleOrders(JdbcOrderRepository orders, JdbcTechnicianRepository techs,
                                         JdbcProductRepository products, CustomerCatalog catalog, JdbcFieldRecords records,
                                         EventPublisher operationsEvents) {
        return new ScheduleOrders(orders, techs, products, catalog, records, operationsEvents);
    }

    @Bean
    FieldWorkUseCase fieldWork(JdbcOrderRepository orders, JdbcProductRepository products, JdbcTechnicianRepository technicians,
                               JdbcFieldRecords records,
                               @Value("${fumiga.storage.dir:./data/files}") String storageDir,
                               EventPublisher operationsEvents, Clock operationsClock, ManageAlerts alerts) {
        return new FieldWork(orders, products, technicians, records, new LocalFileStorage(Path.of(storageDir)), operationsEvents,
                operationsClock, alerts);
    }

    /** HU-ADM-012: alertas (RN-OPS-08). Se ejecutan dentro de la transaccion de la sincronizacion al finalizar. */
    @Bean
    ManageAlerts manageAlerts(JdbcTemplate jdbc, JdbcFieldRecords records, ScheduleOrdersUseCase scheduleOrders,
                              EventPublisher operationsEvents, Clock operationsClock) {
        return new ManageAlerts(new JdbcAlertRepository(jdbc), records, scheduleOrders, operationsEvents, operationsClock);
    }

    /** Resumen mensual al cliente: el job lo publica el dia 1; notifications envia el correo. */
    @Bean
    co.fumigaplagas.operations.application.usecase.MonthlySummaries monthlySummaries(JdbcTemplate jdbc, EventPublisher operationsEvents,
                                                                                    Clock operationsClock) {
        return new co.fumigaplagas.operations.application.usecase.MonthlySummaries(
                new co.fumigaplagas.operations.adapter.out.persistence.JdbcMonthlySummarySource(jdbc), operationsEvents, operationsClock);
    }

    @Bean
    co.fumigaplagas.operations.adapter.in.schedule.MonthlySummaryJob monthlySummaryJob(
            co.fumigaplagas.operations.application.usecase.MonthlySummaries monthlySummaries,
            org.springframework.transaction.support.TransactionTemplate tx) {
        return new co.fumigaplagas.operations.adapter.in.schedule.MonthlySummaryJob(monthlySummaries, tx);
    }
}
