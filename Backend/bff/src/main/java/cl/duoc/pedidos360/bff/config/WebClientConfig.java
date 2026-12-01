package cl.duoc.pedidos360.bff.config;

import org.springframework.web.util.DefaultUriBuilderFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * WebClientConfig — Configura WebClient para llamadas HTTP a los microservicios.
 *
 * Cada microservicio tiene su propio WebClient con la URL base configurada.
 * Las URLs provienen de application.properties (con variables de entorno).
 *
 * En Docker: se usan nombres de servicios (usuario, pedidos, etc.)
 * En desarrollo local: se usa localhost
 */
@Configuration
public class WebClientConfig {

    @Value("${services.usuario-url:http://localhost:8081}")
    private String usuarioUrl;

    @Value("${services.pedidos-url:http://localhost:8082}")
    private String pedidosUrl;

    @Value("${services.carrito-url:http://localhost:8083}")
    private String carritoUrl;

    @Value("${services.analitica-url:http://localhost:8084}")
    private String analiticaUrl;

    @Value("${services.productos-url:http://localhost:8085}")
    private String productosUrl;

    @Value("${services.notificacion-url:${NOTIFICACION_SERVICE_URL:http://localhost:8086}}")
    private String notificacionUrl;

    @Value("${services.chat-url:${CHAT_SERVICE_URL:http://localhost:8091}}")
    private String chatUrl;

    @Bean(name = "usuarioClient")
    public WebClient usuarioClient() {
        return crear(usuarioUrl);
    }

    @Bean(name = "pedidosClient")
    public WebClient pedidosClient() {
        return crear(pedidosUrl);
    }

    @Bean(name = "carritoClient")
    public WebClient carritoClient() {
        return crear(carritoUrl);
    }

    @Bean(name = "analiticaClient")
    public WebClient analiticaClient() {
        return crear(analiticaUrl);
    }

    @Bean(name = "productosClient")
    public WebClient productosClient() {
        return crear(productosUrl);
    }

    @Bean(name = "notificacionClient")
    public WebClient notificacionClient() {
        return crear(notificacionUrl);
    }

    @Bean(name = "chatClient")
    public WebClient chatClient() {
        return crear(chatUrl);
    }

    /** El proxy reenvía rutas y parámetros tal como llegan: no se vuelven a codificar. */
    private WebClient crear(String baseUrl) {
        DefaultUriBuilderFactory factory = new DefaultUriBuilderFactory(baseUrl);
        factory.setEncodingMode(DefaultUriBuilderFactory.EncodingMode.NONE);
        return WebClient.builder().uriBuilderFactory(factory).build();
    }
}
