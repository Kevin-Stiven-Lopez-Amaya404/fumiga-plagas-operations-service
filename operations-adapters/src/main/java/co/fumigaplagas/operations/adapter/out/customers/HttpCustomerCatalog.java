package co.fumigaplagas.operations.adapter.out.customers;

import co.fumigaplagas.operations.application.port.out.CustomerCatalog;
import co.fumigaplagas.operations.domain.model.ServiceOrder.ScopeStation;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * ADR-004: operations consulta a customers-service por su API publica (/api/v1/customers, /api/v1/sites), nunca su esquema.
 * Reenvia el JWT de quien hace la peticion (crear ordenes es de ADMIN, igual que leer clientes).
 * shortcut: sin token de servicio a servicio; si operations llega a llamar a customers fuera de una peticion de ADMIN
 * (tareas programadas, eventos), emitir un token tecnico en iam-service.
 */
public class HttpCustomerCatalog implements CustomerCatalog {
    private final RestClient http;

    public HttpCustomerCatalog(RestClient.Builder builder, String customersBaseUrl) {
        this.http = builder.baseUrl(customersBaseUrl).requestInterceptor((req, body, exec) -> {
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
                String auth = attrs.getRequest().getHeader(HttpHeaders.AUTHORIZATION);
                if (auth != null) req.getHeaders().set(HttpHeaders.AUTHORIZATION, auth);
            }
            return exec.execute(req, body);
        }).build();
    }

    // Solo los campos que operations usa del contrato de customers-service.
    record Detail(Customer customer, List<SiteView> sites, List<Contact> contacts, Contract contract, Plan plan) {}
    record Customer(String legalName, String status) {}
    record SiteView(Site site) {}
    record Site(UUID id, String name, String address, String city) {}
    record Contact(String fullName, String phone, boolean primary) {}
    record Contract(LocalDate endsOn) {}
    record Plan(String frequency) {}
    record Station(UUID id, String type, String code, String zone, String qrCode, String status) {}

    @Override
    public Optional<SiteInfo> site(UUID customerId, UUID siteId) {
        Detail detail;
        try {
            detail = http.get().uri("/api/v1/customers/{id}", customerId).retrieve().body(Detail.class);
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        }
        return detail.sites().stream().map(SiteView::site).filter(s -> s.id().equals(siteId)).findFirst().map(site -> {
            Contact contact = detail.contacts().stream().filter(Contact::primary).findFirst().orElse(null);
            Station[] stations = http.get().uri("/api/v1/sites/{id}/stations", siteId).retrieve().body(Station[].class);
            List<ScopeStation> scope = Arrays.stream(stations)
                    .filter(s -> !"RETIRED".equals(s.status())) // RN-CUS-05
                    .map(s -> new ScopeStation(s.id(), s.type(), s.code(), s.zone(), s.qrCode()))
                    .toList();
            return new SiteInfo(detail.customer().legalName(), "ACTIVE".equals(detail.customer().status()),
                    site.name(), site.address() + ", " + site.city(),
                    contact == null ? null : contact.fullName(), contact == null ? null : contact.phone(),
                    detail.plan() == null ? null : detail.plan().frequency(),
                    detail.contract() == null ? null : detail.contract().endsOn(), scope);
        });
    }
}
