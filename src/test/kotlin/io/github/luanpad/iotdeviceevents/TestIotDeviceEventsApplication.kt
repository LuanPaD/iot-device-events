package io.github.luanpad.iotdeviceevents

import org.springframework.boot.fromApplication
import org.springframework.boot.with

/**
 * Sobe a aplicação com Kafka e PostgreSQL em containers, sem docker compose:
 * `./gradlew bootTestRun` (precisa do Docker rodando).
 */
fun main(args: Array<String>) {
    fromApplication<IotDeviceEventsApplication>().with(TestcontainersConfiguration::class).run(*args)
}
