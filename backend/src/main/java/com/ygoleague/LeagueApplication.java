package com.ygoleague;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class LeagueApplication {
    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(LeagueApplication.class);
        app.addListeners(new ProductionSettings());   // checked before any bean starts
        app.run(args);
    }
}
