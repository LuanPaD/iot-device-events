package io.github.luanpad.iotdeviceevents.processing

import io.github.luanpad.iotdeviceevents.domain.InvalidDeviceEventException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.TransientDataAccessResourceException
import org.springframework.kafka.listener.ListenerExecutionFailedException
import org.springframework.kafka.support.serializer.DeserializationException

class DeadLetterReasonTest {

    @Test
    fun `identifica a causa mesmo embrulhada pelo Spring`() {
        val wrappedValidation = ListenerExecutionFailedException(
            "falhou",
            InvalidDeviceEventException(null, listOf("data.speedKmh: deve ser menor ou igual a 300.0")),
        )

        assertThat(DeadLetterReason.of(wrappedValidation)).isEqualTo(DeadLetterReason.VALIDATION)
    }

    @Test
    fun `classifica cada tipo de falha`() {
        val deserialization = DeserializationException("JSON inválido", "{".toByteArray(), false, RuntimeException())
        val integrity = DataIntegrityViolationException("valor muito longo")
        val transient = TransientDataAccessResourceException("banco fora do ar")

        assertThat(DeadLetterReason.of(deserialization)).isEqualTo(DeadLetterReason.DESERIALIZATION)
        assertThat(DeadLetterReason.of(integrity)).isEqualTo(DeadLetterReason.DATA_INTEGRITY)
        assertThat(DeadLetterReason.of(transient)).isEqualTo(DeadLetterReason.RETRIES_EXHAUSTED)
    }

    @Test
    fun `só falhas temporárias são retentadas`() {
        assertThat(DeadLetterReason.entries.filter { it.retryable }).containsExactly(DeadLetterReason.RETRIES_EXHAUSTED)
        assertThat(DeadLetterReason.notRetryableExceptions).containsExactly(
            DeserializationException::class.java,
            InvalidDeviceEventException::class.java,
            DataIntegrityViolationException::class.java,
        )
    }

    @Test
    fun `detalhe do log vem da causa original, sem o embrulho do Spring`() {
        val validation = ListenerExecutionFailedException(
            "Listener failed",
            InvalidDeviceEventException(null, listOf("data.speedKmh: deve ser menor ou igual a 300")),
        )
        val unreadable = ListenerExecutionFailedException(
            "Listener failed",
            DeserializationException("failed to deserialize", "{".toByteArray(), false, RuntimeException("Unexpected end-of-input")),
        )

        assertThat(DeadLetterReason.VALIDATION.detail(validation))
            .isEqualTo("Evento inválido: data.speedKmh: deve ser menor ou igual a 300")
        assertThat(DeadLetterReason.DESERIALIZATION.detail(unreadable)).isEqualTo("Unexpected end-of-input")
    }
}
