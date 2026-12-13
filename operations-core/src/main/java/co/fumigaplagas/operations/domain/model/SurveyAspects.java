package co.fumigaplagas.operations.domain.model;

import co.fumigaplagas.operations.domain.OperationsException;
import java.util.List;

/**
 * Encuesta de satisfaccion (dueño, 2026-12-13): el cliente que recibio el servicio dice como le fue, que le gusto y que se puede
 * mejorar. Los aspectos son fijos para poder contarlos en el tablero.
 */
public final class SurveyAspects {
    public static final List<String> ALL = List.of("PUNCTUALITY", "TECHNICIAN", "EXPLANATION", "CLEANLINESS", "RESULT");

    private SurveyAspects() {}

    /** Valida y guarda en el orden fijo, sin repetidos: ["RESULT","PUNCTUALITY"] -> "PUNCTUALITY,RESULT"; vacio -> null. */
    public static String normalize(List<String> aspects) {
        if (aspects == null || aspects.isEmpty()) return null;
        for (String a : aspects) {
            if (!ALL.contains(a)) throw OperationsException.invalid("OPS_SURVEY_ASPECT", "Aspecto desconocido: " + a);
        }
        return String.join(",", ALL.stream().filter(aspects::contains).toList());
    }

    public static List<String> parse(String stored) {
        return stored == null || stored.isBlank() ? List.of() : List.of(stored.split(","));
    }
}
