package io.github.luanpad.iotdeviceevents.processing

import io.github.luanpad.iotdeviceevents.domain.InvalidDeviceEventException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.kafka.support.serializer.DeserializationException

/**
 * Classificação das falhas do consumer, num lugar só: define o que vale retentar e,
 * quando a mensagem vai para a DLT, vira a tag `reason` da métrica `iot.events.dlt`.
 */
enum class DeadLetterReason(
    val tag: String,
    /** Falhas desse tipo são retentadas com backoff antes de irem para a DLT. */
    val retryable: Boolean,
    private val exceptionType: Class<out Exception>?,
) {
    /** Não era um JSON válido para o contrato do tópico (poison pill). */
    DESERIALIZATION("deserialization", retryable = false, DeserializationException::class.java),

    /** JSON válido, mas o evento quebra alguma regra de validação. */
    VALIDATION("validation", retryable = false, InvalidDeviceEventException::class.java),

    /** O banco recusou os dados (ex.: violação de constraint). */
    DATA_INTEGRITY("data_integrity", retryable = false, DataIntegrityViolationException::class.java),

    /** Erro temporário (banco fora do ar, timeout...) que persistiu depois de todas as retentativas. */
    RETRIES_EXHAUSTED("retries_exhausted", retryable = true, exceptionType = null),
    ;

    /** Mensagem da causa original, sem o embrulho do Spring, para os logs. */
    fun detail(exception: Throwable): String {
        val match = causes(exception).firstOrNull { exceptionType?.isInstance(it) == true } ?: exception
        val root = generateSequence(match) { it.cause }.last()
        return root.message ?: root.javaClass.simpleName
    }

    companion object {
        private const val MAX_CAUSE_DEPTH = 10

        /** Falhas que se repetiriam em qualquer nova tentativa: vão direto para a DLT. */
        val notRetryableExceptions: List<Class<out Exception>> =
            entries.filterNot { it.retryable }.mapNotNull { it.exceptionType }

        fun of(exception: Throwable): DeadLetterReason {
            // O Spring embrulha a exceção original (ex.: ListenerExecutionFailedException).
            val causes = causes(exception)
            return entries.firstOrNull { reason -> causes.any { reason.exceptionType?.isInstance(it) == true } }
                ?: RETRIES_EXHAUSTED
        }

        private fun causes(exception: Throwable) =
            generateSequence(exception) { it.cause }.take(MAX_CAUSE_DEPTH).toList()
    }
}
