package io.github.luanpad.iotdeviceevents.query

import io.github.luanpad.iotdeviceevents.Fixtures.NOW
import io.github.luanpad.iotdeviceevents.config.AppProperties
import io.mockk.Called
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class DeviceQueryServiceTest {

    private val repository = mockk<DeviceQueryRepository>()
    private val service = DeviceQueryService(repository, Clock.fixed(NOW, ZoneOffset.UTC), AppProperties())

    @Test
    fun `câmera que nunca enviou eventos não é encontrada`() {
        every { repository.findDevice("CAM-9999", any()) } returns null

        assertThrows<DeviceNotFoundException> { service.currentHealth("CAM-9999") }
    }

    @Test
    fun `online é quem enviou algum evento nos últimos 15 minutos`() {
        val onlineSince = slot<Instant>()
        every { repository.fleetSummary(capture(onlineSince)) } returns emptySummary()

        service.fleetSummary()

        assertThat(onlineSince.captured).isEqualTo(NOW.minus(Duration.ofMinutes(15)))
    }

    @Test
    fun `histórico de câmera desconhecida responde não encontrada em vez de página vazia`() {
        every { repository.existsDevice("CAM-9999") } returns false

        assertThrows<DeviceNotFoundException> {
            service.healthHistory("CAM-9999", from = null, to = null, status = null, page = PageRequest(0, 20))
        }

        verify(exactly = 0) { repository.findHealthHistory(any(), any(), any(), any()) }
    }

    @Test
    fun `aplica a janela padrão no histórico de eventos`() {
        every { repository.existsDevice("CAM-0001") } returns true
        every { repository.findSafetyEvents(any(), any(), any(), any(), any()) } returns
            PageView(emptyList(), page = 0, size = 20, totalItems = 0)

        service.safetyEvents("CAM-0001", null, null, null, null, PageRequest(0, 20))

        verify {
            repository.findSafetyEvents("CAM-0001", TimeWindow(NOW.minus(Duration.ofDays(7)), NOW), null, null, any())
        }
    }

    @Test
    fun `janela inválida é rejeitada antes de consultar o banco`() {
        assertThrows<InvalidQueryException> { service.safetyRanking(from = NOW, to = NOW.minusSeconds(60), limit = 10) }

        verify { repository wasNot Called }
    }

    private fun emptySummary() = FleetHealthSummary(
        totalDevices = 0,
        online = 0,
        offline = 0,
        byStatus = StatusCounts(healthy = 0, degraded = 0, critical = 0, unknown = 0),
        issues = emptyList(),
    )
}
