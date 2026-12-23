package com.transactionhub.gateway;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param processingDelay how long a normal authorization takes
 * @param slowDelay how long the slow test card takes
 * @param timeoutDelay how long the timeout test card holds the request before answering
 */
@ConfigurationProperties("simulator")
public record SimulatorProperties(String name, Duration processingDelay, Duration slowDelay, Duration timeoutDelay) {}
