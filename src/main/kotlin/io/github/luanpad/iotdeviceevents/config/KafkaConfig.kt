package io.github.luanpad.iotdeviceevents.config

import io.github.luanpad.iotdeviceevents.domain.DeviceEvent
import io.github.luanpad.iotdeviceevents.domain.InvalidDeviceEventException
import io.github.luanpad.iotdeviceevents.observability.EventMetrics
import io.github.luanpad.iotdeviceevents.processing.DeadLetterReason
import org.apache.kafka.clients.admin.NewTopic
import org.apache.kafka.common.TopicPartition
import org.apache.kafka.common.serialization.ByteArraySerializer
import org.apache.kafka.common.serialization.Serializer
import org.slf4j.LoggerFactory
import org.springframework.boot.kafka.autoconfigure.DefaultKafkaConsumerFactoryCustomizer
import org.springframework.boot.kafka.autoconfigure.DefaultKafkaProducerFactoryCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.kafka.config.TopicBuilder
import org.springframework.kafka.core.DefaultKafkaConsumerFactory
import org.springframework.kafka.core.DefaultKafkaProducerFactory
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.listener.ConsumerRecordRecoverer
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.kafka.listener.RetryListener
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer
import org.springframework.kafka.support.serializer.JacksonJsonSerializer
import tools.jackson.databind.json.JsonMapper

@Configuration(proxyBeanMethods = false)
class KafkaConfig(private val properties: AppProperties) {

    private val topics get() = properties.kafka.topics

    // Em produção os tópicos seriam criados pela infraestrutura (Terraform, Strimzi...);
    // aqui a aplicação cria para o ambiente local subir com um comando só.
    @Bean
    fun deviceEventsTopic(): NewTopic = TopicBuilder.name(topics.deviceEvents)
        .partitions(topics.partitions)
        .replicas(topics.replicas)
        .build()

    /** A DLT tem as mesmas partições: a mensagem vai para a mesma partição de origem. */
    @Bean
    fun deviceEventsDeadLetterTopic(): NewTopic = TopicBuilder.name(topics.deviceEventsDlt)
        .partitions(topics.partitions)
        .replicas(topics.replicas)
        .build()

    /**
     * Valor serializado como JSON com o mesmo JsonMapper da API e sem headers de tipo:
     * o contrato do tópico é o JSON, não o nome de uma classe Kotlin. Assim outros
     * serviços (em qualquer linguagem) podem produzir e consumir o tópico.
     *
     * Mensagens que não puderam ser lidas são reenviadas para a DLT como bytes crus,
     * por isso o serializer também aceita ByteArray.
     */
    @Bean
    fun deviceEventProducerCustomizer(jsonMapper: JsonMapper) = DefaultKafkaProducerFactoryCustomizer { factory ->
        @Suppress("UNCHECKED_CAST")
        (factory as DefaultKafkaProducerFactory<Any, Any>).setValueSerializer(
            DelegatingByTypeSerializer(
                mapOf<Class<*>, Serializer<*>>(
                    DeviceEvent::class.java to JacksonJsonSerializer<DeviceEvent>(jsonMapper).noTypeInfo(),
                    ByteArray::class.java to ByteArraySerializer(),
                ),
            ),
        )
    }

    /**
     * O ErrorHandlingDeserializer evita que uma mensagem ilegível (poison pill) trave a
     * partição: a falha vira DeserializationException e a mensagem segue para a DLT.
     */
    @Bean
    fun deviceEventConsumerCustomizer(jsonMapper: JsonMapper) = DefaultKafkaConsumerFactoryCustomizer { factory ->
        @Suppress("UNCHECKED_CAST")
        (factory as DefaultKafkaConsumerFactory<String, DeviceEvent>).setValueDeserializerSupplier {
            ErrorHandlingDeserializer(JacksonJsonDeserializer(DeviceEvent::class.java, jsonMapper, false))
        }
    }

    /**
     * Retentativa bloqueante com backoff exponencial e, depois, DLT.
     *
     * Bloqueante de propósito: preserva a ordem dos eventos de cada câmera na partição.
     * Erros que não se resolvem tentando de novo (mensagem ilegível, evento inválido,
     * violação de constraint) vão direto para a DLT, sem retentativas.
     */
    @Bean
    fun kafkaErrorHandler(kafkaTemplate: KafkaTemplate<*, *>, metrics: EventMetrics): DefaultErrorHandler {
        val deadLetterPublisher = DeadLetterPublishingRecoverer(kafkaTemplate) { record, _ ->
            TopicPartition(topics.deviceEventsDlt, record.partition())
        }
        val recoverer = ConsumerRecordRecoverer { record, exception ->
            val reason = DeadLetterReason.of(exception)
            log.warn(
                "Mensagem enviada para a DLT: motivo={}, chave={}, partição={}, offset={}",
                reason.tag,
                record.key(),
                record.partition(),
                record.offset(),
                exception,
            )
            deadLetterPublisher.accept(record, exception)
            metrics.eventDeadLettered(reason)
        }
        val retry = properties.kafka.retry
        val backOff = ExponentialBackOffWithMaxRetries(retry.maxRetries).apply {
            initialInterval = retry.initialInterval.toMillis()
            multiplier = retry.multiplier
            maxInterval = retry.maxInterval.toMillis()
        }
        return DefaultErrorHandler(recoverer, backOff).apply {
            addNotRetryableExceptions(
                InvalidDeviceEventException::class.java,
                DataIntegrityViolationException::class.java,
            )
            setRetryListeners(
                RetryListener { record, exception, attempt ->
                    metrics.deliveryRetried()
                    log.warn(
                        "Falha ao processar (tentativa {}): chave={}, offset={}, erro={}",
                        attempt,
                        record.key(),
                        record.offset(),
                        exception?.message,
                    )
                },
            )
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(KafkaConfig::class.java)
    }
}
