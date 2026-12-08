package io.github.luanpad.iotdeviceevents.processing

import io.github.luanpad.iotdeviceevents.Fixtures.NOW
import io.github.luanpad.iotdeviceevents.Fixtures.healthReport
import io.github.luanpad.iotdeviceevents.Fixtures.safetyEvent
import io.github.luanpad.iotdeviceevents.domain.DeviceEvent
import io.github.luanpad.iotdeviceevents.domain.InvalidDeviceEventException
import io.github.luanpad.iotdeviceevents.observability.EventMetrics
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.every
import io.mockk.mockk
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Clock
import java.time.Duration
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit

class DeviceEventListenerTest {

    private val processor = mockk<DeviceEventProcessor>()
    private val registry = SimpleMeterRegistry()
    private val listener = DeviceEventListener(processor, EventMetrics(registry), Clock.fixed(NOW, ZoneOffset.UTC))

    @Test
    fun `conta o evento por tipo e resultado e mede o atraso desde a câmera`() {
        val event = safetyEvent(occurredAt = NOW.minus(Duration.ofSeconds(42)))
        every { processor.process(event) } returns ProcessingOutcome.STORED

        listener.onDeviceEvent(record(event))

        val processed = registry.get(EventMetrics.PROCESSED).tags("type", "safety", "outcome", "stored").counter()
        val lag = registry.get(EventMetrics.LAG).tags("type", "safety").timer()
        assertThat(processed.count()).isEqualTo(1.0)
        assertThat(lag.count()).isEqualTo(1)
        assertThat(lag.totalTime(TimeUnit.SECONDS)).isEqualTo(42.0)
    }

    @Test
    fun `duplicados são contados mas não entram na medição de atraso`() {
        val event = healthReport()
        every { processor.process(event) } returns ProcessingOutcome.DUPLICATE

        listener.onDeviceEvent(record(event))

        assertThat(registry.get(EventMetrics.PROCESSED).tags("type", "health", "outcome", "duplicate").counter().count())
            .isEqualTo(1.0)
        assertThat(registry.find(EventMetrics.LAG).timer()).isNull()
    }

    @Test
    fun `mensagem sem conteúdo é tratada como inválida`() {
        assertThrows<InvalidDeviceEventException> { listener.onDeviceEvent(record(null)) }
    }

    private fun record(event: DeviceEvent?) =
        ConsumerRecord<String, DeviceEvent?>("device-events", 0, 42L, event?.deviceId ?: "CAM-0001", event)
}
