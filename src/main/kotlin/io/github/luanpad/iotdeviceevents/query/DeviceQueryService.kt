package io.github.luanpad.iotdeviceevents.query

import io.github.luanpad.iotdeviceevents.config.AppProperties
import io.github.luanpad.iotdeviceevents.domain.HealthStatus
import io.github.luanpad.iotdeviceevents.domain.SafetyCategory
import io.github.luanpad.iotdeviceevents.domain.Severity
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant

@Service
class DeviceQueryService(
    private val repository: DeviceQueryRepository,
    private val clock: Clock,
    properties: AppProperties,
) {

    private val offlineAfter = properties.health.offlineAfter

    fun currentHealth(deviceId: String): DeviceHealthView =
        repository.findDevice(deviceId, onlineSince()) ?: throw DeviceNotFoundException(deviceId)

    fun healthHistory(
        deviceId: String,
        from: Instant?,
        to: Instant?,
        status: HealthStatus?,
        page: PageRequest,
    ): PageView<HealthReportView> {
        val window = TimeWindow.of(from, to, clock.instant())
        requireKnownDevice(deviceId)
        return repository.findHealthHistory(deviceId, window, status, page)
    }

    fun safetyEvents(
        deviceId: String,
        from: Instant?,
        to: Instant?,
        category: SafetyCategory?,
        minSeverity: Severity?,
        page: PageRequest,
    ): PageView<SafetyEventView> {
        val window = TimeWindow.of(from, to, clock.instant())
        requireKnownDevice(deviceId)
        return repository.findSafetyEvents(deviceId, window, category, minSeverity, page)
    }

    fun fleetSummary(): FleetHealthSummary = repository.fleetSummary(onlineSince())

    fun fleetHealth(status: HealthStatus?, connection: ConnectionStatus?, page: PageRequest): PageView<FleetDeviceView> =
        repository.findFleetDevices(status, connection, onlineSince(), page)

    fun safetyRanking(from: Instant?, to: Instant?, limit: Int): SafetyRanking {
        val window = TimeWindow.of(from, to, clock.instant())
        return SafetyRanking(window, repository.safetyRanking(window, limit))
    }

    /** Câmera desconhecida responde 404, e não uma página vazia: um deviceId digitado errado fica evidente. */
    private fun requireKnownDevice(deviceId: String) {
        if (!repository.existsDevice(deviceId)) throw DeviceNotFoundException(deviceId)
    }

    private fun onlineSince(): Instant = clock.instant().minus(offlineAfter)
}
