package io.github.luanpad.iotdeviceevents.domain

enum class HealthStatus { HEALTHY, DEGRADED, CRITICAL }

/**
 * Problemas que um relatório de saúde pode revelar, já com o status que cada um causa.
 * Os críticos impedem a câmera de gravar ou de funcionar; os degradados atrasam ou
 * colocam em risco o envio de vídeos.
 */
enum class HealthIssue(val status: HealthStatus) {
    SD_CARD_MISSING(HealthStatus.CRITICAL),
    SD_CARD_FAILED(HealthStatus.CRITICAL),
    OVERHEATING(HealthStatus.CRITICAL),
    SD_CARD_DEGRADED(HealthStatus.DEGRADED),
    SD_CARD_FULL(HealthStatus.DEGRADED),
    HIGH_TEMPERATURE(HealthStatus.DEGRADED),
    NO_CONNECTIVITY(HealthStatus.DEGRADED),
    WEAK_SIGNAL(HealthStatus.DEGRADED),
}

data class HealthAssessment(
    val status: HealthStatus,
    val issues: List<HealthIssue>,
)

data class HealthThresholds(
    val weakSignalDbm: Int = -110,
    val highTemperatureCelsius: Double = 70.0,
    val overheatingCelsius: Double = 85.0,
    val sdCardFullPercent: Int = 95,
)

/**
 * Transforma um relatório de saúde em status + lista de problemas.
 *
 * É uma função pura (sem I/O): o mesmo relatório sempre gera o mesmo resultado, o que
 * facilita testar as regras e recalcular o histórico se os limites mudarem.
 */
class HealthEvaluator(private val thresholds: HealthThresholds = HealthThresholds()) {

    fun evaluate(report: HealthReportData): HealthAssessment {
        val issues = (
            sdCardIssues(report.sdCard) +
                connectivityIssues(report.connectivity) +
                temperatureIssues(report.temperatureCelsius)
            ).sorted()
        val status = issues.maxOfOrNull { it.status } ?: HealthStatus.HEALTHY
        return HealthAssessment(status, issues)
    }

    private fun sdCardIssues(sdCard: SdCardInfo): List<HealthIssue> = when (sdCard.status) {
        SdCardStatus.MISSING -> listOf(HealthIssue.SD_CARD_MISSING)
        SdCardStatus.FAILED -> listOf(HealthIssue.SD_CARD_FAILED)
        SdCardStatus.DEGRADED -> listOf(HealthIssue.SD_CARD_DEGRADED)
        SdCardStatus.FULL -> listOf(HealthIssue.SD_CARD_FULL)
        SdCardStatus.OK -> listOfNotNull(
            HealthIssue.SD_CARD_FULL.takeIf { (sdCard.usedPercent ?: 0) >= thresholds.sdCardFullPercent },
        )
    }

    private fun connectivityIssues(connectivity: ConnectivityInfo): List<HealthIssue> = when {
        connectivity.network == NetworkType.NONE -> listOf(HealthIssue.NO_CONNECTIVITY)
        connectivity.signalDbm != null && connectivity.signalDbm <= thresholds.weakSignalDbm ->
            listOf(HealthIssue.WEAK_SIGNAL)
        else -> emptyList()
    }

    private fun temperatureIssues(celsius: Double?): List<HealthIssue> = when {
        celsius == null -> emptyList()
        celsius >= thresholds.overheatingCelsius -> listOf(HealthIssue.OVERHEATING)
        celsius >= thresholds.highTemperatureCelsius -> listOf(HealthIssue.HIGH_TEMPERATURE)
        else -> emptyList()
    }
}
