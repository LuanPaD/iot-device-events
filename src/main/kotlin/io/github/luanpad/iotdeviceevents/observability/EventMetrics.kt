package io.github.luanpad.iotdeviceevents.observability

import io.github.luanpad.iotdeviceevents.domain.DeviceEvent
import io.github.luanpad.iotdeviceevents.domain.kind
import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.stereotype.Component

/**
 * Métricas de negócio do pipeline. No Prometheus aparecem como `iot_events_*`
 * (ex.: `iot_events_received_total{type="safety"}`).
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

    companion object {
        const val RECEIVED = "iot.events.received"
        const val TAG_TYPE = "type"
    }
}
