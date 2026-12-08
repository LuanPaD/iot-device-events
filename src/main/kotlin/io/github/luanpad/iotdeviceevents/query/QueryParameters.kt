package io.github.luanpad.iotdeviceevents.query

import java.time.Duration
import java.time.Instant

/**
 * Janela de tempo `[from, to)` das consultas de histórico.
 *
 * Toda consulta de eventos tem janela limitada: as tabelas só crescem, e a janela mantém
 * a consulta no índice `(device_id, occurred_at)` em vez de varrer o histórico inteiro.
 */
data class TimeWindow(val from: Instant, val to: Instant) {

    companion object {
        val DEFAULT_LENGTH: Duration = Duration.ofDays(7)
        val MAX_LENGTH: Duration = Duration.ofDays(90)

        /** Sem `to`, a janela termina agora; sem `from`, começa 7 dias antes de `to`. */
        fun of(from: Instant?, to: Instant?, now: Instant): TimeWindow {
            val end = to ?: now
            val start = from ?: end.minus(DEFAULT_LENGTH)
            if (!start.isBefore(end)) {
                throw InvalidQueryException("'from' precisa ser anterior a 'to'.")
            }
            if (Duration.between(start, end) > MAX_LENGTH) {
                throw InvalidQueryException(
                    "A janela entre 'from' e 'to' pode ter no máximo ${MAX_LENGTH.toDays()} dias.",
                )
            }
            return TimeWindow(start, end)
        }
    }
}

/**
 * Paginação por número de página (LIMIT/OFFSET): simples para o cliente e suficiente
 * dentro de uma janela limitada. Para percorrer históricos muito grandes, o próximo
 * passo seria paginação por cursor (keyset) em `(occurred_at, event_id)`.
 */
data class PageRequest(val page: Int, val size: Int) {
    val offset: Long get() = page.toLong() * size
}

class DeviceNotFoundException(val deviceId: String) : RuntimeException("Câmera $deviceId não encontrada")

class InvalidQueryException(message: String) : RuntimeException(message)
