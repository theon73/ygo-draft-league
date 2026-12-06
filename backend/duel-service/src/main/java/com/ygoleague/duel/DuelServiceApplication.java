package com.ygoleague.duel;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * The duel service: runs duels in the EDOPro core for the league app (docs/duel-sim-plan.md). For now just the app
 * and its health check (YGO-106); the engine host comes in YGO-108, sessions in YGO-110.
 */
@SpringBootApplication
public class DuelServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(DuelServiceApplication.class, args);
    }
}
