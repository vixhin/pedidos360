package cl.duoc.pedidos360.bff.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Traduce la identidad de Entra ID al ID numérico de usuario_db, que es el que
 * entienden los microservicios. Si la persona aún no existe, la aprovisiona (JIT).
 */
@Component
public class UsuarioIdentityResolver {

    private static final Logger log = LoggerFactory.getLogger(UsuarioIdentityResolver.class);
    private static final Duration VIGENCIA = Duration.ofMinutes(5);
    private static final Duration ESPERA = Duration.ofSeconds(5);

    private record Entrada(Long id, Instant expira) {
    }

    private final WebClient usuarioClient;
    private final String internalKey;
    private final Map<String, Entrada> cache = new ConcurrentHashMap<>();

    public UsuarioIdentityResolver(@Qualifier("usuarioClient") WebClient usuarioClient,
                                   @Value("${bff.internal-key:${BFF_INTERNAL_KEY:}}") String internalKey) {
        this.usuarioClient = usuarioClient;
        this.internalKey = internalKey;
    }

    public Optional<Long> resolverId(Jwt jwt) {
        if (jwt == null || EntraIdentity.email(jwt) == null) {
            return Optional.empty();
        }
        String email = EntraIdentity.email(jwt).trim().toLowerCase(Locale.ROOT);
        Entrada guardada = cache.get(email);
        if (guardada != null && guardada.expira().isAfter(Instant.now())) {
            return Optional.of(guardada.id());
        }
        try {
            Long id = buscar(email);
            if (id == null) {
                id = aprovisionar(email, jwt);
            }
            if (id == null) {
                return Optional.empty();
            }
            cache.put(email, new Entrada(id, Instant.now().plus(VIGENCIA)));
            return Optional.of(id);
        } catch (Exception ex) {
            log.warn("[BFF][IDENTIDAD] No se pudo resolver el usuario local: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private Long buscar(String email) {
        try {
            Map<?, ?> respuesta = usuarioClient.get()
                    .uri("/api/internal/usuario/by-email?email=" + URLEncoder.encode(email, StandardCharsets.UTF_8))
                    .header("X-Internal-Service-Key", internalKey)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block(ESPERA);
            return extraerId(respuesta);
        } catch (WebClientResponseException.NotFound ex) {
            return null;
        }
    }

    private Long aprovisionar(String email, Jwt jwt) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("email", email);
        payload.put("nombre", EntraIdentity.nombre(jwt));
        payload.put("rol", EntraIdentity.rolPrincipal(jwt));
        payload.put("rolFromAppRole", !EntraIdentity.appRoles(jwt).isEmpty());
        Map<?, ?> respuesta = usuarioClient.post()
                .uri("/api/internal/entra-sync")
                .header("X-Internal-Service-Key", internalKey)
                .header("Content-Type", "application/json")
                .bodyValue(payload)
                .retrieve()
                .bodyToMono(Map.class)
                .block(ESPERA);
        return extraerId(respuesta);
    }

    private Long extraerId(Map<?, ?> respuesta) {
        if (respuesta != null && respuesta.get("data") instanceof Map<?, ?> data
                && data.get("id") instanceof Number id) {
            return id.longValue();
        }
        return null;
    }
}
