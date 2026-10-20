package pl.schoolalarm.backend.config;

import java.time.Duration;

import jakarta.annotation.PostConstruct;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "alarm.push-api")
public class PushApiProperties {
    private Duration window = Duration.ofMinutes(1);
    private int maxBuckets = 4096;
    private int endpointDeviceLimit = 12;
    private int endpointIpLimit = 120;
    private int testDeviceLimit = 2;
    private int testIpLimit = 30;
    private int statusDeviceLimit = 60;
    private int statusIpLimit = 300;
    private int schoolStatusDeviceLimit = 60;
    private int schoolStatusIpLimit = 6000;
    private int schoolReceiptDeviceLimit = 120;
    private int schoolReceiptIpLimit = 12000;
    private int schoolCommandDeviceLimit = 30;
    private int schoolCommandIpLimit = 600;

    public Duration getWindow() { return window; }
    public void setWindow(Duration window) { this.window = window; }
    public int getMaxBuckets() { return maxBuckets; }
    public void setMaxBuckets(int maxBuckets) { this.maxBuckets = maxBuckets; }
    public int getEndpointDeviceLimit() { return endpointDeviceLimit; }
    public void setEndpointDeviceLimit(int value) { endpointDeviceLimit = value; }
    public int getEndpointIpLimit() { return endpointIpLimit; }
    public void setEndpointIpLimit(int value) { endpointIpLimit = value; }
    public int getTestDeviceLimit() { return testDeviceLimit; }
    public void setTestDeviceLimit(int value) { testDeviceLimit = value; }
    public int getTestIpLimit() { return testIpLimit; }
    public void setTestIpLimit(int value) { testIpLimit = value; }
    public int getStatusDeviceLimit() { return statusDeviceLimit; }
    public void setStatusDeviceLimit(int value) { statusDeviceLimit = value; }
    public int getStatusIpLimit() { return statusIpLimit; }
    public void setStatusIpLimit(int value) { statusIpLimit = value; }
    public int getSchoolStatusDeviceLimit() { return schoolStatusDeviceLimit; }
    public void setSchoolStatusDeviceLimit(int value) { schoolStatusDeviceLimit = value; }
    public int getSchoolStatusIpLimit() { return schoolStatusIpLimit; }
    public void setSchoolStatusIpLimit(int value) { schoolStatusIpLimit = value; }
    public int getSchoolReceiptDeviceLimit() { return schoolReceiptDeviceLimit; }
    public void setSchoolReceiptDeviceLimit(int value) { schoolReceiptDeviceLimit = value; }
    public int getSchoolReceiptIpLimit() { return schoolReceiptIpLimit; }
    public void setSchoolReceiptIpLimit(int value) { schoolReceiptIpLimit = value; }
    public int getSchoolCommandDeviceLimit() { return schoolCommandDeviceLimit; }
    public void setSchoolCommandDeviceLimit(int value) { schoolCommandDeviceLimit = value; }
    public int getSchoolCommandIpLimit() { return schoolCommandIpLimit; }
    public void setSchoolCommandIpLimit(int value) { schoolCommandIpLimit = value; }

    @PostConstruct
    void validate() {
        if (window == null || window.compareTo(Duration.ofSeconds(1)) < 0
                || window.compareTo(Duration.ofDays(1)) > 0) {
            throw new IllegalStateException("PUSH_API_ATTEMPT_WINDOW must be between 1s and 24h");
        }
        if (maxBuckets < 2 || maxBuckets > 1_000_000) {
            throw new IllegalStateException("PUSH_API_MAX_BUCKETS must be between 2 and 1000000");
        }
        for (int limit : new int[]{endpointDeviceLimit, endpointIpLimit, testDeviceLimit,
                testIpLimit, statusDeviceLimit, statusIpLimit, schoolStatusDeviceLimit, schoolStatusIpLimit,
                schoolReceiptDeviceLimit, schoolReceiptIpLimit, schoolCommandDeviceLimit, schoolCommandIpLimit}) {
            if (limit < 1 || limit > 1_000_000) {
                throw new IllegalStateException("Push API rate limits must be between 1 and 1000000");
            }
        }
    }
}
