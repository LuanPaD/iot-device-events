package io.github.luanpad.iotdeviceevents.processing

import io.github.luanpad.iotdeviceevents.domain.DeviceEvent
import io.github.luanpad.iotdeviceevents.domain.InvalidDeviceEventException
import io.github.luanpad.iotdeviceevents.domain.kind
import io.github.luanpad.iotdeviceevents.observability.EventMetrics
import io.github.luanpad.iotdeviceevents.observability.withLogContext
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration

/**
 * Consome o tópico de eventos. Erros são tratados pelo DefaultErrorHandler configurado em
 * KafkaConfig: falhas temporárias são retentadas; mensagens ilegíveis ou inválidas vão
 * direto para a DLT.
 */
@Component
class DeviceEventListener(
    private val processor: DeviceEventProcessor,
    private val metrics: EventMetrics,
    private val clock: Clock,
) {

    @KafkaListener(topics = ["\${app.kafka.topics.device-events}"])
    fun onDeviceEvent(record: ConsumerRecord<String, DeviceEvent?>) {
        val event = record.value()
            ?: throw InvalidDeviceEventException(null, listOf("mensagem sem conteúdo (tombstone)"))

        withLogContext("deviceId" to event.deviceId, "eventId" to event.eventId) {
            val outcome = processor.process(event)
            metrics.eventProcessed(event, outcome, lag = Duration.between(event.occurredAt, clock.instant()))
            log.info(
                "Evento {} processado: {} (partição {}, offset {})",
                event.kind.tag,
                outcome.tag,
                record.partition(),
                record.offset(),
            )
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(DeviceEventListener::class.java)
    }
}
