package io.github.luanpad.iotdeviceevents.integration

import io.github.luanpad.iotdeviceevents.Fixtures
import io.github.luanpad.iotdeviceevents.observability.EventMetrics
import io.github.luanpad.iotdeviceevents.processing.DeadLetterReason
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.common.serialization.ByteArrayDeserializer
import org.apache.kafka.common.serialization.StringDeserializer
import org.assertj.core.api.Assertions.assertThat
import org.hamcrest.Matchers.contains
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.kafka.autoconfigure.KafkaConnectionDetails
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.support.KafkaHeaders
import org.springframework.test.web.servlet.get
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Caminho completo: API → Kafka → consumer → PostgreSQL → API de consulta, e a DLT. */
class EventPipelineIntegrationTest : IntegrationTestSupport() {

    @Autowired
    private lateinit var kafkaTemplate: KafkaTemplate<String, Any>

    @Autowired
    private lateinit var kafkaConnection: KafkaConnectionDetails

    @Test
    fun `evento de segurança sai da API, passa pelo Kafka e chega ao banco`() {
        val deviceId = newDeviceId()
        val eventId = UUID.randomUUID()

        postEvent(deviceId, safetyJson(eventId, category = "COLLISION", severity = "CRITICAL"))

        eventually {
            mockMvc.get("/api/v1/devices/$deviceId/safety-events").andExpect {
                status { isOk() }
                jsonPath("$.totalItems") { value(1) }
                jsonPath("$.items[0].eventId") { value(eventId.toString()) }
                jsonPath("$.items[0].category") { value("COLLISION") }
                jsonPath("$.items[0].vehicleId") { value("VH-1001") }
                jsonPath("$.items[0].location.latitude") { value(-23.5505) }
            }
        }
        assertThat(counter(EventMetrics.PROCESSED, "type", "safety", "outcome", "stored")).isPositive()
    }

    @Test
    fun `relatório com cartão SD com falha deixa a câmera crítica`() {
        val deviceId = newDeviceId()

        postEvent(deviceId, healthJson(sdCardStatus = "FAILED", signalDbm = -115))

        eventually {
            mockMvc.get("/api/v1/devices/$deviceId/health").andExpect {
                status { isOk() }
                jsonPath("$.connection") { value("ONLINE") }
                jsonPath("$.currentHealth.status") { value("CRITICAL") }
                jsonPath("$.currentHealth.issues") { value(contains("SD_CARD_FAILED", "WEAK_SIGNAL")) }
            }
        }
    }

    @Test
    fun `mesmo evento enviado duas vezes é gravado uma vez só`() {
        val deviceId = newDeviceId()
        val payload = safetyJson()
        val duplicatesBefore = counter(EventMetrics.PROCESSED, "type", "safety", "outcome", "duplicate")

        postEvent(deviceId, payload)
        postEvent(deviceId, payload)

        eventually {
            assertThat(counter(EventMetrics.PROCESSED, "type", "safety", "outcome", "duplicate") - duplicatesBefore)
                .isEqualTo(1.0)
        }
        assertThat(countRows("safety_event", deviceId)).isEqualTo(1)
    }

    @Test
    fun `relatório atrasado entra no histórico sem sobrescrever a saúde atual`() {
        val deviceId = newDeviceId()
        val now = Instant.now()

        postEvent(deviceId, healthJson(occurredAt = now.minusSeconds(60)))
        postEvent(deviceId, healthJson(occurredAt = now.minusSeconds(600), sdCardStatus = "FAILED"))

        eventually {
            mockMvc.get("/api/v1/devices/$deviceId/health/history").andExpect {
                jsonPath("$.totalItems") { value(2) }
            }
        }
        mockMvc.get("/api/v1/devices/$deviceId/health").andExpect {
            jsonPath("$.currentHealth.status") { value("HEALTHY") }
        }
    }

