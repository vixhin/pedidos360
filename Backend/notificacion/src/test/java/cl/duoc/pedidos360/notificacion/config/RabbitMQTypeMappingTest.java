package cl.duoc.pedidos360.notificacion.config;

import cl.duoc.pedidos360.notificacion.event.PedidoCreadoEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RabbitMQTypeMappingTest {

    private final Jackson2JsonMessageConverter converter = new RabbitMQConfig().messageConverter();

    private Object convertir(String typeId, String json) {
        MessageProperties props = new MessageProperties();
        props.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        props.setHeader("__TypeId__", typeId);
        return converter.fromMessage(new Message(json.getBytes(StandardCharsets.UTF_8), props));
    }

    @Test
    @DisplayName("El evento publicado por pedidos-service se lee como la clase local")
    void traduceClaseDelProductor() {
        Object evento = convertir("cl.duoc.pedidos360.pedidos.event.PedidoCreadoEvent",
                "{\"eventId\":\"e1\",\"eventType\":\"pedido.creado\",\"resourceId\":7,\"usuarioId\":3,\"total\":1000}");
        assertThat(evento).isInstanceOf(PedidoCreadoEvent.class);
        assertThat(((PedidoCreadoEvent) evento).getUsuarioId()).isEqualTo(3L);
    }

    @Test
    @DisplayName("Un evento que no interesa se lee como mapa, sin error de clase no confiable")
    void eventoNoProcesadoSeLeeComoMapa() {
        Object evento = convertir("cl.duoc.pedidos360.usuario.event.UsuarioLoginExitosoEvent",
                "{\"eventId\":\"e2\",\"usuarioId\":3}");
        assertThat(evento).isInstanceOf(Map.class);
    }
}
