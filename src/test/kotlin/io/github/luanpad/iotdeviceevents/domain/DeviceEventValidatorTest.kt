package io.github.luanpad.iotdeviceevents.domain

import io.github.luanpad.iotdeviceevents.Fixtures.NOW
import io.github.luanpad.iotdeviceevents.Fixtures.healthData
import io.github.luanpad.iotdeviceevents.Fixtures.healthReport
import io.github.luanpad.iotdeviceevents.Fixtures.safetyData
import io.github.luanpad.iotdeviceevents.Fixtures.safetyEvent
import jakarta.validation.Validation
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.junit.jupiter.api.assertThrows
import java.time.Duration

class DeviceEventValidatorTest {

    private val validator = DeviceEventValidator(
        beanValidator = Validation.buildDefaultValidatorFactory().validator,
        maxClockSkew = Duration.ofMinutes(5),
        maxEventAge = Duration.ofDays(30),
    )

    @Test
    fun `aceita eventos válidos dos dois tipos`() {
        assertDoesNotThrow { validator.validate(safetyEvent()) }
        assertDoesNotThrow { validator.validate(healthReport()) }
    }

    @Test
    fun `tolera pequena diferença entre o relógio da câmera e o da plataforma`() {
        assertDoesNotThrow { validator.validate(safetyEvent(occurredAt = NOW.plus(Duration.ofMinutes(4)))) }
    }

    @Test
    fun `rejeita evento no futuro além da tolerância`() {
        val violations = violationsOf(safetyEvent(occurredAt = NOW.plus(Duration.ofMinutes(10))))

        assertThat(violations).singleElement().asString().startsWith("occurredAt")
    }

    @Test
    fun `rejeita evento mais antigo que o limite`() {
        val violations = violationsOf(safetyEvent(occurredAt = NOW.minus(Duration.ofDays(31))))

        assertThat(violations).singleElement().asString().startsWith("occurredAt")
    }

    @Test
    fun `rejeita valores fora da faixa e aponta o campo de cada erro`() {
        val event = safetyEvent(data = safetyData(speedKmh = 500.0).copy(location = GeoPoint(95.0, 10.0)))

        val violations = violationsOf(event)

        assertThat(violations).hasSize(2)
        assertThat(violations).anyMatch { it.startsWith("data.speedKmh") }
        assertThat(violations).anyMatch { it.startsWith("data.location.latitude") }
    }

    @Test
    fun `valida os campos aninhados do relatório de saúde`() {
        val event = healthReport(data = healthData(sdCard = SdCardInfo(SdCardStatus.OK, usedPercent = 140)))

        assertThat(violationsOf(event)).singleElement().asString().startsWith("data.sdCard.usedPercent")
    }

    @Test
    fun `rejeita deviceId com caracteres inválidos`() {
        val violations = violationsOf(safetyEvent(deviceId = "cam 01!"))

        assertThat(violations).singleElement().asString().startsWith("deviceId")
    }

    private fun violationsOf(event: DeviceEvent): List<String> =
        assertThrows<InvalidDeviceEventException> { validator.validate(event) }.violations
}
