package cl.duoc.pedidos360.notificacion.config;

import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.retry.MessageRecoverer;
import org.springframework.amqp.support.converter.DefaultJackson2JavaTypeMapper;
import java.util.Map;
import cl.duoc.pedidos360.notificacion.event.CarritoExpiradoEvent;
import cl.duoc.pedidos360.notificacion.event.PasswordResetSolicitadoEvent;
import cl.duoc.pedidos360.notificacion.event.PedidoCreadoEvent;
import cl.duoc.pedidos360.notificacion.event.PedidoEstadoActualizadoEvent;
import cl.duoc.pedidos360.notificacion.event.RepartidorAsignadoEvent;
import org.springframework.amqp.core.*;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitMQConfig {

    public static final String EXCHANGE_EVENTS = "pedidos360.events";
    public static final String QUEUE_NOTIFICATIONS = "notifications.queue";
    public static final String ROUTING_KEY_PEDIDO_PATTERN = "pedido.#";
    public static final String ROUTING_KEY_CARRITO_PATTERN = "carrito.#";
    public static final String ROUTING_KEY_USUARIO_PATTERN = "usuario.#";

    // Dead Letter Exchange & Queue
    public static final String EXCHANGE_DLX = "pedidos360.dlx";
    public static final String QUEUE_NOTIFICATIONS_DLQ = "notifications.dlq";
    public static final String ROUTING_KEY_NOTIFICATIONS_DLQ = "notifications.dead-letter";

    @Bean
    public TopicExchange eventsExchange() {
        return new TopicExchange(EXCHANGE_EVENTS, true, false);
    }

    @Bean
    public TopicExchange deadLetterExchange() {
        return new TopicExchange(EXCHANGE_DLX, true, false);
    }

    @Bean
    public Queue notificationsQueue() {
        return QueueBuilder.durable(QUEUE_NOTIFICATIONS)
                .withArgument("x-dead-letter-exchange", EXCHANGE_DLX)
                .withArgument("x-dead-letter-routing-key", ROUTING_KEY_NOTIFICATIONS_DLQ)
                .build();
    }

    @Bean
    public Queue notificationsDlq() {
        return QueueBuilder.durable(QUEUE_NOTIFICATIONS_DLQ).build();
    }

    @Bean
    public Binding notificationsPedidoBinding(Queue notificationsQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(notificationsQueue).to(eventsExchange).with(ROUTING_KEY_PEDIDO_PATTERN);
    }

    @Bean
    public Binding notificationsCarritoBinding(Queue notificationsQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(notificationsQueue).to(eventsExchange).with(ROUTING_KEY_CARRITO_PATTERN);
    }

    @Bean
    public Binding notificationsUsuarioBinding(Queue notificationsQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(notificationsQueue).to(eventsExchange).with(ROUTING_KEY_USUARIO_PATTERN);
    }

    @Bean
    public Binding notificationsDlqBinding(Queue notificationsDlq, TopicExchange deadLetterExchange) {
        return BindingBuilder.bind(notificationsDlq).to(deadLetterExchange).with(ROUTING_KEY_NOTIFICATIONS_DLQ);
    }

    @Bean
    public Jackson2JsonMessageConverter messageConverter() {
        Jackson2JsonMessageConverter converter = new Jackson2JsonMessageConverter();
        converter.setAlwaysConvertToInferredType(true);
        converter.setJavaTypeMapper(eventTypeMapper());
        return converter;
    }

    /**
     * Cada productor publica el nombre de SU clase en la cabecera __TypeId__.
     * Aquí se traduce a la clase equivalente de este servicio; los eventos que
     * no interesan se leen como objeto genérico para poder confirmarlos sin error.
     */
    private DefaultJackson2JavaTypeMapper eventTypeMapper() {
        DefaultJackson2JavaTypeMapper mapper = new DefaultJackson2JavaTypeMapper();
        mapper.setIdClassMapping(Map.ofEntries(
                Map.entry("cl.duoc.pedidos360.pedidos.event.PedidoCreadoEvent", PedidoCreadoEvent.class),
                Map.entry("cl.duoc.pedidos360.pedidos.event.PedidoEstadoActualizadoEvent", PedidoEstadoActualizadoEvent.class),
                Map.entry("cl.duoc.pedidos360.pedidos.event.RepartidorAsignadoEvent", RepartidorAsignadoEvent.class),
                Map.entry("cl.duoc.pedidos360.carrito.event.CarritoExpiradoEvent", CarritoExpiradoEvent.class),
                Map.entry("cl.duoc.pedidos360.usuario.event.PasswordResetSolicitadoEvent", PasswordResetSolicitadoEvent.class),
                Map.entry("cl.duoc.pedidos360.usuario.event.UsuarioLoginExitosoEvent", Object.class),
                Map.entry("cl.duoc.pedidos360.usuario.event.UsuarioLoginFallidoEvent", Object.class)));
        return mapper;
    }

    /**
     * Con ACK manual el contenedor no rechaza solo: sin rejectManual=true un mensaje
     * ilegible queda "unacked" para siempre en vez de pasar a la DLQ.
     */
    @Bean
    public MessageRecoverer messageRecoverer() {
        return (message, cause) -> {
            throw new AmqpRejectAndDontRequeueException("Reintentos agotados, se envía a la DLQ", true, cause);
        };
    }
}
