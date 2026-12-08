package io.github.luanpad.iotdeviceevents

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication

@SpringBootApplication
@ConfigurationPropertiesScan
class IotDeviceEventsApplication

fun main(args: Array<String>) {
    runApplication<IotDeviceEventsApplication>(*args)
}
