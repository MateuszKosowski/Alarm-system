package pl.schoolalarm.backend.config;

import java.util.List;
import java.util.function.ObjIntConsumer;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushApiPropertiesTest {
    @Test
    void everySchoolApiCapacityMustBePositiveAndBounded() {
        List<ObjIntConsumer<PushApiProperties>> setters = List.of(
                PushApiProperties::setSchoolStatusDeviceLimit, PushApiProperties::setSchoolStatusIpLimit,
                PushApiProperties::setSchoolReceiptDeviceLimit, PushApiProperties::setSchoolReceiptIpLimit,
                PushApiProperties::setSchoolCommandDeviceLimit, PushApiProperties::setSchoolCommandIpLimit);
        for (ObjIntConsumer<PushApiProperties> setter : setters) {
            for (int invalid : new int[]{0, -1, 1_000_001}) {
                PushApiProperties properties = new PushApiProperties();
                setter.accept(properties, invalid);
                assertThatThrownBy(properties::validate).isInstanceOf(IllegalStateException.class);
            }
            PushApiProperties properties = new PushApiProperties();
            setter.accept(properties, 1);
            assertThatCode(properties::validate).doesNotThrowAnyException();
        }
    }
}
