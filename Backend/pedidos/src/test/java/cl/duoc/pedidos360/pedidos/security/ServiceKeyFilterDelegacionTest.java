package cl.duoc.pedidos360.pedidos.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

class ServiceKeyFilterDelegacionTest {

    private static final String KEY = "clave-interna-de-prueba-con-32-caracteres";

    private ServiceKeyFilter filter;

    @BeforeEach
    void setUp() {
        filter = new ServiceKeyFilter(new JwtUtil("secreto-de-prueba-con-al-menos-32-caracteres-1234"));
        ReflectionTestUtils.setField(filter, "bffInternalKey", KEY);
        ReflectionTestUtils.setField(filter, "autoDevAdmin", false);
    }

    private int ejecutar(String method, String path, String rolDelegado) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.addHeader("X-Internal-Service-Key", KEY);
        if (rolDelegado != null) {
            request.addHeader("X-User-Sub", "sub-entra");
            request.addHeader("X-User-Roles", rolDelegado);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }

    @Test
    @DisplayName("El BFF actuando por un CLIENTE no hereda privilegios de servicio")
    void clienteDelegadoNoEsAdmin() throws Exception {
        assertThat(ejecutar("POST", "/api/pedidos/cupones", "[CLIENTE]")).isEqualTo(403);
        assertThat(ejecutar("PUT", "/api/pedidos/configuracion", "[REPARTIDOR]")).isEqualTo(403);
        assertThat(ejecutar("POST", "/api/pedidos/admin/outbox/reprocess-failed", "[CLIENTE]")).isEqualTo(403);
    }

    @Test
    @DisplayName("El BFF actuando por un ADMIN conserva sus permisos")
    void adminDelegadoPasa() throws Exception {
        assertThat(ejecutar("POST", "/api/pedidos/cupones", "[ADMIN]")).isEqualTo(200);
        assertThat(ejecutar("PUT", "/api/pedidos/configuracion", "[ADMIN]")).isEqualTo(200);
    }

    @Test
    @DisplayName("Una llamada entre servicios (solo clave interna) sigue autorizada")
    void servicioAServicioPasa() throws Exception {
        assertThat(ejecutar("POST", "/api/pedidos/cupones", null)).isEqualTo(200);
    }
}
