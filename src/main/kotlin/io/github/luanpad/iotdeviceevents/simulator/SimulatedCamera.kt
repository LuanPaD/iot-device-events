package io.github.luanpad.iotdeviceevents.simulator

import io.github.luanpad.iotdeviceevents.domain.ConnectivityInfo
import io.github.luanpad.iotdeviceevents.domain.GeoPoint
import io.github.luanpad.iotdeviceevents.domain.HealthReportData
import io.github.luanpad.iotdeviceevents.domain.NetworkType
import io.github.luanpad.iotdeviceevents.domain.SafetyCategory
import io.github.luanpad.iotdeviceevents.domain.SafetyEventData
import io.github.luanpad.iotdeviceevents.domain.SdCardInfo
import io.github.luanpad.iotdeviceevents.domain.SdCardStatus
import io.github.luanpad.iotdeviceevents.domain.Severity
import io.github.luanpad.iotdeviceevents.ingestion.IngestEventRequest
import java.time.Instant
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.random.Random

/** Estilo de direção: muda a frequência e a gravidade dos eventos de segurança. */
internal enum class DriverProfile(val eventChancePerTick: Double, private val severityWeights: Map<Severity, Int>) {
    CAREFUL(0.02, mapOf(Severity.LOW to 70, Severity.MEDIUM to 25, Severity.HIGH to 5)),
    AVERAGE(0.05, mapOf(Severity.LOW to 50, Severity.MEDIUM to 30, Severity.HIGH to 15, Severity.CRITICAL to 5)),
    RISKY(0.12, mapOf(Severity.LOW to 20, Severity.MEDIUM to 35, Severity.HIGH to 30, Severity.CRITICAL to 15)),
    ;

    fun pickSeverity(random: Random): Severity {
        var roll = random.nextInt(severityWeights.values.sum())
        for ((severity, weight) in severityWeights) {
            roll -= weight
            if (roll < 0) return severity
        }
        return severityWeights.keys.last()
    }
}

/** Condição do equipamento: define quais problemas de saúde a câmera vai reportar. */
internal enum class Hardware { GOOD, AGING_SD_CARD, WEAK_SIGNAL_AREA, HOT_CLIMATE }

/**
 * Uma câmera simulada. Gera eventos de segurança de acordo com o motorista, relatórios
 * de saúde periódicos de acordo com o equipamento e, se tiver sinal intermitente, guarda
 * os eventos enquanto está sem conexão e envia tudo atrasado quando o sinal volta.
 */
