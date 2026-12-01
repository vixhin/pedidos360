package cl.duoc.pedidos360.chat.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Valida un Access Token de Entra ID con los mismos criterios que el BFF
 * (firma, vigencia, emisor, audiencia y scope), para las conexiones WebSocket.
 * Las llaves se descargan en el primer uso, no al arrancar.
 */
@Component
public class EntraTokenValidator {

    private static final Logger log = LoggerFactory.getLogger(EntraTokenValidator.class);
    private static final String SCOPE = "access_as_user";

    private final JwtDecoder decoder;

    public EntraTokenValidator(@Value("${chat.entra.tenant-id:}") String tenantId,
                               @Value("${chat.entra.api-client-id:}") String apiClientId,
                               @Value("${chat.entra.issuer:}") String issuer,
                               @Value("${chat.entra.jwk-set-uri:}") String jwkSetUri) {
        if (tenantId.isBlank() || apiClientId.isBlank() || issuer.isBlank() || jwkSetUri.isBlank()) {
            this.decoder = null;
            return;
        }
        String issuerV1 = "https://sts.windows.net/" + tenantId + "/";
        NimbusJwtDecoder nimbus = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        nimbus.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(),
                new JwtClaimValidator<Object>("iss",
                        iss -> iss != null && (issuer.equals(iss.toString()) || issuerV1.equals(iss.toString()))),
                new JwtClaimValidator<List<String>>("aud",
                        aud -> aud != null && (aud.contains(apiClientId) || aud.contains("api://" + apiClientId))),
                new JwtClaimValidator<String>("scp",
                        scp -> scp != null && Arrays.asList(scp.split(" ")).contains(SCOPE))));
        this.decoder = nimbus;
    }

    /** Correo de la persona si el token es válido; vacío en cualquier otro caso. */
    public Optional<String> emailDe(String token) {
        if (decoder == null || token == null || token.isBlank()) {
            return Optional.empty();
        }
        try {
            Jwt jwt = decoder.decode(token);
            for (String claim : List.of("preferred_username", "upn", "email")) {
                String value = jwt.getClaimAsString(claim);
                if (value != null && !value.isBlank()) {
                    return Optional.of(value);
                }
            }
        } catch (Exception ex) {
            log.debug("[WS-CHAT] Token de Entra ID rechazado: {}", ex.getMessage());
        }
        return Optional.empty();
    }
}
