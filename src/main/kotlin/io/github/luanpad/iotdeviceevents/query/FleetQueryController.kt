package io.github.luanpad.iotdeviceevents.query

import io.github.luanpad.iotdeviceevents.domain.HealthStatus
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.Instant

@RestController
@RequestMapping("/api/v1/fleet")
@Tag(name = "Consultas da frota", description = "Visão consolidada de todas as câmeras")
class FleetQueryController(private val queries: DeviceQueryService) {

    @GetMapping("/health/summary")
    @Operation(
        summary = "Resumo da saúde da frota",
        description = "Câmeras online/offline, contagem por status e os problemas ativos mais comuns.",
    )
    fun healthSummary(): FleetHealthSummary = queries.fleetSummary()

    @GetMapping("/health")
    @Operation(
        summary = "Câmeras da frota por situação",
        description = "Lista as câmeras com o status mais recente, das que pedem atenção (CRITICAL) para as saudáveis.",
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Página de câmeras"),
        ApiResponse(
            responseCode = "400",
            description = "Parâmetros inválidos",
            content = [Content(schema = Schema(implementation = ProblemDetail::class))],
        ),
    )
    fun health(
        @Parameter(description = "Filtra pelo status do relatório mais recente")
        @RequestParam status: HealthStatus?,
        @Parameter(description = "Filtra por conexão")
        @RequestParam connection: ConnectionStatus?,
        @RequestParam(defaultValue = "0") @Min(0) page: Int,
        @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): PageView<FleetDeviceView> = queries.fleetHealth(status, connection, PageRequest(page, size))

    @GetMapping("/safety-ranking")
    @Operation(
        summary = "Ranking de risco por câmera",
        description = "Soma os pesos das severidades dos eventos de segurança no período. " +
            "Janela padrão: últimos 7 dias (máximo 90).",
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Ranking no período"),
        ApiResponse(
            responseCode = "400",
            description = "Parâmetros inválidos",
            content = [Content(schema = Schema(implementation = ProblemDetail::class))],
        ),
    )
    fun safetyRanking(
        @Parameter(description = "Início da janela, inclusivo (ISO-8601). Padrão: 7 dias antes de `to`.")
        @RequestParam from: Instant?,
        @Parameter(description = "Fim da janela, exclusivo (ISO-8601). Padrão: agora.")
        @RequestParam to: Instant?,
        @Parameter(description = "Quantas câmeras retornar")
        @RequestParam(defaultValue = "10") @Min(1) @Max(100) limit: Int,
    ): SafetyRanking = queries.safetyRanking(from, to, limit)
}
