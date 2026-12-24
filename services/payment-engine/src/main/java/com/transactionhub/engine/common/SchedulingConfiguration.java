package com.transactionhub.engine.common;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Background jobs such as payment expiry. Can be turned off, for example on a second instance. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "transactionhub.scheduling.enabled", havingValue = "true", matchIfMissing = true)
class SchedulingConfiguration {}
