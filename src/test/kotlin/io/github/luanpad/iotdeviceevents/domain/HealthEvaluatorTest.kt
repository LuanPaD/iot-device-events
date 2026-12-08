package io.github.luanpad.iotdeviceevents.domain

import io.github.luanpad.iotdeviceevents.Fixtures.healthData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

class HealthEvaluatorTest {

    private val evaluator = HealthEvaluator(
        HealthThresholds(
            weakSignalDbm = -110,
            highTemperatureCelsius = 70.0,
            overheatingCelsius = 85.0,
            sdCardFullPercent = 95,
        ),
    )

    @Test
    fun `câmera sem problemas fica saudável`() {
        val result = evaluator.evaluate(healthData())

        assertThat(result.status).isEqualTo(HealthStatus.HEALTHY)
        assertThat(result.issues).isEmpty()
    }

    @ParameterizedTest(name = "cartão SD {0} gera {1} ({2})")
    @MethodSource("sdCardScenarios")
    fun `cada estado do cartão SD gera o problema certo`(
        sdStatus: SdCardStatus,
        expectedIssue: HealthIssue,
        expectedStatus: HealthStatus,
    ) {
        val result = evaluator.evaluate(healthData(sdCard = SdCardInfo(sdStatus)))

        assertThat(result.issues).containsExactly(expectedIssue)
        assertThat(result.status).isEqualTo(expectedStatus)
    }

    @Test
    fun `cartão quase cheio conta como cheio mesmo com status OK`() {
        val result = evaluator.evaluate(healthData(sdCard = SdCardInfo(SdCardStatus.OK, usedPercent = 96)))

        assertThat(result.issues).containsExactly(HealthIssue.SD_CARD_FULL)
        assertThat(result.status).isEqualTo(HealthStatus.DEGRADED)
    }

    @Test
    fun `sem rede deixa a câmera degradada`() {
        val result = evaluator.evaluate(healthData(connectivity = ConnectivityInfo(NetworkType.NONE)))

        assertThat(result.issues).containsExactly(HealthIssue.NO_CONNECTIVITY)
        assertThat(result.status).isEqualTo(HealthStatus.DEGRADED)
    }

    @Test
    fun `limite de sinal fraco é inclusivo`() {
        val atLimit = evaluator.evaluate(healthData(connectivity = ConnectivityInfo(NetworkType.LTE, signalDbm = -110)))
        val aboveLimit = evaluator.evaluate(healthData(connectivity = ConnectivityInfo(NetworkType.LTE, signalDbm = -109)))

        assertThat(atLimit.issues).containsExactly(HealthIssue.WEAK_SIGNAL)
        assertThat(aboveLimit.issues).isEmpty()
    }

    @Test
    fun `temperatura alta degrada e superaquecimento é crítico`() {
        val hot = evaluator.evaluate(healthData(temperatureCelsius = 75.0))
        val overheating = evaluator.evaluate(healthData(temperatureCelsius = 85.0))

        assertThat(hot.issues).containsExactly(HealthIssue.HIGH_TEMPERATURE)
        assertThat(hot.status).isEqualTo(HealthStatus.DEGRADED)
        assertThat(overheating.issues).containsExactly(HealthIssue.OVERHEATING)
        assertThat(overheating.status).isEqualTo(HealthStatus.CRITICAL)
    }

    @Test
    fun `o problema mais grave define o status e os críticos vêm primeiro`() {
        val result = evaluator.evaluate(
            healthData(
                sdCard = SdCardInfo(SdCardStatus.FULL),
                connectivity = ConnectivityInfo(NetworkType.GSM, signalDbm = -115),
                temperatureCelsius = 90.0,
            ),
        )

        assertThat(result.status).isEqualTo(HealthStatus.CRITICAL)
        assertThat(result.issues).containsExactly(
            HealthIssue.OVERHEATING,
            HealthIssue.SD_CARD_FULL,
            HealthIssue.WEAK_SIGNAL,
        )
    }

    companion object {
        @JvmStatic
        fun sdCardScenarios(): List<Arguments> = listOf(
            Arguments.of(SdCardStatus.MISSING, HealthIssue.SD_CARD_MISSING, HealthStatus.CRITICAL),
            Arguments.of(SdCardStatus.FAILED, HealthIssue.SD_CARD_FAILED, HealthStatus.CRITICAL),
            Arguments.of(SdCardStatus.DEGRADED, HealthIssue.SD_CARD_DEGRADED, HealthStatus.DEGRADED),
            Arguments.of(SdCardStatus.FULL, HealthIssue.SD_CARD_FULL, HealthStatus.DEGRADED),
        )
    }
}
