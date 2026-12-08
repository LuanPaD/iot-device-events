package io.github.luanpad.iotdeviceevents.ingestion

import io.github.luanpad.iotdeviceevents.domain.DeviceEvent
import io.github.luanpad.iotdeviceevents.domain.DeviceEventData
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant
import java.util.UUID

/**
 * Corpo do POST enviado pela câmera. O deviceId vem da URL e o receivedAt é definido
 * pela API, então nenhum dos dois pode ser forjado pelo corpo da requisição.
 */
data class IngestEventRequest(
    @field:Schema(description = "Gerado pela câmera. Reenvios do mesmo evento usam o mesmo valor (idempotência).")
    val eventId: UUID,
    @field:Schema(description = "Quando o evento aconteceu, no relógio da câmera (ISO-8601, UTC).")
    val occurredAt: Instant,
    @field:Schema(description = "Veículo em que a câmera está instalada.", example = "VH-1001")
    val vehicleId: String? = null,
    val data: DeviceEventData,
) {
    fun toEvent(deviceId: String, receivedAt: Instant) = DeviceEvent(
        eventId = eventId,
        deviceId = deviceId,
        vehicleId = vehicleId,
        occurredAt = occurredAt,
        receivedAt = receivedAt,
        data = data,
    )
}

data class IngestEventResponse(
    val eventId: UUID,
    val status: String = "ACCEPTED",
)
