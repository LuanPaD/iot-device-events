package io.github.luanpad.iotdeviceevents.ingestion

import io.github.luanpad.iotdeviceevents.domain.DeviceEventValidator
import io.github.luanpad.iotdeviceevents.observability.EventMetrics
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Clock

@RestController
@RequestMapping("/api/v1/devices/{deviceId}/events")
@Tag(name = "Ingestão", description = "Recebimento de eventos enviados pelas câmeras")
class DeviceEventController(
    private val validator: DeviceEventValidator,
    private val publisher: DeviceEventPublisher,
    private val metrics: EventMetrics,
    private val clock: Clock,
) {

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(
        summary = "Recebe um evento da câmera",
        description = "Valida o evento e publica no Kafka usando o deviceId como chave. " +
            "Responde 202 depois da confirmação do broker; a gravação no banco é assíncrona.",
    )
    @ApiResponses(
        ApiResponse(responseCode = "202", description = "Evento aceito e publicado no Kafka"),
        ApiResponse(
            responseCode = "400",
            description = "Evento inválido",
            content = [Content(schema = Schema(implementation = ProblemDetail::class))],
        ),
        ApiResponse(
            responseCode = "503",
            description = "Kafka indisponível: reenviar o mesmo eventId depois do Retry-After",
            content = [Content(schema = Schema(implementation = ProblemDetail::class))],
        ),
    )
    fun ingest(
        @Parameter(description = "Identificador da câmera", example = "CAM-0001")
        @PathVariable deviceId: String,
        @RequestBody request: IngestEventRequest,
    ): IngestEventResponse {
        val event = request.toEvent(deviceId, receivedAt = clock.instant())
        // Mesma validação usada pelo consumer: uma regra só, nos dois lados do tópico.
        validator.validate(event)
        publisher.publish(event)
        metrics.eventReceived(event)
        return IngestEventResponse(event.eventId)
    }
}
