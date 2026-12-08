package io.github.luanpad.iotdeviceevents.domain

import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo
import jakarta.validation.Valid
import jakarta.validation.constraints.DecimalMax
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size
import java.time.Instant
import java.util.UUID

/**
 * Mensagem que trafega no tópico de eventos das câmeras.
 *
 * É um envelope (inspirado no CloudEvents): metadados comuns a todo evento e um [data]
 * que muda conforme o tipo. O [eventId] é gerado pela própria câmera e funciona como
 * chave de idempotência em todo o pipeline.
 */
data class DeviceEvent(
    val eventId: UUID,
    @field:Pattern(regexp = DeviceId.PATTERN, message = DeviceId.MESSAGE)
    val deviceId: String,
    @field:Size(max = 64)
    val vehicleId: String?,
    /** Quando o evento aconteceu, segundo o relógio da câmera. */
    val occurredAt: Instant,
    /** Quando a plataforma recebeu o evento. */
    val receivedAt: Instant,
    @field:Valid
    val data: DeviceEventData,
)

object DeviceId {
    const val PATTERN = "^[A-Za-z0-9][A-Za-z0-9_-]{2,63}$"
    const val MESSAGE = "deve ter de 3 a 64 caracteres (letras, números, '-' ou '_')"
}

enum class EventKind(val tag: String) {
    SAFETY("safety"),
    HEALTH("health"),
}

val DeviceEvent.kind: EventKind
    get() = when (data) {
        is SafetyEventData -> EventKind.SAFETY
        is HealthReportData -> EventKind.HEALTH
    }

/** Conteúdo específico de cada tipo de evento; o campo `type` do JSON escolhe a subclasse. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
@JsonSubTypes(
    JsonSubTypes.Type(value = SafetyEventData::class, name = "SAFETY"),
    JsonSubTypes.Type(value = HealthReportData::class, name = "HEALTH"),
)
sealed interface DeviceEventData

/** Comportamento de risco detectado pela câmera (ex.: frenagem brusca, uso de celular). */
data class SafetyEventData(
    val category: SafetyCategory,
    val severity: Severity,
    @field:DecimalMin("0.0")
    @field:DecimalMax("300.0")
    val speedKmh: Double? = null,
    @field:Valid
    val location: GeoPoint? = null,
    /** Trecho de vídeo gravado em volta do evento, quando a câmera já tiver gerado um. */
    @field:Size(max = 128)
    val videoClipId: String? = null,
) : DeviceEventData

/** Relatório periódico com o estado do equipamento. */
data class HealthReportData(
    @field:Valid
    val sdCard: SdCardInfo,
    @field:Valid
    val connectivity: ConnectivityInfo,
    @field:DecimalMin("-40.0")
    @field:DecimalMax("125.0")
    val temperatureCelsius: Double? = null,
    @field:Size(max = 32)
    val firmwareVersion: String? = null,
) : DeviceEventData

enum class SafetyCategory {
    HARSH_BRAKING,
    HARSH_ACCELERATION,
    HARSH_CORNERING,
    COLLISION,
    PHONE_USAGE,
    DROWSINESS,
    DISTRACTION,
    NO_SEATBELT,
    SMOKING,
}

/** O peso entra no cálculo do ranking de risco da frota. */
enum class Severity(val weight: Int) {
    LOW(1),
    MEDIUM(2),
    HIGH(5),
    CRITICAL(10),
}

data class GeoPoint(
    @field:DecimalMin("-90.0")
    @field:DecimalMax("90.0")
    val latitude: Double,
    @field:DecimalMin("-180.0")
    @field:DecimalMax("180.0")
    val longitude: Double,
)

data class SdCardInfo(
    val status: SdCardStatus,
    @field:Min(0)
    @field:Max(100)
    val usedPercent: Int? = null,
)

enum class SdCardStatus { OK, DEGRADED, FULL, FAILED, MISSING }

data class ConnectivityInfo(
    val network: NetworkType,
    @field:Min(-150)
    @field:Max(0)
    val signalDbm: Int? = null,
)

enum class NetworkType { WIFI, LTE, UMTS, GSM, NONE }
