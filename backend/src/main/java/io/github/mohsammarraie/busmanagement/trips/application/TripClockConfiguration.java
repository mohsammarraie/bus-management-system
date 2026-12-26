package io.github.mohsammarraie.busmanagement.trips.application;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class TripClockConfiguration {
    @Bean
    Clock tripClock() {
        return Clock.systemUTC();
    }
}
