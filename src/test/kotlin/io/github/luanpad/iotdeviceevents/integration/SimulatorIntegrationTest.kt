package io.github.luanpad.iotdeviceevents.integration

import org.hamcrest.Matchers.greaterThanOrEqualTo
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.annotation.DirtiesContext
import org.springframework.test.web.servlet.get

/**
 * O simulador ligado como no docker compose: câmeras simuladas chamam a API por HTTP
 * (servidor real em porta aleatória) e os eventos chegam ao banco pelo Kafka.
 * O contexto é fechado no fim para o simulador parar de enviar eventos.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "app.simulator.enabled=true",
        "app.simulator.devices=12",
        "app.simulator.interval=100ms",
        "app.simulator.initial-delay=0s",
    ],
)
@DirtiesContext
class SimulatorIntegrationTest : IntegrationTestSupport() {

    @Test
    fun `câmeras simuladas alimentam a visão da frota pela API`() {
        eventually {
            mockMvc.get("/api/v1/fleet/health/summary").andExpect {
                status { isOk() }
                jsonPath("$.totalDevices") { value(greaterThanOrEqualTo(10)) }
                jsonPath("$.byStatus.healthy") { value(greaterThanOrEqualTo(1)) }
            }
        }
        mockMvc.get("/api/v1/devices/CAM-0004/health").andExpect {
            status { isOk() }
            jsonPath("$.vehicleId") { value("VH-1004") }
        }
    }
}
