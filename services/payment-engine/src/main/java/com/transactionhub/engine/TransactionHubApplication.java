package com.transactionhub.engine;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

// Users live in our own tables, so Spring's generated default user is not wanted.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class TransactionHubApplication {

    public static void main(String[] args) {
        SpringApplication.run(TransactionHubApplication.class, args);
    }
}
