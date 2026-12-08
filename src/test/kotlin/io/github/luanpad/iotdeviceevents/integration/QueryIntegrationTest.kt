package io.github.luanpad.iotdeviceevents.integration

import io.github.luanpad.iotdeviceevents.Fixtures
import io.github.luanpad.iotdeviceevents.domain.ConnectivityInfo
import io.github.luanpad.iotdeviceevents.domain.NetworkType
import io.github.luanpad.iotdeviceevents.domain.SafetyCategory
import io.github.luanpad.iotdeviceevents.domain.SdCardInfo
import io.github.luanpad.iotdeviceevents.domain.SdCardStatus
import io.github.luanpad.iotdeviceevents.domain.Severity
import io.github.luanpad.iotdeviceevents.processing.DeviceEventProcessor
import org.hamcrest.Matchers.contains
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.get
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * Consultas SQL contra um PostgreSQL real. Os dados são gravados pelo mesmo processor
 * que o consumer usa (sem passar pelo Kafka), para comparar resultados exatos.
 *
 * Cenário:
 * - CAM-A001: online, saúde atual CRITICAL (cartão SD com falha), eventos CRITICAL + HIGH + LOW
 *   na última hora e um CRITICAL de 10 dias atrás, fora da janela padrão.
 * - CAM-B001: offline há 2 horas, DEGRADED (sinal fraco), três eventos MEDIUM.
 * - CAM-C001: online, nunca enviou relatório de saúde, eventos HIGH + LOW.
 */
class QueryIntegrationTest : IntegrationTestSupport() {

    @Autowired
    private lateinit var processor: DeviceEventProcessor

    private val now = Instant.now().truncatedTo(ChronoUnit.MILLIS)

    @BeforeEach
    fun createScenario() {
        jdbc.sql("TRUNCATE device, safety_event, health_report").update()

        val cameraA = "CAM-A001"
        health(cameraA, occurredAt = now.minus(Duration.ofHours(3)), receivedAt = now.minus(Duration.ofHours(3)))
        health(cameraA, occurredAt = now.minusSeconds(120), receivedAt = now.minusSeconds(60), sdCard = SdCardStatus.FAILED)
        safety(cameraA, now.minus(Duration.ofMinutes(60)), Severity.CRITICAL, SafetyCategory.COLLISION)
        safety(cameraA, now.minus(Duration.ofMinutes(50)), Severity.HIGH)
        safety(cameraA, now.minus(Duration.ofMinutes(40)), Severity.LOW)
        safety(cameraA, now.minus(Duration.ofDays(10)), Severity.CRITICAL, receivedAt = now.minus(Duration.ofDays(10)))

        val cameraB = "CAM-B001"
        val twoHoursAgo = now.minus(Duration.ofHours(2))
        health(cameraB, occurredAt = twoHoursAgo.minusSeconds(60), receivedAt = twoHoursAgo, signalDbm = -115)
        repeat(3) { safety(cameraB, twoHoursAgo.minusSeconds(it * 60L), Severity.MEDIUM, receivedAt = twoHoursAgo) }

        val cameraC = "CAM-C001"
        safety(cameraC, now.minus(Duration.ofMinutes(10)), Severity.HIGH, receivedAt = now.minus(Duration.ofMinutes(5)))
        safety(cameraC, now.minus(Duration.ofMinutes(9)), Severity.LOW, receivedAt = now.minus(Duration.ofMinutes(5)))
    }

    @Test
    fun `saúde atual traz conexão e o relatório mais recente`() {
        mockMvc.get("/api/v1/devices/CAM-A001/health").andExpect {
            status { isOk() }
            jsonPath("$.connection") { value("ONLINE") }
            jsonPath("$.currentHealth.status") { value("CRITICAL") }
            jsonPath("$.currentHealth.issues") { value(contains("SD_CARD_FAILED")) }
        }
        mockMvc.get("/api/v1/devices/CAM-C001/health").andExpect {
            jsonPath("$.currentHealth") { value(null) }
        }
    }

    @Test
    fun `histórico de saúde vem do mais recente para o mais antigo e filtra por status`() {
        mockMvc.get("/api/v1/devices/CAM-A001/health/history").andExpect {
            jsonPath("$.totalItems") { value(2) }
            jsonPath("$.items[*].status") { value(contains("CRITICAL", "HEALTHY")) }
        }
        mockMvc.get("/api/v1/devices/CAM-A001/health/history") { param("status", "HEALTHY") }.andExpect {
            jsonPath("$.totalItems") { value(1) }
        }
    }

