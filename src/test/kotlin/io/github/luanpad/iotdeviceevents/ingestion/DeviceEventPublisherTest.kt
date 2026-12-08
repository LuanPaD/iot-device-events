package io.github.luanpad.iotdeviceevents.ingestion

import io.github.luanpad.iotdeviceevents.Fixtures.safetyEvent
import io.github.luanpad.iotdeviceevents.config.AppProperties
import io.github.luanpad.iotdeviceevents.domain.DeviceEvent
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.apache.kafka.common.KafkaException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.support.SendResult
import java.util.concurrent.CompletableFuture

class DeviceEventPublisherTest {

    private val kafkaTemplate = mockk<KafkaTemplate<String, DeviceEvent>>()
    private val publisher = DeviceEventPublisher(kafkaTemplate, AppProperties())

    @Test
    fun `publica no tópico usando o deviceId como chave`() {
        val event = safetyEvent(deviceId = "CAM-0042")
        every { kafkaTemplate.send(any<String>(), any<String>(), any<DeviceEvent>()) } returns
            CompletableFuture.completedFuture(mockk<SendResult<String, DeviceEvent>>(relaxed = true))

        publisher.publish(event)

        verify { kafkaTemplate.send("device-events", "CAM-0042", event) }
    }

    @Test
    fun `falha do broker vira EventPublishingException com a causa original`() {
        val event = safetyEvent()
        every { kafkaTemplate.send(any<String>(), any<String>(), any<DeviceEvent>()) } returns
            CompletableFuture.failedFuture(KafkaException("broker indisponível"))

        val error = assertThrows<EventPublishingException> { publisher.publish(event) }

        assertThat(error.eventId).isEqualTo(event.eventId)
        assertThat(error.cause).isInstanceOf(KafkaException::class.java).hasMessage("broker indisponível")
    }
}
