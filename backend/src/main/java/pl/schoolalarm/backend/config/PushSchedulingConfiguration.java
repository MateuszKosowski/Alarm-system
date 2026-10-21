package pl.schoolalarm.backend.config;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration(proxyBeanMethods = false)
public class PushSchedulingConfiguration {
    private static final Logger LOGGER = LoggerFactory.getLogger(PushSchedulingConfiguration.class);

    @Bean
    Clock pushOutboxClock() {
        return Clock.systemUTC();
    }

    @Bean(destroyMethod = "shutdown")
    ThreadPoolTaskScheduler pushOutboxScheduler() {
        return scheduler("push-outbox-");
    }

    @Bean(destroyMethod = "shutdown")
    ThreadPoolTaskScheduler pushOutboxRecoveryScheduler() {
        return scheduler("push-outbox-recovery-");
    }

    @Bean(destroyMethod = "shutdown")
    ThreadPoolTaskScheduler pushBindingScheduler() { return scheduler("push-binding-"); }

    @Bean(destroyMethod = "shutdown")
    ThreadPoolTaskScheduler pushBindingRecoveryScheduler() { return scheduler("push-binding-recovery-"); }

    private ThreadPoolTaskScheduler scheduler(String prefix) {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix(prefix);
        scheduler.setRemoveOnCancelPolicy(true);
        scheduler.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        scheduler.setContinueExistingPeriodicTasksAfterShutdownPolicy(false);
        scheduler.setWaitForTasksToCompleteOnShutdown(false);
        scheduler.setErrorHandler(error -> LOGGER.error("Push task aborted: exceptionType={}",
                error.getClass().getName()));
        return scheduler;
    }
}
