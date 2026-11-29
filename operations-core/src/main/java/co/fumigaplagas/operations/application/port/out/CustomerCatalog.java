package co.fumigaplagas.operations.application.port.out;

import co.fumigaplagas.operations.domain.model.ServiceOrder.ScopeStation;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Lo que operations necesita saber del dominio customers. operations NO lee el esquema customers: este puerto lo implementa
 * un adaptador HTTP contra la API publica de customers-service (ADR-004).
 */
public interface CustomerCatalog {

    Optional<SiteInfo> site(UUID customerId, UUID siteId);

    /** frequency: WEEKLY | BIWEEKLY | MONTHLY del plan vigente, o null si no hay contrato activo. */
    record SiteInfo(String customerName, boolean customerActive, String siteName, String siteAddress, String contactName,
                    String contactPhone, String frequency, LocalDate contractEndsOn, List<ScopeStation> activeStations) {}
}
