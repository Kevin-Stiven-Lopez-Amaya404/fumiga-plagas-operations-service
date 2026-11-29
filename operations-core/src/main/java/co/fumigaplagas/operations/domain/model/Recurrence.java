package co.fumigaplagas.operations.domain.model;

import co.fumigaplagas.operations.domain.OperationsException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** RN-OPS-04: fechas de una orden recurrente, desde la primera hasta la fecha limite (incluida). */
public final class Recurrence {
    public enum Frequency { ONCE, WEEKLY, BIWEEKLY, MONTHLY }

    /** Tope de seguridad: un ano de visitas semanales. */
    public static final int MAX_OCCURRENCES = 53;

    private Recurrence() {}

    public static List<LocalDate> dates(LocalDate first, Frequency frequency, LocalDate until) {
        if (frequency == Frequency.ONCE) return List.of(first);
        if (until == null || until.isBefore(first)) {
            throw OperationsException.invalid("OPS_RECURRENCE_UNTIL", "La recurrencia necesita una fecha limite posterior a la primera visita");
        }
        List<LocalDate> out = new ArrayList<>();
        for (int i = 0; ; i++) {
            LocalDate d = switch (frequency) {
                case WEEKLY -> first.plusWeeks(i);
                case BIWEEKLY -> first.plusWeeks(2L * i);
                case MONTHLY -> first.plusMonths(i); // 31 ene -> 28/29 feb -> 31 mar: se ancla siempre al dia original
                case ONCE -> first;
            };
            if (d.isAfter(until)) break;
            if (out.size() == MAX_OCCURRENCES) {
                throw OperationsException.invalid("OPS_RECURRENCE_TOO_LONG", "La recurrencia genera mas de " + MAX_OCCURRENCES + " visitas");
            }
            out.add(d);
        }
        return out;
    }
}
