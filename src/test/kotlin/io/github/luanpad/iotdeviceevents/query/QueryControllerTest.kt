package io.github.luanpad.iotdeviceevents.query

import com.ninjasquad.springmockk.MockkBean
import io.github.luanpad.iotdeviceevents.Fixtures.NOW
import io.github.luanpad.iotdeviceevents.domain.ConnectivityInfo
import io.github.luanpad.iotdeviceevents.domain.HealthIssue
import io.github.luanpad.iotdeviceevents.domain.HealthStatus
import io.github.luanpad.iotdeviceevents.domain.NetworkType
import io.github.luanpad.iotdeviceevents.domain.SdCardInfo
import io.github.luanpad.iotdeviceevents.domain.SdCardStatus
import io.mockk.Called
import io.mockk.every
import io.mockk.verify
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.hasItem
import org.hamcrest.Matchers.startsWith
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import java.time.Instant
import java.util.UUID

@WebMvcTest(DeviceQueryController::class, FleetQueryController::class)
class QueryControllerTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockkBean
    private lateinit var queries: DeviceQueryService

    @Test
    fun `devolve a saúde atual da câmera`() {
        every { queries.currentHealth("CAM-0001") } returns deviceWithFailedSdCard()

        mockMvc.get("/api/v1/devices/CAM-0001/health").andExpect {
            status { isOk() }
            jsonPath("$.connection") { value("ONLINE") }
            jsonPath("$.lastSeenAt") { value("2026-12-08T11:59:00Z") }
            jsonPath("$.currentHealth.status") { value("CRITICAL") }
            jsonPath("$.currentHealth.issues[0]") { value("SD_CARD_FAILED") }
            jsonPath("$.currentHealth.sdCard.status") { value("FAILED") }
        }
    }

    @Test
    fun `câmera desconhecida responde 404`() {
        every { queries.currentHealth(any()) } throws DeviceNotFoundException("CAM-9999")

        mockMvc.get("/api/v1/devices/CAM-9999/health").andExpect {
            status { isNotFound() }
            jsonPath("$.title") { value("Câmera não encontrada") }
        }
    }

    @Test
    fun `valida o deviceId da URL`() {
        mockMvc.get("/api/v1/devices/x!/health").andExpect {
            status { isBadRequest() }
            jsonPath("$.errors") { value(hasItem(startsWith("deviceId"))) }
        }

        verify { queries wasNot Called }
    }

    @Test
    fun `repassa janela, filtro e paginação do histórico`() {
        every { queries.healthHistory(any(), any(), any(), any(), any()) } returns
            PageView(emptyList(), page = 2, size = 50, totalItems = 120)

        mockMvc.get("/api/v1/devices/CAM-0001/health/history") {
            param("from", "2026-12-01T00:00:00Z")
            param("to", "2026-12-08T00:00:00Z")
            param("status", "CRITICAL")
            param("page", "2")
            param("size", "50")
        }.andExpect {
            status { isOk() }
            jsonPath("$.totalPages") { value(3) }
        }

        verify {
            queries.healthHistory(
                "CAM-0001",
                Instant.parse("2026-12-01T00:00:00Z"),
                Instant.parse("2026-12-08T00:00:00Z"),
                HealthStatus.CRITICAL,
                PageRequest(page = 2, size = 50),
            )
        }
    }

    @Test
    fun `limita o tamanho da página`() {
        mockMvc.get("/api/v1/devices/CAM-0001/safety-events") { param("size", "500") }.andExpect {
            status { isBadRequest() }
            jsonPath("$.errors") { value(hasItem(startsWith("size"))) }
        }

        verify { queries wasNot Called }
    }

    @Test
    fun `filtro com valor desconhecido lista os valores aceitos`() {
        mockMvc.get("/api/v1/fleet/health") { param("status", "BROKEN") }.andExpect {
            status { isBadRequest() }
            jsonPath("$.detail") { value(containsString("HEALTHY, DEGRADED, CRITICAL")) }
        }
    }

    @Test
    fun `data fora do padrão ISO-8601 é rejeitada`() {
        mockMvc.get("/api/v1/fleet/safety-ranking") { param("from", "08/12/2026") }.andExpect {
            status { isBadRequest() }
            jsonPath("$.detail") { value(containsString("ISO-8601")) }
        }
    }

    @Test
    fun `janela inválida responde 400`() {
        every { queries.safetyRanking(any(), any(), any()) } throws InvalidQueryException("'from' precisa ser anterior a 'to'.")

        mockMvc.get("/api/v1/fleet/safety-ranking").andExpect {
            status { isBadRequest() }
            jsonPath("$.title") { value("Consulta inválida") }
        }
    }

    private fun deviceWithFailedSdCard() = DeviceHealthView(
        deviceId = "CAM-0001",
        vehicleId = "VH-1001",
        connection = ConnectionStatus.ONLINE,
        firstSeenAt = NOW.minusSeconds(86_400),
        lastSeenAt = NOW.minusSeconds(60),
        currentHealth = HealthReportView(
            eventId = UUID.randomUUID(),
            status = HealthStatus.CRITICAL,
            issues = listOf(HealthIssue.SD_CARD_FAILED),
            sdCard = SdCardInfo(SdCardStatus.FAILED),
            connectivity = ConnectivityInfo(NetworkType.LTE, signalDbm = -85),
            temperatureCelsius = 41.5,
            firmwareVersion = "2.8.1",
            occurredAt = NOW.minusSeconds(90),
            receivedAt = NOW.minusSeconds(60),
        ),
    )
}
