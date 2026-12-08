package io.github.luanpad.iotdeviceevents.config

import io.github.luanpad.iotdeviceevents.domain.DeviceEventValidator
import io.github.luanpad.iotdeviceevents.domain.HealthEvaluator
import jakarta.validation.Validator
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** As classes de domínio não dependem do Spring; aqui elas viram beans. */
@Configuration(proxyBeanMethods = false)
class DomainConfig {

    @Bean
    fun clock(): Clock = Clock.systemUTC()

    @Bean
    fun healthEvaluator(properties: AppProperties) = HealthEvaluator(properties.health.thresholds())

    @Bean
    fun deviceEventValidator(beanValidator: Validator, properties: AppProperties) = DeviceEventValidator(
        beanValidator = beanValidator,
        maxClockSkew = properties.ingestion.maxClockSkew,
        maxEventAge = properties.ingestion.maxEventAge,
    )
}
