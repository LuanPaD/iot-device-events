package io.github.luanpad.iotdeviceevents.query

import com.fasterxml.jackson.annotation.JsonInclude
import io.github.luanpad.iotdeviceevents.domain.ConnectivityInfo
import io.github.luanpad.iotdeviceevents.domain.GeoPoint
import io.github.luanpad.iotdeviceevents.domain.HealthIssue
import io.github.luanpad.iotdeviceevents.domain.HealthStatus
import io.github.luanpad.iotdeviceevents.domain.SafetyCategory
import io.github.luanpad.iotdeviceevents.domain.SdCardInfo
import io.github.luanpad.iotdeviceevents.domain.Severity
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant
import java.util.UUID

// Modelos de resposta das consultas, separados do modelo de entrada: o contrato de
// leitura pode evoluir sem mudar o que as câmeras enviam.

/** ONLINE quando a plataforma recebeu algum evento da câmera dentro de `app.health.offline-after`. */
enum class ConnectionStatus { ONLINE, OFFLINE }

@Schema(description = "Estado atual de uma câmera")
data class DeviceHealthView(
    val deviceId: String,
    val vehicleId: String?,
    val connection: ConnectionStatus,
    val firstSeenAt: Instant,
    val lastSeenAt: Instant,
    @field:Schema(description = "Relatório de saúde mais recente; nulo se a câmera nunca enviou um")
    val currentHealth: HealthReportView?,
)

@Schema(description = "Relatório de saúde já avaliado pela plataforma")
data class HealthReportView(
    val eventId: UUID,
    val status: HealthStatus,
    val issues: List<HealthIssue>,
    val sdCard: SdCardInfo,
    val connectivity: ConnectivityInfo,
    val temperatureCelsius: Double?,
    val firmwareVersion: String?,
    val occurredAt: Instant,
    val receivedAt: Instant,
)

@Schema(description = "Evento de segurança registrado pela câmera")
data class SafetyEventView(
    val eventId: UUID,
    val vehicleId: String?,
    val category: SafetyCategory,
    val severity: Severity,
    val speedKmh: Double?,
    val location: GeoPoint?,
    val videoClipId: String?,
    val occurredAt: Instant,
    val receivedAt: Instant,
)

@Schema(description = "Situação de uma câmera na visão da frota")
data class FleetDeviceView(
    val deviceId: String,
    val vehicleId: String?,
    val connection: ConnectionStatus,
    val lastSeenAt: Instant,
    @field:Schema(description = "Status do relatório mais recente; nulo se a câmera nunca enviou um")
    val status: HealthStatus?,
    val issues: List<HealthIssue>,
    val reportedAt: Instant?,
)

@Schema(description = "Resumo da frota, considerando o relatório de saúde mais recente de cada câmera")
data class FleetHealthSummary(
    val totalDevices: Long,
    val online: Long,
    val offline: Long,
    val byStatus: StatusCounts,
    @field:Schema(description = "Problemas ativos, do mais comum para o menos comum")
    val issues: List<IssueCount>,
)

data class StatusCounts(
    val healthy: Long,
    val degraded: Long,
    val critical: Long,
    @field:Schema(description = "Câmeras que ainda não enviaram relatório de saúde")
    val unknown: Long,
)

data class IssueCount(val issue: HealthIssue, val devices: Long)

@Schema(description = "Câmeras com mais eventos de risco no período")
data class SafetyRanking(val window: TimeWindow, val entries: List<SafetyRankingEntry>)

data class SafetyRankingEntry(
    val rank: Int,
    val deviceId: String,
    val vehicleId: String?,
    @field:Schema(description = "Soma dos pesos das severidades: LOW=1, MEDIUM=2, HIGH=5, CRITICAL=10")
    val riskScore: Long,
    val totalEvents: Long,
    @field:Schema(description = "Eventos de severidade HIGH ou CRITICAL")
    val highSeverityEvents: Long,
    val lastEventAt: Instant,
)

@Schema(description = "Página de resultados")
@JsonInclude(JsonInclude.Include.NON_NULL)
data class PageView<T>(
    val items: List<T>,
    val page: Int,
    val size: Int,
    val totalItems: Long,
    @field:Schema(description = "Janela de tempo consultada, já com os valores padrão aplicados")
    val window: TimeWindow? = null,
) {
    val totalPages: Long get() = (totalItems + size - 1) / size
}
