package co.fumigaplagas.operations.domain.model;

import co.fumigaplagas.operations.domain.OperationsException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * RN-OPS-05: el formulario de inspeccion depende del tipo de estacion. Valida y normaliza los datos que llegan del telefono.
 * Sigue los formatos en papel del cliente (FMP-SST-F-036 roedores y F-034 voladores, revisados el 2026-12-13).
 * EC: baitInitialG y baitFinalG (gramos; el % consumido se calcula) o, en apps viejas, baitConsumptionPct (0|25|50|75|100);
 *     evidence (NONE|ALIVE|DEAD|TRACES|GNAWED, de ahi sale rodentCaptured) o rodentCaptured; baitReplaced y baitNewG (peso del cebo
 *     nuevo); rodenticide y rodenticideSince (fecha en que empezo ese cebo); stationStatus (GOOD|LOOSE|DAMAGED|MISSING|REPLACED).
 * UV: conteos flies (mosca), mosquitoes (zancudo), midges (mosquito), moths (polilla), wasps (avispa), others; el servidor agrega
 *     catchRange (0|1-25|26-50|51-75|76-100|100+) segun el total, para graficar; unitCleaned; lampStatus (OK|TUBE_BROKEN|NEEDS_CLEANING|BALLAST_FAILING).
 * TP: cockroaches, ants, spiders, others (conteos).
 * Todas: structuralBreach (opcional): hueco, puerta sin sello u otra via de ingreso de plagas.
 */
public final class InspectionData {
    private static final Set<Integer> BAIT_LEVELS = Set.of(0, 25, 50, 75, 100);
    private static final Set<String> STATION_STATUS = Set.of("GOOD", "LOOSE", "DAMAGED", "MISSING", "REPLACED");
    public static final List<String> CATCH_RANGES = List.of("0", "1-25", "26-50", "51-75", "76-100", "100+");
    public static final List<String> UV_COUNTERS = List.of("flies", "mosquitoes", "midges", "moths", "wasps", "others");
    private static final Set<String> EVIDENCE = Set.of("NONE", "ALIVE", "DEAD", "TRACES", "GNAWED");
    private static final Set<String> LAMP_STATUS = Set.of("OK", "TUBE_BROKEN", "NEEDS_CLEANING", "BALLAST_FAILING");
    private static final double MAX_BAIT_G = 2_000;

    private InspectionData() {}

    public static Map<String, Object> validate(String stationType, Map<String, Object> raw) {
        if (raw == null) throw invalid("Faltan los datos de la inspeccion");
        Map<String, Object> out = new LinkedHashMap<>();
        switch (stationType) {
            case "EC" -> {
                if (raw.containsKey("baitFinalG")) {
                    double initial = grams(raw, "baitInitialG"), fin = grams(raw, "baitFinalG");
                    if (initial <= 0) throw invalid("El peso inicial del cebo debe ser mayor que 0");
                    out.put("baitInitialG", initial);
                    out.put("baitFinalG", fin);
                    out.put("baitConsumptionPct", consumedPct(initial, fin));
                } else {
                    int pct = integer(raw, "baitConsumptionPct");
                    if (!BAIT_LEVELS.contains(pct)) throw invalid("El consumo de cebo debe ser 0, 25, 50, 75 o 100%");
                    out.put("baitConsumptionPct", pct);
                }
                if (raw.containsKey("evidence")) {
                    String evidence = oneOf(raw, "evidence", EVIDENCE);
                    out.put("evidence", evidence);
                    out.put("rodentCaptured", evidence.equals("ALIVE") || evidence.equals("DEAD"));
                } else {
                    out.put("rodentCaptured", bool(raw, "rodentCaptured"));
                }
                boolean replaced = bool(raw, "baitReplaced");
                out.put("baitReplaced", replaced);
                if (replaced && raw.get("baitNewG") != null) out.put("baitNewG", grams(raw, "baitNewG"));
                String rodenticide = text(raw, "rodenticide", 100);
                if (rodenticide != null) out.put("rodenticide", rodenticide);
                if (raw.get("rodenticideSince") != null) out.put("rodenticideSince", date(raw, "rodenticideSince"));
                out.put("stationStatus", oneOf(raw, "stationStatus", STATION_STATUS));
            }
            case "UV" -> {
                int total = 0;
                for (String k : UV_COUNTERS) { int n = count(raw, k); out.put(k, n); total += n; }
                out.put("catchRange", rangeOf(total));
                out.put("unitCleaned", Boolean.TRUE.equals(raw.get("unitCleaned")));
                out.put("lampStatus", oneOf(raw, "lampStatus", LAMP_STATUS));
            }
            case "TP" -> {
                for (String k : new String[] {"cockroaches", "ants", "spiders", "others"}) out.put(k, count(raw, k));
            }
            default -> throw invalid("Tipo de estacion desconocido: " + stationType);
        }
        // RN-OPS-08: el tecnico puede marcar una brecha estructural en cualquier tipo de estacion (opcional, por defecto no)
        Object breach = raw.get("structuralBreach");
        if (breach != null && !(breach instanceof Boolean)) throw invalid("Valor si/no invalido en 'structuralBreach'");
        out.put("structuralBreach", Boolean.TRUE.equals(breach));
        return out;
    }

