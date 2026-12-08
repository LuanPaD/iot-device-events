package io.github.luanpad.iotdeviceevents.config

import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.examples.Example
import io.swagger.v3.oas.models.info.Info
import org.springdoc.core.customizers.OpenApiCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.MediaType
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

@Configuration(proxyBeanMethods = false)
class OpenApiConfig {

    @Bean
    fun openApi(): OpenAPI = OpenAPI().info(
        Info()
            .title("IoT Device Events API")
            .version("v1")
            .description(
                "Recebe eventos de câmeras veiculares (segurança e saúde do equipamento), " +
                    "publica no Kafka e expõe consultas sobre a frota.",
            ),
    )

    /**
     * Exemplos do Swagger gerados na subida da aplicação, com horário atual: um exemplo
     * fixo no código passaria a ser recusado pela validação de eventos antigos.
     */
    @Bean
    fun ingestionExamples(clock: Clock) = OpenApiCustomizer { openApi ->
        val now = clock.instant().truncatedTo(ChronoUnit.SECONDS)
        openApi.paths?.get(INGESTION_PATH)?.post?.requestBody?.content
            ?.get(MediaType.APPLICATION_JSON_VALUE)
            ?.examples = linkedMapOf(
                "seguranca" to Example().summary("Evento de segurança: frenagem brusca").value(safetyExample(now)),
                "saude" to Example().summary("Relatório de saúde: cartão SD com falha").value(healthExample(now)),
            )
    }

    private fun safetyExample(now: Instant) = linkedMapOf(
        "eventId" to UUID.randomUUID().toString(),
        "occurredAt" to now.minusSeconds(5).toString(),
        "vehicleId" to "VH-1001",
        "data" to linkedMapOf(
            "type" to "SAFETY",
            "category" to "HARSH_BRAKING",
            "severity" to "HIGH",
            "speedKmh" to 72.5,
            "location" to linkedMapOf("latitude" to -23.5505, "longitude" to -46.6333),
            "videoClipId" to "clip-0001",
        ),
    )

    private fun healthExample(now: Instant) = linkedMapOf(
        "eventId" to UUID.randomUUID().toString(),
        "occurredAt" to now.minusSeconds(5).toString(),
        "vehicleId" to "VH-1001",
        "data" to linkedMapOf(
            "type" to "HEALTH",
            "sdCard" to linkedMapOf("status" to "FAILED", "usedPercent" to 81),
            "connectivity" to linkedMapOf("network" to "LTE", "signalDbm" to -97),
            "temperatureCelsius" to 58.5,
            "firmwareVersion" to "2.8.1",
        ),
    )

    private companion object {
        const val INGESTION_PATH = "/api/v1/devices/{deviceId}/events"
    }
}
