package io.github.luanpad.iotdeviceevents.integration

import io.github.luanpad.iotdeviceevents.observability.EventMetrics
import org.hamcrest.Matchers.greaterThanOrEqualTo
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.get

/** Endpoints de operação: health com probes, build info e as métricas próprias do pipeline. */
class ActuatorIntegrationTest : IntegrationTestSupport() {

    @Test
    fun `health mostra o banco e expõe as probes de liveness e readiness`() {
        mockMvc.get("/actuator/health").andExpect {
            status { isOk() }
            jsonPath("$.status") { value("UP") }
            jsonPath("$.components.db.status") { value("UP") }
        }
        mockMvc.get("/actuator/health/liveness").andExpect { status { isOk() } }
        mockMvc.get("/actuator/health/readiness").andExpect { status { isOk() } }
    }

    @Test
    fun `info traz nome e versão do build`() {
        mockMvc.get("/actuator/info").andExpect {
            status { isOk() }
            jsonPath("$.build.artifact") { value("iot-device-events") }
            jsonPath("$.java.version") { exists() }
        }
    }

    @Test
    fun `métricas do pipeline ficam disponíveis no Actuator`() {
        postEvent(newDeviceId(), safetyJson())

        mockMvc.get("/actuator/metrics/${EventMetrics.RECEIVED}") { param("tag", "type:safety") }.andExpect {
            status { isOk() }
            jsonPath("$.measurements[0].value") { value(greaterThanOrEqualTo(1.0)) }
        }
    }
}
