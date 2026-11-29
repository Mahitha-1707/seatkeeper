package com.seatkeeper;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.scheduling.annotation.EnableScheduling;

// The in-memory UserDetailsService is excluded: users live in MySQL and
// requests authenticate with database-backed bearer tokens.
@EnableScheduling
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class SeatkeeperApplication {

    public static void main(String[] args) {
        SpringApplication.run(SeatkeeperApplication.class, args);
    }
}