    @Test
    fun `mensagem ilegível vai para a DLT sem travar a partição`() {
        val deviceId = newDeviceId()
        val deadLettersBefore = deadLetters(DeadLetterReason.DESERIALIZATION)
        val retriesBefore = counter(EventMetrics.RETRIES)

        kafkaTemplate.send(TOPIC, deviceId, "{isto não é json".toByteArray()).get(10, TimeUnit.SECONDS)
        postEvent(deviceId, safetyJson())

        // O evento válido, enviado depois na mesma partição, foi processado normalmente.
        eventually {
            mockMvc.get("/api/v1/devices/$deviceId/safety-events").andExpect {
                jsonPath("$.totalItems") { value(1) }
            }
        }
        val deadLetter = pollDeadLetter(deviceId)
        assertThat(String(deadLetter.value())).isEqualTo("{isto não é json")
        assertThat(deadLetter.header(KafkaHeaders.DLT_ORIGINAL_TOPIC)).isEqualTo(TOPIC)
        assertThat(deadLetter.exceptionClasses()).anyMatch { it.endsWith("DeserializationException") }
        eventually { assertThat(deadLetters(DeadLetterReason.DESERIALIZATION) - deadLettersBefore).isEqualTo(1.0) }
        // Mensagem ilegível nunca vai passar: foi direto para a DLT, sem retentativas.
        assertThat(counter(EventMetrics.RETRIES)).isEqualTo(retriesBefore)
    }

    @Test
    fun `evento inválido publicado direto no tópico vai para a DLT sem ser gravado`() {
        val deviceId = newDeviceId()
        val now = Instant.now()
        val deadLettersBefore = deadLetters(DeadLetterReason.VALIDATION)
        val retriesBefore = counter(EventMetrics.RETRIES)
        // Outro produtor, sem passar pela API: o consumer valida de novo antes de gravar.
        val invalid = Fixtures.safetyEvent(
            deviceId = deviceId,
            occurredAt = now.minusSeconds(5),
            receivedAt = now,
            data = Fixtures.safetyData(speedKmh = 999.0),
        )

        kafkaTemplate.send(TOPIC, deviceId, invalid).get(10, TimeUnit.SECONDS)

        val deadLetter = pollDeadLetter(deviceId)
        assertThat(deadLetter.exceptionClasses()).anyMatch { it.endsWith("InvalidDeviceEventException") }
        eventually { assertThat(deadLetters(DeadLetterReason.VALIDATION) - deadLettersBefore).isEqualTo(1.0) }
        assertThat(counter(EventMetrics.RETRIES)).isEqualTo(retriesBefore)
        assertThat(countRows("safety_event", deviceId)).isZero()
    }

    private fun deadLetters(reason: DeadLetterReason) =
        counter(EventMetrics.DEAD_LETTERED, EventMetrics.TAG_REASON, reason.tag)

    private fun countRows(table: String, deviceId: String): Long =
        jdbc.sql("SELECT COUNT(*) FROM $table WHERE device_id = :deviceId")
            .param("deviceId", deviceId)
            .query(Long::class.javaObjectType)
            .single()

    /** Lê a DLT do início com um consumer próprio e devolve a mensagem da câmera informada. */
    private fun pollDeadLetter(key: String): ConsumerRecord<String, ByteArray> {
        val properties = mapOf<String, Any>(
            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to kafkaConnection.bootstrapServers.joinToString(","),
            ConsumerConfig.GROUP_ID_CONFIG to "dlt-inspector-${UUID.randomUUID()}",
            ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest",
        )
        KafkaConsumer(properties, StringDeserializer(), ByteArrayDeserializer()).use { consumer ->
            consumer.subscribe(listOf(DEAD_LETTER_TOPIC))
            val deadline = Instant.now().plusSeconds(30)
            while (Instant.now().isBefore(deadline)) {
                consumer.poll(Duration.ofMillis(500)).firstOrNull { it.key() == key }?.let { return it }
            }
        }
        throw AssertionError("Nenhuma mensagem da câmera $key chegou em $DEAD_LETTER_TOPIC")
    }

    private fun ConsumerRecord<String, ByteArray>.header(name: String): String? =
        headers().lastHeader(name)?.value()?.let { String(it) }

    private fun ConsumerRecord<String, ByteArray>.exceptionClasses(): List<String> =
        listOfNotNull(header(KafkaHeaders.DLT_EXCEPTION_FQCN), header(KafkaHeaders.DLT_EXCEPTION_CAUSE_FQCN))

    private companion object {
        const val TOPIC = "device-events"
        const val DEAD_LETTER_TOPIC = "device-events.DLT"
    }
}
