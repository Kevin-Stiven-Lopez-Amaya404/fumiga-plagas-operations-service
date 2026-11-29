package co.fumigaplagas.operations.adapter.in.rest;

import co.fumigaplagas.operations.application.port.in.InventoryUseCase;
import co.fumigaplagas.operations.application.port.in.InventoryUseCase.ProductData;
import co.fumigaplagas.operations.application.port.in.InventoryUseCase.ProductSummary;
import co.fumigaplagas.operations.application.port.in.TechniciansUseCase;
import co.fumigaplagas.operations.application.port.in.TechniciansUseCase.LicenseData;
import co.fumigaplagas.operations.application.port.in.TechniciansUseCase.RegisterCommand;
import co.fumigaplagas.operations.application.port.in.TechniciansUseCase.TechnicianSummary;
import co.fumigaplagas.operations.domain.model.License;
import co.fumigaplagas.operations.domain.model.Product;
import co.fumigaplagas.operations.domain.model.ProductLot;
import co.fumigaplagas.operations.domain.model.Technician;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** API de operations para R1: tecnicos/CAP (HU-ADM-006) e inventario (HU-ADM-007). Solo ADMIN. */
@RestController
@RequestMapping("/api/v1")
public class OperationsController {
    private final TechniciansUseCase technicians;
    private final InventoryUseCase inventory;
    private final TransactionTemplate tx;

    public OperationsController(TechniciansUseCase technicians, InventoryUseCase inventory, TransactionTemplate tx) {
        this.technicians = technicians;
        this.inventory = inventory;
        this.tx = tx;
    }

    public record LicenseRequest(@NotBlank String number, @NotBlank String issuer, @NotNull LocalDate issuedOn,
                                 @NotNull LocalDate expiresOn) {
        LicenseData toData() { return new LicenseData(number, issuer, issuedOn, expiresOn); }
    }

    public record TechnicianRequest(@NotBlank String fullName, @NotBlank String document, String phone,
                                    @NotBlank @Email String email, String zone, @Min(1) @Max(8) int dailyCapacity,
                                    @NotNull @Valid LicenseRequest license) {}

    public record ProductRequest(@NotBlank String commercialName, String activeIngredient, @NotBlank String registryNumber,
                                 String category, @NotBlank String unit, @NotNull @PositiveOrZero BigDecimal minStock) {}

    public record LotRequest(@NotBlank String lotNumber, @NotNull LocalDate expiresOn, @NotNull @PositiveOrZero BigDecimal stock) {}

    @GetMapping("/technicians")
    public List<TechnicianSummary> technicians() {
        return technicians.list();
    }

    @PostMapping("/technicians")
    @ResponseStatus(HttpStatus.CREATED)
    public Technician registerTechnician(@Valid @RequestBody TechnicianRequest r) {
        var cmd = new RegisterCommand(r.fullName(), r.document(), r.phone(), r.email(), r.zone(), r.dailyCapacity(),
                r.license().toData());
        return tx.execute(s -> technicians.register(cmd));
    }

    @PostMapping("/technicians/{id}/licenses")
    @ResponseStatus(HttpStatus.CREATED)
    public License renewLicense(@PathVariable UUID id, @Valid @RequestBody LicenseRequest r) {
        return tx.execute(s -> technicians.renewLicense(id, r.toData()));
    }

    @GetMapping("/products")
    public List<ProductSummary> products() {
        return inventory.list();
    }

    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    public Product registerProduct(@Valid @RequestBody ProductRequest r) {
        return tx.execute(s -> inventory.registerProduct(new ProductData(r.commercialName(), r.activeIngredient(),
                r.registryNumber(), r.category(), r.unit(), r.minStock())));
    }

    @PostMapping("/products/{id}/lots")
    @ResponseStatus(HttpStatus.CREATED)
    public ProductLot addLot(@PathVariable UUID id, @Valid @RequestBody LotRequest r) {
        return tx.execute(s -> inventory.addLot(id, r.lotNumber(), r.expiresOn(), r.stock()));
    }
}
