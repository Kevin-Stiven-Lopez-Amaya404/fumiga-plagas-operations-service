package co.fumigaplagas.operations.adapter.in.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SurveyLinkTest {
    private static final String SECRET = "secreto-de-prueba-de-32-caracteres!!";

    @Test
    void elEnlaceFirmadoSoloAbreSuOrden() {
        UUID order = UUID.randomUUID();
        String token = SurveyLink.token(SECRET, order);
        assertEquals(Optional.of(order), SurveyLink.verify(SECRET, token));
        String otra = UUID.randomUUID() + token.substring(token.indexOf('.'));
        assertTrue(SurveyLink.verify(SECRET, otra).isEmpty()); // cambiar el id rompe la firma
        assertTrue(SurveyLink.verify("otro-secreto-de-32-caracteres-xxxxx", token).isEmpty());
        assertTrue(SurveyLink.verify(SECRET, "basura").isEmpty());
        assertTrue(SurveyLink.verify(SECRET, null).isEmpty());
    }

    /** Mismo vector que SurveyLinksTest de notifications-service: el correo arma el enlace, operations lo verifica. */
    @Test
    void coincideConElEnlaceDelCorreo() {
        assertEquals("00000000-0000-0000-0000-000000000001.aKBfwwnKI79EzpIM9QO88w", SurveyLink.token(SECRET, UUID.fromString("00000000-0000-0000-0000-000000000001")));
    }
}
