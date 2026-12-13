package co.fumigaplagas.operations.adapter.in.rest;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Enlace de la encuesta (cliente 2026-12-12): "ordenId.firma", firma = HMAC-SHA256 del secreto compartido.
 * Sin tabla: notifications-service arma el mismo enlace con el mismo secreto (copia en SurveyLinks de ese servicio).
 */
public final class SurveyLink {
    private SurveyLink() {}

    public static String token(String secret, UUID orderId) {
        return orderId + "." + sign(secret, orderId);
    }

    /** El id de la orden si la firma es valida; vacio si el enlace fue alterado. */
    public static Optional<UUID> verify(String secret, String token) {
        int dot = token == null ? -1 : token.indexOf('.');
        if (dot < 0) return Optional.empty();
        try {
            UUID id = UUID.fromString(token.substring(0, dot));
            byte[] expected = sign(secret, id).getBytes(StandardCharsets.US_ASCII);
            return MessageDigest.isEqual(expected, token.substring(dot + 1).getBytes(StandardCharsets.US_ASCII)) ? Optional.of(id) : Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static String sign(String secret, UUID orderId) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] h = mac.doFinal(("survey:" + orderId).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(Arrays.copyOf(h, 16));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
