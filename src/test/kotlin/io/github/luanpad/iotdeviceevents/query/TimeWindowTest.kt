package io.github.luanpad.iotdeviceevents.query

import io.github.luanpad.iotdeviceevents.Fixtures.NOW
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Duration

class TimeWindowTest {

    @Test
    fun `sem parâmetros cobre os últimos 7 dias até agora`() {
        assertThat(TimeWindow.of(from = null, to = null, now = NOW))
            .isEqualTo(TimeWindow(NOW.minus(Duration.ofDays(7)), NOW))
    }

    @Test
    fun `só com o fim informado a janela começa 7 dias antes dele`() {
        val to = NOW.minus(Duration.ofDays(30))

        assertThat(TimeWindow.of(from = null, to = to, now = NOW))
            .isEqualTo(TimeWindow(to.minus(Duration.ofDays(7)), to))
    }

    @Test
    fun `aceita a janela máxima de 90 dias`() {
        val from = NOW.minus(Duration.ofDays(90))

        assertThat(TimeWindow.of(from = from, to = null, now = NOW)).isEqualTo(TimeWindow(from, NOW))
    }

    @Test
    fun `rejeita janela maior que 90 dias`() {
        val error = assertThrows<InvalidQueryException> {
            TimeWindow.of(from = NOW.minus(Duration.ofDays(91)), to = null, now = NOW)
        }

        assertThat(error.message).contains("90 dias")
    }

    @Test
    fun `rejeita início depois do fim`() {
        assertThrows<InvalidQueryException> { TimeWindow.of(from = NOW, to = NOW.minusSeconds(1), now = NOW) }
    }
}
