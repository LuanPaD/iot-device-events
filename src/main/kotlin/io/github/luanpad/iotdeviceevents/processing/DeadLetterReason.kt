package io.github.luanpad.iotdeviceevents.processing

import io.github.luanpad.iotdeviceevents.domain.InvalidDeviceEventException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.kafka.support.serializer.DeserializationException

/** Por que uma mensagem foi parar na DLT; vira tag da métrica `iot.events.dlt`. */
enum class DeadLetterReason(val tag: String) {
    /** Não era um JSON válido para o contrato do tópico (poison pill). */
    DESERIALIZATION("deserialization"),

    /** JSON válido, mas o evento quebra alguma regra de validação. */
    VALIDATION("validation"),

    /** O banco recusou os dados (ex.: violação de constraint). */
    DATA_INTEGRITY("data_integrity"),

    /** Erro temporário que persistiu depois de todas as retentativas. */
    RETRIES_EXHAUSTED("retries_exhausted"),
    ;

    companion object {
        private const val MAX_CAUSE_DEPTH = 10

        fun of(exception: Throwable): DeadLetterReason {
            // O Spring embrulha a exceção original (ex.: ListenerExecutionFailedException).
            val causes = generateSequence(exception) { it.cause }.take(MAX_CAUSE_DEPTH).toList()
            return when {
                causes.any { it is DeserializationException } -> DESERIALIZATION
                causes.any { it is InvalidDeviceEventException } -> VALIDATION
                causes.any { it is DataIntegrityViolationException } -> DATA_INTEGRITY
                else -> RETRIES_EXHAUSTED
            }
        }
    }
}
