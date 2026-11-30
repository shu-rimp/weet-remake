package com.shurimp.weet_remake.config

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling

@Configuration
@EnableScheduling
@ConditionalOnProperty(value = ["app.scheduling.enabled"], havingValue = "true", matchIfMissing = true)
class SchedulingConfig