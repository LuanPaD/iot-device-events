package io.github.luanpad.iotdeviceevents.processing

import io.github.luanpad.iotdeviceevents.domain.DeviceEvent
import io.github.luanpad.iotdeviceevents.domain.DeviceEventValidator
import io.github.luanpad.iotdeviceevents.domain.HealthEvaluator
import io.github.luanpad.iotdeviceevents.domain.HealthReportData
import io.github.luanpad.iotdeviceevents.domain.SafetyEventData
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

enum class ProcessingOutcome(val tag: String) {
    /** Evento novo, gravado normalmente. */
    STORED("stored"),

    /** Relatório de saúde mais antigo que o atual: foi para o histórico, mas não muda o estado atual. */
    STORED_OUT_OF_ORDER("stored_out_of_order"),

    /** Mensagem repetida (reenvio da câmera ou reentrega do Kafka): ignorada. */
    DUPLICATE("duplicate"),
}

@Service
class DeviceEventProcessor(
    private val validator: DeviceEventValidator,
    private val healthEvaluator: HealthEvaluator,
    private val repository: DeviceEventRepository,
) {

    /**
     * Valida e grava o evento numa única transação. O offset só é confirmado no Kafka
     * depois do commit; se a aplicação cair no meio, a mensagem volta e as gravações
     * idempotentes evitam duplicidade.
     */
    @Transactional
    fun process(event: DeviceEvent): ProcessingOutcome {
        validator.validate(event)
        repository.registerActivity(event)
        return when (val data = event.data) {
            is SafetyEventData ->
                if (repository.insertSafetyEvent(event, data)) ProcessingOutcome.STORED else ProcessingOutcome.DUPLICATE
            is HealthReportData -> storeHealthReport(event, data)
        }
    }

    private fun storeHealthReport(event: DeviceEvent, data: HealthReportData): ProcessingOutcome {
        val assessment = healthEvaluator.evaluate(data)
        if (!repository.insertHealthReport(event, data, assessment)) {
            return ProcessingOutcome.DUPLICATE
        }
        val isCurrent = repository.updateCurrentHealth(event.deviceId, event.eventId, event.occurredAt)
        return if (isCurrent) ProcessingOutcome.STORED else ProcessingOutcome.STORED_OUT_OF_ORDER
    }
}
