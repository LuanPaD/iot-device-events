package io.github.luanpad.iotdeviceevents.config

import io.github.luanpad.iotdeviceevents.domain.HealthThresholds
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/** Configurações da aplicação (prefixo `app` no application.yml). */
@ConfigurationProperties(prefix = "app")
data class AppProperties(
    val kafka: Kafka = Kafka(),
    val ingestion: Ingestion = Ingestion(),
    val health: Health = Health(),
    val simulator: Simulator = Simulator(),
) {

    data class Kafka(
        val topics: Topics = Topics(),
        val retry: Retry = Retry(),
    )

    data class Topics(
        val deviceEvents: String = "device-events",
        val partitions: Int = 3,
        val replicas: Int = 1,
    ) {
        /** Dead-letter topic: mesmo nome com o sufixo `.DLT`, convenção do Spring Kafka. */
        val deviceEventsDlt: String get() = "$deviceEvents.DLT"
    }

    /** Retentativas do consumer antes de mandar a mensagem para a DLT. */
    data class Retry(
        val maxRetries: Int = 3,
        val initialInterval: Duration = Duration.ofMillis(500),
        val multiplier: Double = 2.0,
        val maxInterval: Duration = Duration.ofSeconds(5),
    )

    data class Ingestion(
        /** Quanto a API espera a confirmação do Kafka antes de responder 503. */
        val publishTimeout: Duration = Duration.ofSeconds(10),
        /** Diferença tolerada entre o relógio da câmera e o da plataforma. */
        val maxClockSkew: Duration = Duration.ofMinutes(5),
        /** Idade máxima de um evento (câmeras guardam eventos enquanto estão sem sinal). */
        val maxEventAge: Duration = Duration.ofDays(30),
    )

    data class Health(
        /** Sem nenhum evento nesse intervalo, a câmera é considerada offline. */
        val offlineAfter: Duration = Duration.ofMinutes(15),
        val weakSignalDbm: Int = -110,
        val highTemperatureCelsius: Double = 70.0,
        val overheatingCelsius: Double = 85.0,
        val sdCardFullPercent: Int = 95,
    ) {
        fun thresholds() = HealthThresholds(
            weakSignalDbm = weakSignalDbm,
            highTemperatureCelsius = highTemperatureCelsius,
            overheatingCelsius = overheatingCelsius,
            sdCardFullPercent = sdCardFullPercent,
        )
    }

    /** Câmeras simuladas para demonstração (ligado no docker compose). */
    data class Simulator(
        val enabled: Boolean = false,
        /** API que recebe os eventos. Sem valor, a própria aplicação, na porta em que subiu. */
        val baseUrl: String? = null,
        val devices: Int = 12,
        /** A cada intervalo, cada câmera decide se envia um evento de segurança ou um relatório de saúde. */
        val interval: Duration = Duration.ofSeconds(2),
        /** Espera entre a subida da aplicação e o primeiro envio. */
        val initialDelay: Duration = Duration.ofSeconds(10),
    )
}
