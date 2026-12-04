package com.ultikits.plugins.backup.config;

import com.ultikits.ultitools.annotations.Bean;
import com.ultikits.ultitools.annotations.Configuration;

import java.time.Clock;

@Configuration
public class BackupTimeConfiguration {
    @Bean
    public Clock backupClock() {
        return Clock.systemUTC();
    }
}
