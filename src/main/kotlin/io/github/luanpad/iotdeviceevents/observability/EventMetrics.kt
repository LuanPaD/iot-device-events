package io.github.luanpad.iotdeviceevents.observability

import io.github.luanpad.iotdeviceevents.domain.DeviceEvent
import io.github.luanpad.iotdeviceevents.domain.kind
import io.github.luanpad.iotdeviceevents.processing.DeadLetterReason
import io.github.luanpad.iotdeviceevents.processing.ProcessingOutcome
import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Timer
import org.springframework.stereotype.Component
import java.time.Duration

/**
 * Métricas de negócio do pipeline. No Prometheus aparecem como `iot_events_*`
 * (ex.: `iot_events_processed_total{type="health",outcome="duplicate"}`).
 */
@Component
class EventMetrics(private val registry: MeterRegistry) {

    fun eventReceived(event: DeviceEvent) {
        Counter.builder(RECEIVED)
            .description("Eventos aceitos pela API e publicados no Kafka")
            .tag(TAG_TYPE, event.kind.tag)
            .register(registry)
            .increment()
    }

    /**
     * Conta o evento consumido e mede o atraso entre ele acontecer na câmera e ser gravado.
     * Em IoT esse atraso pode chegar a horas (câmera sem sinal guardando eventos), por isso
     * o histograma vai até um dia.
     */
    fun eventProcessed(event: DeviceEvent, outcome: ProcessingOutcome, lag: Duration) {
        Counter.builder(PROCESSED)
            .description("Eventos consumidos do Kafka, por resultado")
            .tag(TAG_TYPE, event.kind.tag)
            .tag(TAG_OUTCOME, outcome.tag)
            .register(registry)
            .increment()

        if (outcome != ProcessingOutcome.DUPLICATE) {
            Timer.builder(LAG)
                .description("Tempo entre o evento acontecer na câmera e ser gravado no banco")
                .tag(TAG_TYPE, event.kind.tag)
                .publishPercentileHistogram()
                .minimumExpectedValue(Duration.ofMillis(10))
                .maximumExpectedValue(Duration.ofDays(1))
                .register(registry)
                .record(lag.coerceAtLeast(Duration.ZERO))
        }
    }

    fun deliveryRetried() {
        Counter.builder(RETRIES)
            .description("Retentativas de processamento no consumer")
            .register(registry)
            .increment()
    }

    fun eventDeadLettered(reason: DeadLetterReason) {
        Counter.builder(DEAD_LETTERED)
            .description("Mensagens enviadas para a dead-letter topic")
            .tag(TAG_REASON, reason.tag)
            .register(registry)
            .increment()
    }

    companion object {
        const val RECEIVED = "iot.events.received"
        const val PROCESSED = "iot.events.processed"
        const val LAG = "iot.events.lag"
        const val RETRIES = "iot.events.retries"
        const val DEAD_LETTERED = "iot.events.dlt"
        const val TAG_TYPE = "type"
        const val TAG_OUTCOME = "outcome"
        const val TAG_REASON = "reason"
    }
}
