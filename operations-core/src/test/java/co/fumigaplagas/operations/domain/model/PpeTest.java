package co.fumigaplagas.operations.domain.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class PpeTest {
    @Test
    void baseParaTodoServicioYExtrasSegunCategoriaSinRepetir() {
        assertEquals(Ppe.BASE, Ppe.forCategories(List.of("Rodenticida", "Gel")));
        assertEquals(List.of("Overol de manga larga", "Botas de seguridad", "Guantes de nitrilo",
                        "Respirador con filtro para vapores organicos", "Gafas de seguridad", "Tapabocas"),
                Ppe.forCategories(Arrays.asList("Insecticida", "DESINFECTANTE", null)));
    }
}
