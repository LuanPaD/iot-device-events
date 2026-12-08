package io.github.luanpad.iotdeviceevents.ingestion

import com.ninjasquad.springmockk.MockkBean
import io.github.luanpad.iotdeviceevents.Fixtures.NOW
import io.github.luanpad.iotdeviceevents.domain.DeviceEvent
import io.github.luanpad.iotdeviceevents.domain.DeviceEventValidator
import io.github.luanpad.iotdeviceevents.domain.HealthReportData
import io.github.luanpad.iotdeviceevents.domain.SafetyEventData
import io.github.luanpad.iotdeviceevents.observability.EventMetrics
import io.mockk.every
import io.mockk.slot
import io.mockk.verify
import jakarta.validation.Validator
import org.apache.kafka.common.KafkaException
import org.assertj.core.api.Assertions.assertThat
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.hasItem
import org.hamcrest.Matchers.startsWith
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.post
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

@WebMvcTest(DeviceEventController::class)
@Import(DeviceEventControllerTest.TestConfig::class)
class DeviceEventControllerTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockkBean(relaxUnitFun = true)
    private lateinit var publisher: DeviceEventPublisher

    @MockkBean(relaxUnitFun = true)
    private lateinit var metrics: EventMetrics

    @Test
    fun `aceita evento de segurança e publica com o deviceId da URL`() {
        val eventId = UUID.randomUUID()

        postEvent("CAM-0001", safetyJson(eventId)).andExpect {
            status { isAccepted() }
            jsonPath("$.eventId") { value(eventId.toString()) }
            jsonPath("$.status") { value("ACCEPTED") }
        }

        val published = slot<DeviceEvent>()
        verify { publisher.publish(capture(published)) }
        verify { metrics.eventReceived(published.captured) }
        with(published.captured) {
            assertThat(deviceId).isEqualTo("CAM-0001")
            assertThat(this.eventId).isEqualTo(eventId)
            assertThat(receivedAt).isEqualTo(NOW)
            assertThat(data).isInstanceOf(SafetyEventData::class.java)
        }
    }

    @Test
    fun `aceita relatório de saúde`() {
        postEvent("CAM-0001", healthJson()).andExpect { status { isAccepted() } }

        verify { publisher.publish(match { it.data is HealthReportData }) }
    }

    @Test
    fun `rejeita valor fora da faixa e não publica`() {
        postEvent("CAM-0001", safetyJson(speedKmh = 450.0)).andExpect {
            status { isBadRequest() }
            jsonPath("$.title") { value("Evento inválido") }
            jsonPath("$.errors") { value(hasItem(startsWith("data.speedKmh"))) }
        }

        verify(exactly = 0) { publisher.publish(any()) }
    }

    @Test
    fun `rejeita evento com horário no futuro`() {
        postEvent("CAM-0001", safetyJson(occurredAt = NOW.plus(Duration.ofHours(1)))).andExpect {
            status { isBadRequest() }
            jsonPath("$.errors") { value(hasItem(startsWith("occurredAt"))) }
        }
    }

    @Test
    fun `rejeita deviceId inválido`() {
        postEvent("x!", safetyJson()).andExpect {
            status { isBadRequest() }
            jsonPath("$.errors") { value(hasItem(startsWith("deviceId"))) }
        }
    }

    @Test
    fun `aponta o campo obrigatório que está faltando`() {
        val withoutEventId = """
            {
              "occurredAt": "${NOW.minusSeconds(30)}",
              "data": { "type": "SAFETY", "category": "HARSH_BRAKING", "severity": "LOW" }
            }
        """.trimIndent()

        postEvent("CAM-0001", withoutEventId).andExpect {
            status { isBadRequest() }
            jsonPath("$.detail") { value(containsString("eventId")) }
        }
    }

    @Test
    fun `não aceita latitude ausente como zero`() {
        val withoutLatitude = safetyJson().replace("\"latitude\": -23.5505, ", "")

        postEvent("CAM-0001", withoutLatitude).andExpect {
            status { isBadRequest() }
            jsonPath("$.detail") { value(containsString("latitude")) }
        }
    }

    @Test
    fun `rejeita tipo de evento desconhecido`() {
        val unknownType = safetyJson().replace("\"SAFETY\"", "\"TELEMETRY\"")

        postEvent("CAM-0001", unknownType).andExpect {
            status { isBadRequest() }
            jsonPath("$.detail") { value(containsString("data")) }
        }
    }

    @Test
    fun `responde 503 com Retry-After quando o Kafka está fora do ar`() {
        every { publisher.publish(any()) } throws EventPublishingException(UUID.randomUUID(), KafkaException("timeout"))

        postEvent("CAM-0001", safetyJson()).andExpect {
            status { isServiceUnavailable() }
            header { string("Retry-After", "5") }
        }

        verify(exactly = 0) { metrics.eventReceived(any()) }
    }

    private fun postEvent(deviceId: String, json: String): ResultActionsDsl =
        mockMvc.post("/api/v1/devices/$deviceId/events") {
            contentType = MediaType.APPLICATION_JSON
            content = json
        }

    private fun safetyJson(
        eventId: UUID = UUID.randomUUID(),
        occurredAt: Instant = NOW.minusSeconds(30),
        speedKmh: Double = 72.5,
    ) = """
        {
          "eventId": "$eventId",
          "occurredAt": "$occurredAt",
          "vehicleId": "VH-1001",
          "data": {
            "type": "SAFETY",
            "category": "HARSH_BRAKING",
            "severity": "HIGH",
            "speedKmh": $speedKmh,
            "location": { "latitude": -23.5505, "longitude": -46.6333 }
          }
        }
    """.trimIndent()

    private fun healthJson() = """
        {
          "eventId": "${UUID.randomUUID()}",
          "occurredAt": "${NOW.minusSeconds(30)}",
          "data": {
            "type": "HEALTH",
            "sdCard": { "status": "OK", "usedPercent": 40 },
            "connectivity": { "network": "LTE", "signalDbm": -85 }
          }
        }
    """.trimIndent()

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        fun clock(): Clock = Clock.fixed(NOW, ZoneOffset.UTC)

        @Bean
        fun deviceEventValidator(validator: Validator) =
            DeviceEventValidator(validator, Duration.ofMinutes(5), Duration.ofDays(30))
    }
}
