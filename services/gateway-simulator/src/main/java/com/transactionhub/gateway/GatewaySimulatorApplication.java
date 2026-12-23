package com.transactionhub.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Plays the part of a card network and bank so payments can be tested without touching real money. It only
 * accepts test card tokens and refuses anything that looks like a real card number.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class GatewaySimulatorApplication {

    public static void main(String[] args) {
        SpringApplication.run(GatewaySimulatorApplication.class, args);
    }
}
