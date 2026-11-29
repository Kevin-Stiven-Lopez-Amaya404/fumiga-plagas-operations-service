package co.fumigaplagas.operations.adapter.out.customers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class HttpCustomerCatalogTest {
    static final UUID CUSTOMER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final UUID SITE = UUID.fromString("00000000-0000-0000-0000-000000005101");

    RestClient.Builder builder = RestClient.builder();
    MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    HttpCustomerCatalog catalog = new HttpCustomerCatalog(builder, "http://customers");

    @Test
    void mapsTheSiteAndLeavesOutRetiredStations() {
        server.expect(requestTo("http://customers/api/v1/customers/" + CUSTOMER)).andRespond(withSuccess("""
                {"customer":{"legalName":"Empresa Ejemplo S.A.","status":"ACTIVE","nit":{"value":"900123456-7"}},
                 "sites":[{"site":{"id":"%s","name":"Bodega 42","address":"Cra 1","city":"Bogota"},"stationCount":2}],
                 "contacts":[{"fullName":"Otro","phone":"1","primary":false},
                             {"fullName":"Carlos Mendoza","phone":"300","primary":true}],
                 "contract":{"endsOn":"2027-01-31"},"plan":{"frequency":"BIWEEKLY"}}""".formatted(SITE),
                MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://customers/api/v1/sites/" + SITE + "/stations")).andRespond(withSuccess("""
                [{"id":"%s","type":"EC","code":"EC-01","zone":"A","qrCode":"q1","status":"ACTIVE"},
                 {"id":"%s","type":"UV","code":"UV-02","zone":"B","qrCode":"q2","status":"RETIRED"}]"""
                .formatted(UUID.randomUUID(), UUID.randomUUID()), MediaType.APPLICATION_JSON));

        var info = catalog.site(CUSTOMER, SITE).orElseThrow();

        assertThat(info.customerName()).isEqualTo("Empresa Ejemplo S.A.");
        assertThat(info.customerActive()).isTrue();
        assertThat(info.siteAddress()).isEqualTo("Cra 1, Bogota");
        assertThat(info.contactName()).isEqualTo("Carlos Mendoza");
        assertThat(info.frequency()).isEqualTo("BIWEEKLY");
        assertThat(info.contractEndsOn()).isEqualTo(LocalDate.of(2027, 1, 31));
        assertThat(info.activeStations()).extracting(s -> s.code()).containsExactly("EC-01");
        server.verify();
    }

    @Test
    void unknownCustomerIsEmpty() {
        server.expect(requestTo("http://customers/api/v1/customers/" + CUSTOMER)).andRespond(withResourceNotFound());
        assertThat(catalog.site(CUSTOMER, SITE)).isEmpty();
    }
}
