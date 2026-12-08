package io.github.luanpad.iotdeviceevents.processing

import io.github.luanpad.iotdeviceevents.domain.DeviceEvent
import io.github.luanpad.iotdeviceevents.domain.HealthAssessment
import io.github.luanpad.iotdeviceevents.domain.HealthReportData
import io.github.luanpad.iotdeviceevents.domain.SafetyEventData
import io.github.luanpad.iotdeviceevents.persistence.toTimestamptz
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant
import java.util.UUID

/**
 * Lado de escrita. Todas as operações são idempotentes: a mesma mensagem processada
 * duas vezes (entrega at-least-once do Kafka) não duplica nem corrompe dados.
 */
@Repository
class DeviceEventRepository(private val jdbc: JdbcClient) {

    /**
     * Cria a câmera ou atualiza o último sinal de vida. Usa o receivedAt porque "online"
     * significa que a plataforma ouviu a câmera há pouco, mesmo quando ela está enviando
     * eventos antigos que guardou enquanto estava sem sinal.
     */
    fun registerActivity(event: DeviceEvent) {
        jdbc.sql(
            """
            INSERT INTO device (device_id, vehicle_id, first_seen_at, last_seen_at)
            VALUES (:deviceId, :vehicleId, :receivedAt, :receivedAt)
            ON CONFLICT (device_id) DO UPDATE SET
                vehicle_id    = CASE WHEN EXCLUDED.last_seen_at >= device.last_seen_at
                                     THEN COALESCE(EXCLUDED.vehicle_id, device.vehicle_id)
                                     ELSE device.vehicle_id
                                END,
                first_seen_at = LEAST(device.first_seen_at, EXCLUDED.first_seen_at),
                last_seen_at  = GREATEST(device.last_seen_at, EXCLUDED.last_seen_at)
            """.trimIndent(),
        )
            .param("deviceId", event.deviceId)
            .param("vehicleId", event.vehicleId)
            .param("receivedAt", event.receivedAt.toTimestamptz())
            .update()
    }

    /** @return false se o evento já tinha sido gravado (mensagem repetida). */
    fun insertSafetyEvent(event: DeviceEvent, data: SafetyEventData): Boolean =
        jdbc.sql(
            """
            INSERT INTO safety_event (event_id, device_id, vehicle_id, category, severity, speed_kmh,
                                      latitude, longitude, video_clip_id, occurred_at, received_at)
            VALUES (:eventId, :deviceId, :vehicleId, :category, :severity, :speedKmh,
                    :latitude, :longitude, :videoClipId, :occurredAt, :receivedAt)
            ON CONFLICT (event_id) DO NOTHING
            """.trimIndent(),
        )
            .param("eventId", event.eventId)
            .param("deviceId", event.deviceId)
            .param("vehicleId", event.vehicleId)
            .param("category", data.category.name)
            .param("severity", data.severity.name)
            .param("speedKmh", data.speedKmh)
            .param("latitude", data.location?.latitude)
            .param("longitude", data.location?.longitude)
            .param("videoClipId", data.videoClipId)
            .param("occurredAt", event.occurredAt.toTimestamptz())
            .param("receivedAt", event.receivedAt.toTimestamptz())
            .update() == 1

    /** @return false se o relatório já tinha sido gravado (mensagem repetida). */
    fun insertHealthReport(event: DeviceEvent, data: HealthReportData, assessment: HealthAssessment): Boolean =
        jdbc.sql(
            """
            INSERT INTO health_report (event_id, device_id, status, issues, sd_card_status, sd_card_used_percent,
                                       network_type, signal_dbm, temperature_celsius, firmware_version,
                                       occurred_at, received_at)
            VALUES (:eventId, :deviceId, :status, string_to_array(:issues, ','), :sdCardStatus, :sdCardUsedPercent,
                    :networkType, :signalDbm, :temperatureCelsius, :firmwareVersion,
                    :occurredAt, :receivedAt)
            ON CONFLICT (event_id) DO NOTHING
            """.trimIndent(),
        )
            .param("eventId", event.eventId)
            .param("deviceId", event.deviceId)
            .param("status", assessment.status.name)
            .param("issues", assessment.issues.joinToString(",") { it.name })
            .param("sdCardStatus", data.sdCard.status.name)
            .param("sdCardUsedPercent", data.sdCard.usedPercent)
            .param("networkType", data.connectivity.network.name)
            .param("signalDbm", data.connectivity.signalDbm)
            .param("temperatureCelsius", data.temperatureCelsius)
            .param("firmwareVersion", data.firmwareVersion)
            .param("occurredAt", event.occurredAt.toTimestamptz())
            .param("receivedAt", event.receivedAt.toTimestamptz())
            .update() == 1

    /**
     * Aponta a saúde atual da câmera para este relatório, mas só se ele for mais novo que
     * o atual. Relatórios que chegam fora de ordem entram no histórico sem sobrescrever o
     * estado atual.
     *
     * @return false se já existia um relatório mais recente.
     */
    fun updateCurrentHealth(deviceId: String, reportId: UUID, reportedAt: Instant): Boolean =
        jdbc.sql(
            """
            UPDATE device
               SET current_health_report_id   = :reportId,
                   current_health_reported_at = :reportedAt
             WHERE device_id = :deviceId
               AND (current_health_reported_at IS NULL OR current_health_reported_at < :reportedAt)
            """.trimIndent(),
        )
            .param("reportId", reportId)
            .param("reportedAt", reportedAt.toTimestamptz())
            .param("deviceId", deviceId)
            .update() == 1
}
