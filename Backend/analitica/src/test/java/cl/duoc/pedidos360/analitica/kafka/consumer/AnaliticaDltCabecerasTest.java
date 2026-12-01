package cl.duoc.pedidos360.analitica.kafka.consumer;

import cl.duoc.pedidos360.analitica.entity.AnaliticaEvento;
import cl.duoc.pedidos360.analitica.entity.ProcessedEvent;
import cl.duoc.pedidos360.analitica.service.AnaliticaService;
import cl.duoc.pedidos360.analitica.service.IdempotencyService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.KafkaHeaders;

import java.nio.ByteBuffer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AnaliticaDltCabecerasTest {

    @Test
    @DisplayName("Partición y offset binarios se registran como números, sin bytes nulos")
    void decodificaCabecerasNumericas() {
        IdempotencyService idempotencia = mock(IdempotencyService.class);
        when(idempotencia.processEventTransactional(any(), any())).thenReturn(true);
        AnaliticaDltConsumer consumer = new AnaliticaDltConsumer(mock(AnaliticaService.class), idempotencia);
        Acknowledgment ack = mock(Acknowledgment.class);

        ConsumerRecord<String, String> record = new ConsumerRecord<>("pedidos360.pedidos.dlt.v1", 1, 0L, null, "x");
        record.headers().add(KafkaHeaders.DLT_ORIGINAL_PARTITION, ByteBuffer.allocate(Integer.BYTES).putInt(2).array());
        record.headers().add(KafkaHeaders.DLT_ORIGINAL_OFFSET, ByteBuffer.allocate(Long.BYTES).putLong(41L).array());
        record.headers().add(KafkaHeaders.DLT_EXCEPTION_MESSAGE, "fallo ".repeat(100).getBytes());

        consumer.consumeDlt(record, ack);

        ArgumentCaptor<AnaliticaEvento> metrica = ArgumentCaptor.forClass(AnaliticaEvento.class);
        verify(idempotencia).processEventTransactional(any(ProcessedEvent.class), metrica.capture());
        assertThat(metrica.getValue().getDescripcion())
                .contains("origPartition=2", "origOffset=41")
                .doesNotContain("\u0000")
                .hasSizeLessThanOrEqualTo(255);
        verify(ack).acknowledge();
    }
}
