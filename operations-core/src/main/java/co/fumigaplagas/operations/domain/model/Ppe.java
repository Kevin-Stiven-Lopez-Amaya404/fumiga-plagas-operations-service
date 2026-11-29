package co.fumigaplagas.operations.domain.model;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * RN-OPS-12 (confirmadas por el dueno el 2026-11-29): elementos de proteccion personal (EPP) que el tecnico debe llevar,
 * segun la categoria de los productos previstos en la orden. La base aplica a todo servicio.
 */
public final class Ppe {
    public static final List<String> BASE = List.of("Overol de manga larga", "Botas de seguridad", "Guantes de nitrilo");

    private static final Map<String, List<String>> BY_CATEGORY = Map.of(
            "insecticida", List.of("Respirador con filtro para vapores organicos", "Gafas de seguridad"),
            "desinfectante", List.of("Gafas de seguridad", "Tapabocas"));

    private Ppe() {}

    public static List<String> forCategories(Collection<String> categories) {
        Set<String> out = new LinkedHashSet<>(BASE);
        for (String c : categories) {
            if (c != null) out.addAll(BY_CATEGORY.getOrDefault(c.trim().toLowerCase(), List.of()));
        }
        return List.copyOf(out);
    }
}
