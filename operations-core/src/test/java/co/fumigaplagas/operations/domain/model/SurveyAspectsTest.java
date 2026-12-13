package co.fumigaplagas.operations.domain.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import co.fumigaplagas.operations.domain.OperationsException;
import java.util.List;
import org.junit.jupiter.api.Test;

class SurveyAspectsTest {
    @Test
    void ordenFijoSinRepetidosYSoloAspectosConocidos() {
        assertEquals("PUNCTUALITY,RESULT", SurveyAspects.normalize(List.of("RESULT", "PUNCTUALITY", "RESULT")));
        assertNull(SurveyAspects.normalize(List.of()));
        assertNull(SurveyAspects.normalize(null));
        assertThrows(OperationsException.class, () -> SurveyAspects.normalize(List.of("PRECIO")));
        assertEquals(List.of("PUNCTUALITY", "RESULT"), SurveyAspects.parse("PUNCTUALITY,RESULT"));
        assertEquals(List.of(), SurveyAspects.parse(null));
    }
}
