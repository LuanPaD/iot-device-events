package io.github.luanpad.iotdeviceevents.processing

import io.github.luanpad.iotdeviceevents.Fixtures.NOW
import io.github.luanpad.iotdeviceevents.Fixtures.healthData
import io.github.luanpad.iotdeviceevents.Fixtures.healthReport
import io.github.luanpad.iotdeviceevents.Fixtures.safetyData
import io.github.luanpad.iotdeviceevents.Fixtures.safetyEvent
import io.github.luanpad.iotdeviceevents.domain.DeviceEventValidator
import io.github.luanpad.iotdeviceevents.domain.HealthEvaluator
import io.github.luanpad.iotdeviceevents.domain.HealthIssue
import io.github.luanpad.iotdeviceevents.domain.HealthStatus
import io.github.luanpad.iotdeviceevents.domain.InvalidDeviceEventException
import io.github.luanpad.iotdeviceevents.domain.SafetyEventData
import io.github.luanpad.iotdeviceevents.domain.SdCardInfo
import io.github.luanpad.iotdeviceevents.domain.SdCardStatus
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import jakarta.validation.Validation
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Duration

class DeviceEventProcessorTest {

    private val repository = mockk<DeviceEventRepository>(relaxUnitFun = true)

    private val processor = DeviceEventProcessor(
        validator = DeviceEventValidator(
            Validation.buildDefaultValidatorFactory().validator,
            maxClockSkew = Duration.ofMinutes(5),
            maxEventAge = Duration.ofDays(30),
        ),
        healthEvaluator = HealthEvaluator(),
        repository = repository,
    )

    @Test
    fun `grava evento de segurança novo depois de registrar a câmera`() {
        val event = safetyEvent()
        every { repository.insertSafetyEvent(any(), any()) } returns true

        assertThat(processor.process(event)).isEqualTo(ProcessingOutcome.STORED)

        verifyOrder {
            repository.registerActivity(event)
            repository.insertSafetyEvent(event, event.data as SafetyEventData)
        }
    }

    @Test
    fun `evento de segurança repetido é reconhecido como duplicado`() {
        every { repository.insertSafetyEvent(any(), any()) } returns false

        assertThat(processor.process(safetyEvent())).isEqualTo(ProcessingOutcome.DUPLICATE)
    }

    @Test
    fun `relatório de saúde é avaliado antes de ser gravado e vira a saúde atual`() {
        val event = healthReport(data = healthData(sdCard = SdCardInfo(SdCardStatus.FAILED)))
        every { repository.insertHealthReport(any(), any(), any()) } returns true
        every { repository.updateCurrentHealth(any(), any(), any()) } returns true

        assertThat(processor.process(event)).isEqualTo(ProcessingOutcome.STORED)

        verify {
            repository.insertHealthReport(
                event,
                any(),
                match { it.status == HealthStatus.CRITICAL && it.issues == listOf(HealthIssue.SD_CARD_FAILED) },
            )
            repository.updateCurrentHealth(event.deviceId, event.eventId, event.occurredAt)
        }
    }

    @Test
    fun `relatório atrasado vai para o histórico sem mudar a saúde atual`() {
        every { repository.insertHealthReport(any(), any(), any()) } returns true
        every { repository.updateCurrentHealth(any(), any(), any()) } returns false

        assertThat(processor.process(healthReport())).isEqualTo(ProcessingOutcome.STORED_OUT_OF_ORDER)
    }

    @Test
    fun `relatório repetido não tenta atualizar a saúde atual`() {
        every { repository.insertHealthReport(any(), any(), any()) } returns false

        assertThat(processor.process(healthReport())).isEqualTo(ProcessingOutcome.DUPLICATE)

        verify(exactly = 0) { repository.updateCurrentHealth(any(), any(), any()) }
    }

    @Test
    fun `evento inválido não toca no banco`() {
        val invalid = safetyEvent(data = safetyData(speedKmh = 999.0), occurredAt = NOW.minusSeconds(10))

        assertThrows<InvalidDeviceEventException> { processor.process(invalid) }

        verify(exactly = 0) { repository.registerActivity(any()) }
        verify(exactly = 0) { repository.insertSafetyEvent(any(), any()) }
    }
}
