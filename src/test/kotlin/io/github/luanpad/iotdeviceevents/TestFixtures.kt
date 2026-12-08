package io.github.luanpad.iotdeviceevents

import io.github.luanpad.iotdeviceevents.domain.ConnectivityInfo
import io.github.luanpad.iotdeviceevents.domain.DeviceEvent
import io.github.luanpad.iotdeviceevents.domain.GeoPoint
import io.github.luanpad.iotdeviceevents.domain.HealthReportData
import io.github.luanpad.iotdeviceevents.domain.NetworkType
import io.github.luanpad.iotdeviceevents.domain.SafetyCategory
import io.github.luanpad.iotdeviceevents.domain.SafetyEventData
import io.github.luanpad.iotdeviceevents.domain.SdCardInfo
import io.github.luanpad.iotdeviceevents.domain.SdCardStatus
import io.github.luanpad.iotdeviceevents.domain.Severity
import java.time.Instant
import java.util.UUID

/** Dados de exemplo compartilhados pelos testes. */
object Fixtures {
    val NOW: Instant = Instant.parse("2026-12-08T12:00:00Z")

    fun safetyData(
        category: SafetyCategory = SafetyCategory.HARSH_BRAKING,
        severity: Severity = Severity.HIGH,
        speedKmh: Double? = 72.5,
    ) = SafetyEventData(
        category = category,
        severity = severity,
        speedKmh = speedKmh,
        location = GeoPoint(latitude = -23.5505, longitude = -46.6333),
        videoClipId = "clip-0001",
    )

    fun healthData(
        sdCard: SdCardInfo = SdCardInfo(SdCardStatus.OK, usedPercent = 40),
        connectivity: ConnectivityInfo = ConnectivityInfo(NetworkType.LTE, signalDbm = -85),
        temperatureCelsius: Double? = 42.0,
    ) = HealthReportData(
        sdCard = sdCard,
        connectivity = connectivity,
        temperatureCelsius = temperatureCelsius,
        firmwareVersion = "2.8.1",
    )

    fun safetyEvent(
        deviceId: String = "CAM-0001",
        eventId: UUID = UUID.randomUUID(),
        occurredAt: Instant = NOW.minusSeconds(30),
        receivedAt: Instant = NOW,
        data: SafetyEventData = safetyData(),
    ) = DeviceEvent(eventId, deviceId, "VH-1001", occurredAt, receivedAt, data)

    fun healthReport(
        deviceId: String = "CAM-0001",
        eventId: UUID = UUID.randomUUID(),
        occurredAt: Instant = NOW.minusSeconds(30),
        receivedAt: Instant = NOW,
        data: HealthReportData = healthData(),
    ) = DeviceEvent(eventId, deviceId, "VH-1001", occurredAt, receivedAt, data)
}
