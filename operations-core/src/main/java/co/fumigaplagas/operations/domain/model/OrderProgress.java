package co.fumigaplagas.operations.domain.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Lo registrado en campo para una orden. RN-OPS-06: para finalizar se exige todas las estaciones del alcance inspeccionadas
 * (o marcadas "no inspeccionada" con motivo), al menos una aplicacion o "sin aplicacion", y las firmas del tecnico y del cliente.
 */
public record OrderProgress(Set<UUID> inspectedStations, Set<UUID> skippedStations, int applications, boolean noApplication,
                            Set<String> signers) {

    /** Lista de lo que falta; vacia = se puede finalizar. */
    public List<String> missingToFinalize(ServiceOrder order) {
        List<String> missing = new ArrayList<>();
        long pending = order.scope().stream()
                .filter(s -> !inspectedStations.contains(s.stationId()) && !skippedStations.contains(s.stationId()))
                .count();
        if (pending > 0) missing.add(pending + " estacion(es) sin inspeccionar");
        if (applications == 0 && !noApplication) missing.add("registrar productos aplicados o marcar 'sin aplicacion'");
        if (!signers.contains("TECHNICIAN")) missing.add("firma del tecnico");
        if (!signers.contains("CUSTOMER")) missing.add("firma del cliente");
        return missing;
    }
}
