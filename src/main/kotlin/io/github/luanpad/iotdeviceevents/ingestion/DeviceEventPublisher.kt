package io.github.luanpad.iotdeviceevents.ingestion

import io.github.luanpad.iotdeviceevents.config.AppProperties
import io.github.luanpad.iotdeviceevents.domain.DeviceEvent
import org.slf4j.LoggerFactory
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.stereotype.Component
import java.util.UUID
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

@Component
class DeviceEventPublisher(
    private val kafkaTemplate: KafkaTemplate<String, DeviceEvent>,
    private val properties: AppProperties,
) {

    /**
     * Publica usando o deviceId como chave: todos os eventos de uma câmera caem na mesma
     * partição e são consumidos em ordem.
     *
     * Espera o ack do broker (acks=all) antes de retornar, para só responder 202 quando o
     * evento já estiver durável no Kafka. Com virtual threads, bloquear aqui é barato.
     */
    fun publish(event: DeviceEvent) {
        val topic = properties.kafka.topics.deviceEvents
        try {
            val result = kafkaTemplate.send(topic, event.deviceId, event)
                .get(properties.ingestion.publishTimeout.toMillis(), TimeUnit.MILLISECONDS)
            log.debug(
                "Evento {} publicado em {}-{} offset {}",
                event.eventId,
                topic,
                result.recordMetadata.partition(),
                result.recordMetadata.offset(),
            )
        } catch (e: Exception) {
            if (e is InterruptedException) Thread.currentThread().interrupt()
            throw EventPublishingException(event.eventId, (e as? ExecutionException)?.cause ?: e)
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(DeviceEventPublisher::class.java)
    }
}

class EventPublishingException(val eventId: UUID, cause: Throwable) :
    RuntimeException("Falha ao publicar o evento $eventId no Kafka", cause)
