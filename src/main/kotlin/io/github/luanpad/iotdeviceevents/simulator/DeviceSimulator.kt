package io.github.luanpad.iotdeviceevents.simulator

import io.github.luanpad.iotdeviceevents.config.AppProperties
import io.github.luanpad.iotdeviceevents.ingestion.IngestEventRequest
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty
import org.springframework.boot.web.server.context.WebServerInitializedEvent
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.event.EventListener
import org.springframework.http.MediaType
import org.springframework.scheduling.TaskScheduler
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import kotlin.random.Random

/** Liga o simulador só quando `app.simulator.enabled=true` (o docker compose liga). */
@Configuration(proxyBeanMethods = false)
@ConditionalOnBooleanProperty("app.simulator.enabled")
@EnableScheduling // faz o Spring Boot criar o TaskScheduler da aplicação
class SimulatorConfig {

    @Bean
    fun deviceSimulator(properties: AppProperties, jsonMapper: JsonMapper, clock: Clock, taskScheduler: TaskScheduler) =
        DeviceSimulator(properties.simulator, jsonMapper, clock, taskScheduler)
}

/**
 * Frota de câmeras simuladas enviando eventos para a API pela porta da frente (HTTP),
 * passando por validação, Kafka, consumer e banco como um evento real.
 */
class DeviceSimulator(
    private val settings: AppProperties.Simulator,
    private val jsonMapper: JsonMapper,
    private val clock: Clock,
    private val taskScheduler: TaskScheduler,
    random: Random = Random.Default,
) {
    private val cameras = (1..settings.devices).map { SimulatedCamera.forIndex(it, random) }

    /** Começa quando o servidor HTTP sobe: só então a porta da própria aplicação é conhecida. */
    @EventListener
    fun onWebServerReady(event: WebServerInitializedEvent) {
        if (event.applicationContext.serverNamespace != null) return // ignora o servidor do Actuator, se separado
        val baseUrl = settings.baseUrl ?: "http://localhost:${event.webServer.port}"
        val client = RestClient.builder().baseUrl(baseUrl).build()
        val firstTick = taskScheduler.clock.instant().plus(settings.initialDelay)
        taskScheduler.scheduleWithFixedDelay({ tick(client) }, firstTick, settings.interval)
        log.info("Simulador ligado: {} câmeras enviando eventos para {} a cada {} ms", cameras.size, baseUrl, settings.interval.toMillis())
    }

    private fun tick(client: RestClient) {
        val now = clock.instant()
        cameras.forEach { camera ->
            camera.nextEvents(now).forEach { request -> send(client, camera.deviceId, request) }
        }
    }

    private fun send(client: RestClient, deviceId: String, request: IngestEventRequest) {
        try {
            client.post()
                .uri("/api/v1/devices/{deviceId}/events", deviceId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(jsonMapper.writeValueAsString(request))
                .retrieve()
                .toBodilessEntity()
        } catch (e: RestClientException) {
            log.warn("Câmera simulada {} não conseguiu enviar o evento {}: {}", deviceId, request.eventId, e.message)
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(DeviceSimulator::class.java)
    }
}
