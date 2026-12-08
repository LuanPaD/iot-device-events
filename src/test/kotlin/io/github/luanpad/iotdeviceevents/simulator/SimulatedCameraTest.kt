package io.github.luanpad.iotdeviceevents.simulator

import io.github.luanpad.iotdeviceevents.domain.DeviceEventValidator
import io.github.luanpad.iotdeviceevents.domain.HealthReportData
import io.github.luanpad.iotdeviceevents.domain.SdCardStatus
import jakarta.validation.Validation
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import kotlin.random.Random

class SimulatedCameraTest {

    private val validator = DeviceEventValidator(
        Validation.buildDefaultValidatorFactory().validator,
        maxClockSkew = Duration.ofMinutes(5),
        maxEventAge = Duration.ofDays(30),
    )

    /** Começo de um ciclo de conectividade: a câmera intermitente está com sinal. */
    private val start = Instant.ofEpochSecond(SimulatedCamera.CONNECTIVITY_CYCLE_MINUTES * 60L * 1_000_000)

    @Test
    fun `todo evento gerado passa na validação da API`() {
        val cameras = (1..22).map { SimulatedCamera.forIndex(it, Random(42)) }

        repeat(600) { tick ->
            val now = start.plusSeconds(tick * 2L)
            cameras.forEach { camera ->
                camera.nextEvents(now).forEach { request ->
                    assertThatCode { validator.validate(request.toEvent(camera.deviceId, receivedAt = now)) }
                        .doesNotThrowAnyException()
                }
            }
        }
    }

    @Test
    fun `cartão SD envelhecido passa de degradado a falha`() {
        val camera = SimulatedCamera.forIndex(5, Random(7))

        val statuses = (1..1_000).flatMap { tick -> camera.nextEvents(start.plusSeconds(tick * 2L)) }
            .mapNotNull { (it.data as? HealthReportData)?.sdCard?.status }

        assertThat(statuses).contains(SdCardStatus.OK, SdCardStatus.DEGRADED)
        assertThat(statuses.last()).isEqualTo(SdCardStatus.FAILED)
    }

    @Test
    fun `câmera sem sinal guarda os eventos e envia atrasados quando o sinal volta`() {
        val camera = SimulatedCamera.forIndex(11, Random(3))
        val offline = start.plus(Duration.ofMinutes(SimulatedCamera.ONLINE_MINUTES + 1L))
        val backOnline = start.plus(Duration.ofMinutes(SimulatedCamera.CONNECTIVITY_CYCLE_MINUTES.toLong()))

        val sentWhileOffline = (0 until 60).flatMap { tick -> camera.nextEvents(offline.plusSeconds(tick * 2L)) }
        val flushed = camera.nextEvents(backOnline)

        assertThat(camera.isConnected(offline)).isFalse()
        assertThat(sentWhileOffline).isEmpty()
        assertThat(flushed).isNotEmpty()
        assertThat(flushed.first().occurredAt).isBefore(backOnline.minus(Duration.ofMinutes(10)))
    }
}
