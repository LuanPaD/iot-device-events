package io.github.luanpad.iotdeviceevents.config

import org.apache.kafka.clients.admin.NewTopic
import org.springframework.boot.kafka.autoconfigure.DefaultKafkaProducerFactoryCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder
import org.springframework.kafka.core.DefaultKafkaProducerFactory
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

    /**
     * Valor serializado como JSON com o mesmo JsonMapper da API e sem headers de tipo:
     * o contrato do tópico é o JSON, não o nome de uma classe Kotlin. Assim outros
     * serviços (em qualquer linguagem) podem produzir e consumir o tópico.
     */
    @Bean
    fun deviceEventProducerCustomizer(jsonMapper: JsonMapper) = DefaultKafkaProducerFactoryCustomizer { factory ->
        @Suppress("UNCHECKED_CAST")
        (factory as DefaultKafkaProducerFactory<Any, Any>)
            .setValueSerializer(JacksonJsonSerializer<Any>(jsonMapper).noTypeInfo())
    }
}