    @Test
    fun `eventos de segurança respeitam janela, severidade mínima e categoria`() {
        mockMvc.get("/api/v1/devices/CAM-A001/safety-events").andExpect {
            jsonPath("$.totalItems") { value(3) }
            jsonPath("$.items[*].severity") { value(contains("LOW", "HIGH", "CRITICAL")) }
        }
        mockMvc.get("/api/v1/devices/CAM-A001/safety-events") { param("minSeverity", "HIGH") }.andExpect {
            jsonPath("$.items[*].severity") { value(contains("HIGH", "CRITICAL")) }
        }
        mockMvc.get("/api/v1/devices/CAM-A001/safety-events") { param("category", "COLLISION") }.andExpect {
            jsonPath("$.totalItems") { value(1) }
        }
        mockMvc.get("/api/v1/devices/CAM-A001/safety-events") {
            param("from", now.minus(Duration.ofDays(11)).toString())
        }.andExpect {
            jsonPath("$.totalItems") { value(4) }
        }
    }

    @Test
    fun `paginação devolve o total e a página pedida`() {
        mockMvc.get("/api/v1/devices/CAM-A001/safety-events") {
            param("size", "2")
            param("page", "1")
        }.andExpect {
            jsonPath("$.totalItems") { value(3) }
            jsonPath("$.totalPages") { value(2) }
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].severity") { value("CRITICAL") }
        }
    }

    @Test
    fun `histórico de câmera desconhecida responde 404`() {
        mockMvc.get("/api/v1/devices/CAM-Z999/safety-events").andExpect {
            status { isNotFound() }
        }
    }

    @Test
    fun `resumo da frota conta conexão, status e problemas`() {
        mockMvc.get("/api/v1/fleet/health/summary").andExpect {
            jsonPath("$.totalDevices") { value(3) }
            jsonPath("$.online") { value(2) }
            jsonPath("$.offline") { value(1) }
            jsonPath("$.byStatus.critical") { value(1) }
            jsonPath("$.byStatus.degraded") { value(1) }
            jsonPath("$.byStatus.healthy") { value(0) }
            jsonPath("$.byStatus.unknown") { value(1) }
            jsonPath("$.issues[*].issue") { value(contains("SD_CARD_FAILED", "WEAK_SIGNAL")) }
        }
    }

    @Test
    fun `lista da frota mostra primeiro quem precisa de atenção e filtra por conexão`() {
        mockMvc.get("/api/v1/fleet/health").andExpect {
            jsonPath("$.items[*].deviceId") { value(contains("CAM-A001", "CAM-B001", "CAM-C001")) }
        }
        mockMvc.get("/api/v1/fleet/health") { param("connection", "OFFLINE") }.andExpect {
            jsonPath("$.items[*].deviceId") { value(contains("CAM-B001")) }
        }
        mockMvc.get("/api/v1/fleet/health") { param("status", "CRITICAL") }.andExpect {
            jsonPath("$.items[*].deviceId") { value(contains("CAM-A001")) }
        }
    }

    @Test
    fun `ranking de risco soma os pesos e empata pontuações iguais`() {
        mockMvc.get("/api/v1/fleet/safety-ranking").andExpect {
            jsonPath("$.entries[*].deviceId") { value(contains("CAM-A001", "CAM-B001", "CAM-C001")) }
            jsonPath("$.entries[*].riskScore") { value(contains(16, 6, 6)) }
            jsonPath("$.entries[*].rank") { value(contains(1, 2, 2)) }
            jsonPath("$.entries[0].highSeverityEvents") { value(2) }
        }
        mockMvc.get("/api/v1/fleet/safety-ranking") {
            param("from", now.minus(Duration.ofDays(11)).toString())
            param("limit", "1")
        }.andExpect {
            jsonPath("$.entries.length()") { value(1) }
            jsonPath("$.entries[0].riskScore") { value(26) }
        }
    }

    private fun safety(
        deviceId: String,
        occurredAt: Instant,
        severity: Severity,
        category: SafetyCategory = SafetyCategory.HARSH_BRAKING,
        receivedAt: Instant = now.minusSeconds(60),
    ) {
        processor.process(
            Fixtures.safetyEvent(
                deviceId = deviceId,
                occurredAt = occurredAt,
                receivedAt = receivedAt,
                data = Fixtures.safetyData(category = category, severity = severity),
            ),
        )
    }

    private fun health(
        deviceId: String,
        occurredAt: Instant,
        receivedAt: Instant,
        sdCard: SdCardStatus = SdCardStatus.OK,
        signalDbm: Int = -85,
    ) {
        processor.process(
            Fixtures.healthReport(
                deviceId = deviceId,
                occurredAt = occurredAt,
                receivedAt = receivedAt,
                data = Fixtures.healthData(
                    sdCard = SdCardInfo(sdCard, usedPercent = 40),
                    connectivity = ConnectivityInfo(NetworkType.LTE, signalDbm = signalDbm),
                ),
            ),
        )
    }
}
