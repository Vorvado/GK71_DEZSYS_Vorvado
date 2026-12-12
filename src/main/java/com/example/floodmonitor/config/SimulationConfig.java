package com.example.floodmonitor.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.util.Random;
import java.util.random.RandomGenerator;

@Configuration
public class SimulationConfig {

    /** Systemuhr in UTC. Tests ersetzen sie durch Clock.fixed(...) oder eine steuerbare Uhr. */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /** Zufallsquelle der Simulation. Mit simulation.seed reproduzierbar. */
    @Bean
    public RandomGenerator simulationRandom(@Value("${simulation.seed:#{null}}") Long seed) {
        return seed != null ? new Random(seed) : new Random();
    }
}