internal class SimulatedCamera(
    val deviceId: String,
    val vehicleId: String,
    private val driver: DriverProfile,
    private val hardware: Hardware,
    private val intermittentSignal: Boolean,
    private val healthReportOffset: Int,
    private val random: Random,
) {
    private var ticks = 0
    private var healthReports = 0
    private var sdCardUsedPercent = random.nextInt(10, 60)
    private var position = GeoPoint(SAO_PAULO.latitude + random.nextDouble(-0.1, 0.1), SAO_PAULO.longitude + random.nextDouble(-0.1, 0.1))
    private var lastSafetyEvent: IngestEventRequest? = null
    private val pending = ArrayDeque<IngestEventRequest>()

    /** Eventos a enviar neste ciclo (vazio enquanto a câmera está sem sinal). */
    fun nextEvents(now: Instant): List<IngestEventRequest> {
        ticks++
        val generated = buildList {
            if (random.nextDouble() < driver.eventChancePerTick) add(safetyEvent(now))
            // Retransmissão do mesmo evento (mesmo eventId): a plataforma precisa ser idempotente.
            lastSafetyEvent?.takeIf { random.nextDouble() < RETRANSMISSION_CHANCE }?.let { add(it) }
            if (ticks % HEALTH_REPORT_EVERY_TICKS == healthReportOffset) add(healthReport(now))
        }
        pending.addAll(generated)
        if (!isConnected(now)) return emptyList()
        return pending.toList().also { pending.clear() }
    }

    fun isConnected(now: Instant): Boolean =
        !intermittentSignal || (now.epochSecond / 60) % CONNECTIVITY_CYCLE_MINUTES < ONLINE_MINUTES

    private fun safetyEvent(now: Instant): IngestEventRequest {
        val severity = driver.pickSeverity(random)
        position = GeoPoint(position.latitude + random.nextDouble(-0.002, 0.002), position.longitude + random.nextDouble(-0.002, 0.002))
        return IngestEventRequest(
            eventId = UUID.randomUUID(),
            occurredAt = now.minusMillis(random.nextLong(0, 1_500)),
            vehicleId = vehicleId,
            data = SafetyEventData(
                category = SafetyCategory.entries.random(random),
                severity = severity,
                speedKmh = oneDecimal(random.nextDouble(15.0, 110.0)),
                location = position,
                videoClipId = if (severity >= Severity.HIGH) "clip-${UUID.randomUUID()}" else null,
            ),
        ).also { lastSafetyEvent = it }
    }

    private fun healthReport(now: Instant): IngestEventRequest {
        healthReports++
        sdCardUsedPercent = (sdCardUsedPercent + random.nextInt(0, 2)).coerceAtMost(100)
        val sdCardStatus = when {
            hardware == Hardware.AGING_SD_CARD && healthReports > SD_CARD_FAILS_AFTER -> SdCardStatus.FAILED
            hardware == Hardware.AGING_SD_CARD && healthReports > SD_CARD_DEGRADES_AFTER -> SdCardStatus.DEGRADED
            sdCardUsedPercent >= 98 -> SdCardStatus.FULL
            else -> SdCardStatus.OK
        }
        val signalDbm = if (hardware == Hardware.WEAK_SIGNAL_AREA) random.nextInt(-118, -105) else random.nextInt(-95, -60)
        val temperature = if (hardware == Hardware.HOT_CLIMATE) random.nextDouble(66.0, 90.0) else random.nextDouble(35.0, 55.0)
        return IngestEventRequest(
            eventId = UUID.randomUUID(),
            occurredAt = now,
            vehicleId = vehicleId,
            data = HealthReportData(
                sdCard = SdCardInfo(sdCardStatus, usedPercent = sdCardUsedPercent),
                connectivity = ConnectivityInfo(if (signalDbm < -110) NetworkType.UMTS else NetworkType.LTE, signalDbm),
                temperatureCelsius = oneDecimal(temperature),
                firmwareVersion = FIRMWARE_VERSION,
            ),
        )
    }

    private fun oneDecimal(value: Double) = (value * 10).roundToInt() / 10.0

    companion object {
        /** Com o intervalo padrão de 2 s, cada câmera manda um relatório de saúde a cada 30 s. */
        const val HEALTH_REPORT_EVERY_TICKS = 15
        const val RETRANSMISSION_CHANCE = 0.01
        const val SD_CARD_DEGRADES_AFTER = 15
        const val SD_CARD_FAILS_AFTER = 40

        /** Câmera intermitente: 10 min com sinal e 17 sem (passa dos 15 min e aparece OFFLINE). */
        const val ONLINE_MINUTES = 10
        const val CONNECTIVITY_CYCLE_MINUTES = 27

        private const val FIRMWARE_VERSION = "2.8.1"
        private val SAO_PAULO = GeoPoint(latitude = -23.5505, longitude = -46.6333)

        /** Monta uma frota variada e previsível: o mesmo índice gera sempre o mesmo perfil. */
        fun forIndex(index: Int, random: Random) = SimulatedCamera(
            deviceId = "CAM-%04d".format(index),
            vehicleId = "VH-%04d".format(1000 + index),
            driver = when {
                index % 4 == 0 -> DriverProfile.RISKY
                index % 3 == 0 -> DriverProfile.CAREFUL
                else -> DriverProfile.AVERAGE
            },
            hardware = when {
                index % 5 == 0 -> Hardware.AGING_SD_CARD
                index % 7 == 0 -> Hardware.WEAK_SIGNAL_AREA
                index % 6 == 0 -> Hardware.HOT_CLIMATE
                else -> Hardware.GOOD
            },
            intermittentSignal = index % 11 == 0,
            healthReportOffset = index % HEALTH_REPORT_EVERY_TICKS,
            random = random,
        )
    }
}
