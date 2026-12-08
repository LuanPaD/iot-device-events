package io.github.luanpad.iotdeviceevents.integration

import io.github.luanpad.iotdeviceevents.TestcontainersConfiguration
import io.micrometer.core.instrument.MeterRegistry
import org.awaitility.Awaitility
import org.junit.jupiter.api.Tag
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import org.testcontainers.junit.jupiter.Testcontainers
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * Base dos testes de integração: a aplicação inteira, com Kafka e PostgreSQL reais em
 * containers. Os containers são beans do contexto, que o Spring reaproveita entre as
 * classes de teste. Sem Docker na máquina, os testes são pulados (no CI eles rodam).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
@Testcontainers(disabledWithoutDocker = true)
@Tag("integration")
abstract class IntegrationTestSupport {

    @Autowired
    protected lateinit var mockMvc: MockMvc

    @Autowired
    protected lateinit var jdbc: JdbcClient

    @Autowired
    protected lateinit var meterRegistry: MeterRegistry

    protected fun newDeviceId() = "CAM-${UUID.randomUUID().toString().take(8)}"

    protected fun postEvent(deviceId: String, json: String) {
        mockMvc.post("/api/v1/devices/$deviceId/events") {
            contentType = MediaType.APPLICATION_JSON
            content = json
        }.andExpect { status { isAccepted() } }
    }

    /** O processamento é assíncrono (passa pelo Kafka): repete a verificação até passar. */
    protected fun eventually(assertion: () -> Unit) {
        Awaitility.await()
            .atMost(Duration.ofSeconds(30))
            .pollInterval(Duration.ofMillis(200))
            .pollInSameThread()
            .untilAsserted { assertion() }
    }

    protected fun counter(name: String, vararg tags: String): Double =
        meterRegistry.find(name).tags(*tags).counter()?.count() ?: 0.0

    protected fun safetyJson(
        eventId: UUID = UUID.randomUUID(),
        occurredAt: Instant = Instant.now().minusSeconds(5),
        category: String = "HARSH_BRAKING",
        severity: String = "HIGH",
    ) = """
        {
          "eventId": "$eventId",
          "occurredAt": "$occurredAt",
          "vehicleId": "VH-1001",
          "data": {
            "type": "SAFETY",
            "category": "$category",
            "severity": "$severity",
            "speedKmh": 72.5,
            "location": { "latitude": -23.5505, "longitude": -46.6333 },
            "videoClipId": "clip-$eventId"
          }
        }
    """.trimIndent()

    protected fun healthJson(
        eventId: UUID = UUID.randomUUID(),
        occurredAt: Instant = Instant.now().minusSeconds(5),
        sdCardStatus: String = "OK",
        signalDbm: Int = -85,
    ) = """
        {
          "eventId": "$eventId",
          "occurredAt": "$occurredAt",
          "data": {
            "type": "HEALTH",
            "sdCard": { "status": "$sdCardStatus", "usedPercent": 40 },
            "connectivity": { "network": "LTE", "signalDbm": $signalDbm },
            "temperatureCelsius": 45.0,
            "firmwareVersion": "2.8.1"
          }
        }
    """.trimIndent()
}
