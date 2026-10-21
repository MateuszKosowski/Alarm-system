package pl.schoolalarm.backend.config;

import java.time.Duration;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "alarm.school-alarms")
public class SchoolAlarmProperties {
    private Duration alarmTtl = Duration.ofMinutes(10);
    private Duration deliveryTtl = Duration.ofSeconds(120);
    private Duration cancelDeliveryTtl = Duration.ofSeconds(120);
    private Duration cancelledDisplayTtl = Duration.ofMinutes(30);
    private int recentLimit = 20;
    private int startCapacity = 3;
    private Duration startRefill = Duration.ofMinutes(1);
    private int cancelCapacity = 6;
    private Duration cancelRefill = Duration.ofSeconds(10);
    private int deliveryConcurrency = 4;

    public Duration getAlarmTtl() { return alarmTtl; }
    public void setAlarmTtl(Duration value) { alarmTtl = value; }
    public Duration getDeliveryTtl() { return deliveryTtl; }
    public void setDeliveryTtl(Duration value) { deliveryTtl = value; }
    public Duration getCancelDeliveryTtl() { return cancelDeliveryTtl; }
    public void setCancelDeliveryTtl(Duration value) { cancelDeliveryTtl = value; }
    public Duration getCancelledDisplayTtl() { return cancelledDisplayTtl; }
    public void setCancelledDisplayTtl(Duration value) { cancelledDisplayTtl = value; }
    public int getRecentLimit() { return recentLimit; }
    public void setRecentLimit(int value) { recentLimit = value; }
    public int getStartCapacity() { return startCapacity; }
    public void setStartCapacity(int value) { startCapacity = value; }
    public Duration getStartRefill() { return startRefill; }
    public void setStartRefill(Duration value) { startRefill = value; }
    public int getCancelCapacity() { return cancelCapacity; }
    public void setCancelCapacity(int value) { cancelCapacity = value; }
    public Duration getCancelRefill() { return cancelRefill; }
    public void setCancelRefill(Duration value) { cancelRefill = value; }
    public int getDeliveryConcurrency() { return deliveryConcurrency; }
    public void setDeliveryConcurrency(int value) { deliveryConcurrency = value; }

    @PostConstruct
    public void validate() {
        duration(alarmTtl, Duration.ofSeconds(1), Duration.ofHours(24), "SCHOOL_ALARM_TTL");
        duration(deliveryTtl, Duration.ofSeconds(1), Duration.ofSeconds(300), "SCHOOL_ALARM_DELIVERY_TTL");
        duration(cancelDeliveryTtl, Duration.ofSeconds(1), Duration.ofSeconds(300), "SCHOOL_ALARM_CANCEL_DELIVERY_TTL");
        duration(cancelledDisplayTtl, Duration.ofSeconds(1), Duration.ofDays(7), "SCHOOL_ALARM_CANCELLED_DISPLAY_TTL");
        duration(startRefill, Duration.ofSeconds(1), Duration.ofDays(1), "SCHOOL_ALARM_START_REFILL");
        duration(cancelRefill, Duration.ofSeconds(1), Duration.ofDays(1), "SCHOOL_ALARM_CANCEL_REFILL");
        if (recentLimit < 1 || recentLimit > 100 || startCapacity < 1 || startCapacity > 100
                || cancelCapacity < 1 || cancelCapacity > 100 || deliveryConcurrency < 1 || deliveryConcurrency > 16) {
            throw new IllegalStateException("School alarm capacities, recent limit or concurrency are outside allowed ranges");
        }
    }

    private static void duration(Duration value, Duration minimum, Duration maximum, String name) {
        if (value == null || value.getNano() != 0 || value.compareTo(minimum) < 0 || value.compareTo(maximum) > 0) {
            throw new IllegalStateException(name + " must be whole seconds within its allowed range");
        }
    }
}
