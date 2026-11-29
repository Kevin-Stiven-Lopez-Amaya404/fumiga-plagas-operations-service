package co.fumigaplagas.operations.domain.model;

import co.fumigaplagas.operations.domain.OperationsException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * RN-OPS-05: el formulario de inspeccion depende del tipo de estacion. Valida y normaliza los datos que llegan del telefono.
 * EC: baitConsumptionPct (0|25|50|75|100), rodentCaptured, baitReplaced, stationStatus (GOOD|DAMAGED|MISSING|REPLACED)
 * UV: flies, mosquitoes, moths, wasps, others (conteos), lampStatus (OK|TUBE_BROKEN|NEEDS_CLEANING|BALLAST_FAILING)
 * TP: cockroaches, ants, spiders, others (conteos)
 * Todas: structuralBreach (opcional): hueco, puerta sin sello u otra via de ingreso de plagas.
 */
public final class InspectionData {
    private static final Set<Integer> BAIT_LEVELS = Set.of(0, 25, 50, 75, 100);
    private static final Set<String> STATION_STATUS = Set.of("GOOD", "DAMAGED", "MISSING", "REPLACED");
    private static final Set<String> LAMP_STATUS = Set.of("OK", "TUBE_BROKEN", "NEEDS_CLEANING", "BALLAST_FAILING");

    private InspectionData() {}

    public static Map<String, Object> validate(String stationType, Map<String, Object> raw) {
        if (raw == null) throw invalid("Faltan los datos de la inspeccion");
        Map<String, Object> out = new LinkedHashMap<>();
        switch (stationType) {
            case "EC" -> {
                int pct = integer(raw, "baitConsumptionPct");
                if (!BAIT_LEVELS.contains(pct)) throw invalid("El consumo de cebo debe ser 0, 25, 50, 75 o 100%");
                out.put("baitConsumptionPct", pct);
                out.put("rodentCaptured", bool(raw, "rodentCaptured"));
                out.put("baitReplaced", bool(raw, "baitReplaced"));
                out.put("stationStatus", oneOf(raw, "stationStatus", STATION_STATUS));
            }
            case "UV" -> {
                for (String k : new String[] {"flies", "mosquitoes", "moths", "wasps", "others"}) out.put(k, count(raw, k));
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
