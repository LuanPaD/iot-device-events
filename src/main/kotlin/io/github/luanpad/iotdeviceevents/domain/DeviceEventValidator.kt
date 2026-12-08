package io.github.luanpad.iotdeviceevents.domain

import jakarta.validation.Validator
import java.time.Duration
import java.util.UUID

/**
 * Regras de validação de um [DeviceEvent].
 *
 * Roda na API, para responder 400 na hora, e de novo no consumer antes de gravar: o
 * tópico também pode receber mensagens de outros produtores (ex.: uma ponte MQTT),
 * então o consumer não confia em quem publicou.
 */
class DeviceEventValidator(
    private val beanValidator: Validator,
    private val maxClockSkew: Duration,
    private val maxEventAge: Duration,
) {

    fun validate(event: DeviceEvent) {
        val violations = constraintViolations(event) + timingViolations(event)
        if (violations.isNotEmpty()) {
            throw InvalidDeviceEventException(event.eventId, violations)
        }
    }

    private fun constraintViolations(event: DeviceEvent): List<String> =
        beanValidator.validate(event)
            .map { "${it.propertyPath}: ${it.message}" }
            .sorted()

    // O relógio da câmera pode estar adiantado ou atrasado; comparamos com a hora em que
    // a plataforma recebeu o evento, e não com "agora", para o resultado não depender do
    // atraso (lag) do consumer.
    private fun timingViolations(event: DeviceEvent): List<String> = buildList {
        if (event.occurredAt.isAfter(event.receivedAt.plus(maxClockSkew))) {
            add("occurredAt: está no futuro em relação ao recebimento (tolerância de ${maxClockSkew.toMinutes()} min)")
        }
        if (event.occurredAt.isBefore(event.receivedAt.minus(maxEventAge))) {
            add("occurredAt: é mais antigo que o limite de ${maxEventAge.toDays()} dias")
        }
    }
}

class InvalidDeviceEventException(
    val eventId: UUID?,
    val violations: List<String>,
) : RuntimeException("Evento inválido${eventId?.let { " ($it)" }.orEmpty()}: ${violations.joinToString("; ")}")
