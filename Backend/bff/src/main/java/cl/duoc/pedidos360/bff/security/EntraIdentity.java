package cl.duoc.pedidos360.bff.security;

import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;

/** Lectura uniforme de la identidad contenida en un Access Token de Entra ID ya validado. */
public final class EntraIdentity {

    /** App roles reconocidos, de mayor a menor privilegio. */
    private static final List<String> ROLES = List.of("ADMIN", "VENDEDOR", "REPARTIDOR", "CLIENTE");

    private EntraIdentity() {
    }

    public static String email(Jwt jwt) {
        for (String claim : List.of("preferred_username", "upn", "email")) {
            String value = jwt.getClaimAsString(claim);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return jwt.getSubject();
    }

    public static String nombre(Jwt jwt) {
        String nombre = jwt.getClaimAsString("name");
        return (nombre == null || nombre.isBlank()) ? email(jwt) : nombre;
    }

    /** App roles del token que la aplicación reconoce (puede ser una lista vacía). */
    public static List<String> appRoles(Jwt jwt) {
        List<String> claim = jwt.getClaimAsStringList("roles");
        if (claim == null) {
            return List.of();
        }
        return ROLES.stream()
                .filter(rol -> claim.stream().anyMatch(rol::equalsIgnoreCase))
                .toList();
    }

    /** Rol de mayor privilegio; CLIENTE si el token no trae ninguno. */
    public static String rolPrincipal(Jwt jwt) {
        List<String> roles = appRoles(jwt);
        return roles.isEmpty() ? "CLIENTE" : roles.get(0);
    }
}
