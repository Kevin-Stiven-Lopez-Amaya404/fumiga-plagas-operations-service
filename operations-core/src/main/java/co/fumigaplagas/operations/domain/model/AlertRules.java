package co.fumigaplagas.operations.domain.model;

import co.fumigaplagas.operations.domain.model.Alert.Draft;
import co.fumigaplagas.operations.domain.model.Alert.Severity;
import co.fumigaplagas.operations.domain.model.Alert.Type;
import co.fumigaplagas.operations.domain.model.ServiceOrder.ScopeStation;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * RN-OPS-08: alertas automaticas al finalizar una orden, segun lo que encontro el tecnico en cada estacion.
 * Del documento: estacion danada o faltante (media), consumo de cebo >= 75 % (media), roedor capturado (alta).
 * Agregadas y confirmadas por el dueno el 2026-11-29: lampara UV fuera de servicio o sucia, capturas altas
 * (UV >= 20 insectos, TP >= 10; con rango UV desde 26-50, el primero que pasa de 20) y estacion sin inspeccionar. Brecha estructural (alta): campo structuralBreach del formulario.
 */
public final class AlertRules {
    public static final int UV_HIGH_CAPTURES = 20;
    public static final int TP_HIGH_CAPTURES = 10;
    public static final int HIGH_BAIT_CONSUMPTION_PCT = 75;
    private static final List<String> HIGH_RANGES = List.of("26-50", "51-75", "76-100", "100+");

    private AlertRules() {}

    public static List<Draft> evaluate(ServiceOrder order, Map<UUID, Map<String, Object>> inspections, Map<UUID, String> skipped) {
        List<Draft> out = new ArrayList<>();
        for (ScopeStation s : order.scope()) {
            String where = s.code() + (s.zone() == null ? "" : " (" + s.zone() + ")");
            String reason = skipped.get(s.stationId());
            if (reason != null) {
                out.add(new Draft(s.stationId(), s.code(), Type.STATION_NOT_INSPECTED, Severity.LOW,
                        "Estacion " + s.code() + " sin inspeccionar", "Motivo del tecnico: " + reason));
                continue;
            }
            Map<String, Object> d = inspections.get(s.stationId());
            if (d == null) continue;
            if (Boolean.TRUE.equals(d.get("structuralBreach"))) {
                out.add(new Draft(s.stationId(), s.code(), Type.STRUCTURAL_BREACH, Severity.HIGH,
                        "Brecha estructural en " + where, "Via de ingreso de plagas reportada por el tecnico: sellar o reparar."));
            }
            switch (s.type()) {
                case "EC" -> {
                    if (Boolean.TRUE.equals(d.get("rodentCaptured"))) {
                        out.add(new Draft(s.stationId(), s.code(), Type.RODENT_CAPTURED, Severity.HIGH,
                                "Roedor capturado en " + where, "Revisar puntos de ingreso y reforzar el control de roedores en la zona."));
                    }
                    if (d.get("baitConsumptionPct") instanceof Number pct && pct.intValue() >= HIGH_BAIT_CONSUMPTION_PCT) {
                        out.add(new Draft(s.stationId(), s.code(), Type.HIGH_BAIT_CONSUMPTION, Severity.MEDIUM,
                                "Consumo de cebo de " + pct.intValue() + " % en " + where,
                                "Actividad alta de roedores: aumentar la frecuencia de revision y buscar madrigueras cerca."));
                    }
                    String status = String.valueOf(d.get("stationStatus"));
                    if ("DAMAGED".equals(status)) {
                        out.add(new Draft(s.stationId(), s.code(), Type.STATION_DAMAGED, Severity.MEDIUM,
                                "Estacion " + s.code() + " danada", "Reponer la estacion de cebo en " + where + "."));
                    } else if ("MISSING".equals(status)) {
                        out.add(new Draft(s.stationId(), s.code(), Type.STATION_MISSING, Severity.MEDIUM,
                                "Estacion " + s.code() + " faltante", "La estacion no esta en su lugar: reinstalar en " + where + "."));
                    }
                }
                case "UV" -> {
                    Object range = d.get("catchRange");
                    int captures = range == null ? count(d, "flies", "mosquitoes", "moths", "wasps", "others")
                            : HIGH_RANGES.contains(range) ? UV_HIGH_CAPTURES : 0;
                    if (captures >= UV_HIGH_CAPTURES) {
                        out.add(new Draft(s.stationId(), s.code(), Type.HIGH_CAPTURES, Severity.MEDIUM,
                                (range == null ? captures : range) + " capturas en la lampara " + s.code(), "Capturas por encima de " + UV_HIGH_CAPTURES
                                + ": revisar fuentes de atraccion y cerramientos en " + where + "."));
                    }
                    String lamp = String.valueOf(d.get("lampStatus"));
                    if ("TUBE_BROKEN".equals(lamp) || "BALLAST_FAILING".equals(lamp)) {
                        out.add(new Draft(s.stationId(), s.code(), Type.LAMP_FAILURE, Severity.MEDIUM,
                                "Lampara " + s.code() + " fuera de servicio", ("TUBE_BROKEN".equals(lamp) ? "Tubo roto" : "Falla de balasto")
                                + ": la estacion no esta capturando."));
                    } else if ("NEEDS_CLEANING".equals(lamp)) {
                        out.add(new Draft(s.stationId(), s.code(), Type.LAMP_FAILURE, Severity.LOW,
                                "Lampara " + s.code() + " requiere limpieza", "Programar limpieza de la lampara en " + where + "."));
                    }
                }
                case "TP" -> {
                    int captures = count(d, "cockroaches", "ants", "spiders", "others");
                    if (captures >= TP_HIGH_CAPTURES) {
                        out.add(new Draft(s.stationId(), s.code(), Type.HIGH_CAPTURES, Severity.MEDIUM,
                                captures + " capturas en la trampa " + s.code(), "Capturas por encima de " + TP_HIGH_CAPTURES
                                + ": aplicar control focalizado de rastreros en " + where + "."));
                    }
                }
                default -> { }
            }
        }
        return out;
    }

    private static int count(Map<String, Object> d, String... keys) {
        int total = 0;
        for (String k : keys) if (d.get(k) instanceof Number n) total += n.intValue();
        return total;
    }
}