    /** Lo que la siguiente visita precarga de una estacion de cebo: peso inicial, rodenticida y desde cuando esta ese cebo. */
    public record NextReading(Double baitInitialG, String rodenticide, String rodenticideSince) {}

    /** FMP-SST-F-036: el peso inicial de hoy es el final de la visita anterior, o el del cebo nuevo si ese dia se cambio. */
    public static NextReading nextReading(Map<String, Object> last, LocalDate visitDate) {
        boolean replaced = Boolean.TRUE.equals(last.get("baitReplaced"));
        Object initial = replaced ? last.getOrDefault("baitNewG", last.get("baitInitialG")) : last.get("baitFinalG");
        Object since = replaced ? visitDate.toString() : last.get("rodenticideSince");
        return new NextReading(initial instanceof Number n ? n.doubleValue() : null,
                last.get("rodenticide") instanceof String r ? r : null, since == null ? null : String.valueOf(since));
    }

    /** Cliente 2026-12-12: rango de capturas de una lampara para graficar. */
    public static String rangeOf(int total) {
        if (total <= 0) return "0";
        if (total <= 25) return "1-25";
        if (total <= 50) return "26-50";
        if (total <= 75) return "51-75";
        if (total <= 100) return "76-100";
        return "100+";
    }

    /** % de cebo consumido entre la visita anterior y esta (0 a 100; si pesa mas, p. ej. por humedad, cuenta 0). */
    public static int consumedPct(double initial, double fin) {
        return (int) Math.max(0, Math.min(100, Math.round((initial - fin) / initial * 100)));
    }

    private static double grams(Map<String, Object> raw, String key) {
        if (!(raw.get(key) instanceof Number n) || n.doubleValue() < 0 || n.doubleValue() > MAX_BAIT_G) {
            throw invalid("Peso invalido en '" + key + "' (0 a " + (int) MAX_BAIT_G + " g)");
        }
        return Math.round(n.doubleValue() * 10) / 10.0;
    }

    private static String text(Map<String, Object> raw, String key, int max) {
        if (!(raw.get(key) instanceof String s) || s.isBlank()) return null;
        if (s.length() > max) throw invalid("Texto muy largo en '" + key + "'");
        return s.trim();
    }

    private static String date(Map<String, Object> raw, String key) {
        try {
            return LocalDate.parse(String.valueOf(raw.get(key))).toString();
        } catch (DateTimeParseException e) {
            throw invalid("Fecha invalida en '" + key + "' (AAAA-MM-DD)");
        }
    }

    private static int integer(Map<String, Object> raw, String key) {
        if (!(raw.get(key) instanceof Number n) || n.doubleValue() != Math.floor(n.doubleValue())) {
            throw invalid("Falta el valor entero '" + key + "'");
        }
        return n.intValue();
    }

    private static int count(Map<String, Object> raw, String key) {
        int value = raw.containsKey(key) ? integer(raw, key) : 0;
        if (value < 0 || value > 10_000) throw invalid("Conteo fuera de rango en '" + key + "'");
        return value;
    }

    private static boolean bool(Map<String, Object> raw, String key) {
        if (!(raw.get(key) instanceof Boolean b)) throw invalid("Falta el valor si/no '" + key + "'");
        return b;
    }

    private static String oneOf(Map<String, Object> raw, String key, Set<String> allowed) {
        if (!(raw.get(key) instanceof String s) || !allowed.contains(s)) throw invalid("Valor invalido en '" + key + "'");
        return s;
    }

    private static OperationsException invalid(String message) {
        return OperationsException.invalid("OPS_INSPECTION_INVALID", message);
    }
}
