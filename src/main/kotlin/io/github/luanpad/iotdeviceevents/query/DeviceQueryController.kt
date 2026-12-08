package io.github.luanpad.iotdeviceevents.query

import io.github.luanpad.iotdeviceevents.domain.DeviceId
import io.github.luanpad.iotdeviceevents.domain.HealthStatus
import io.github.luanpad.iotdeviceevents.domain.SafetyCategory
import io.github.luanpad.iotdeviceevents.domain.Severity
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.Pattern
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.Instant

@RestController
@RequestMapping("/api/v1/devices/{deviceId}")
@Tag(name = "Consultas por câmera", description = "Saúde atual e histórico de cada câmera")
@ApiResponses(
    ApiResponse(
        responseCode = "400",
        description = "Parâmetros inválidos",
        content = [Content(schema = Schema(implementation = ProblemDetail::class))],
    ),
    ApiResponse(
        responseCode = "404",
        description = "Nenhum evento recebido desta câmera",
        content = [Content(schema = Schema(implementation = ProblemDetail::class))],
    ),
)
class DeviceQueryController(private val queries: DeviceQueryService) {

    @GetMapping("/health")
    @Operation(
        summary = "Saúde atual da câmera",
        description = "Conexão (online/offline) e o relatório de saúde mais recente, com status e problemas.",
    )
    fun currentHealth(
        @Parameter(description = "Identificador da câmera", example = "CAM-0001")
        @PathVariable @Pattern(regexp = DeviceId.PATTERN, message = DeviceId.MESSAGE) deviceId: String,
    ): DeviceHealthView = queries.currentHealth(deviceId)

    @GetMapping("/health/history")
    @Operation(
        summary = "Histórico de saúde da câmera",
        description = "Relatórios do mais recente para o mais antigo. Janela padrão: últimos 7 dias (máximo 90).",
    )
    fun healthHistory(
        @Parameter(description = "Identificador da câmera", example = "CAM-0001")
        @PathVariable @Pattern(regexp = DeviceId.PATTERN, message = DeviceId.MESSAGE) deviceId: String,
        @Parameter(description = "Início da janela, inclusivo (ISO-8601). Padrão: 7 dias antes de `to`.")
        @RequestParam from: Instant?,
        @Parameter(description = "Fim da janela, exclusivo (ISO-8601). Padrão: agora.")
        @RequestParam to: Instant?,
        @Parameter(description = "Filtra pelo status avaliado")
        @RequestParam status: HealthStatus?,
        @RequestParam(defaultValue = "0") @Min(0) page: Int,
        @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): PageView<HealthReportView> = queries.healthHistory(deviceId, from, to, status, PageRequest(page, size))

    @GetMapping("/safety-events")
    @Operation(
        summary = "Eventos de segurança da câmera",
        description = "Eventos do mais recente para o mais antigo. Janela padrão: últimos 7 dias (máximo 90).",
    )
    fun safetyEvents(
        @Parameter(description = "Identificador da câmera", example = "CAM-0001")
        @PathVariable @Pattern(regexp = DeviceId.PATTERN, message = DeviceId.MESSAGE) deviceId: String,
        @Parameter(description = "Início da janela, inclusivo (ISO-8601). Padrão: 7 dias antes de `to`.")
        @RequestParam from: Instant?,
        @Parameter(description = "Fim da janela, exclusivo (ISO-8601). Padrão: agora.")
        @RequestParam to: Instant?,
        @Parameter(description = "Filtra pela categoria do evento")
        @RequestParam category: SafetyCategory?,
        @Parameter(description = "Severidade mínima (ex.: HIGH traz HIGH e CRITICAL)")
        @RequestParam minSeverity: Severity?,
        @RequestParam(defaultValue = "0") @Min(0) page: Int,
        @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): PageView<SafetyEventView> =
        queries.safetyEvents(deviceId, from, to, category, minSeverity, PageRequest(page, size))
}
