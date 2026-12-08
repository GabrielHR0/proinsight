package com.prosup.proinsight.config;

import com.mongodb.MongoClientSettings;
import org.junit.jupiter.api.Test;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.core.annotation.Order;

import java.lang.reflect.Method;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class MongoConfigTest {

    @Test
    void mongoTimeoutCustomizerAppliesBoundedTimeoutsWithHighestPrecedence() throws Exception {
        MongoConfig config = new MongoConfig();
        Method method = MongoConfig.class.getMethod("mongoTimeoutCustomizer");
        Order order = AnnotationUtils.findAnnotation(method, Order.class);
        assertThat(order).isNotNull();
        assertThat(order.value()).isEqualTo(Ordered.HIGHEST_PRECEDENCE);

        MongoClientSettings.Builder builder = MongoClientSettings.builder();
        config.mongoTimeoutCustomizer().customize(builder);
        MongoClientSettings settings = builder.build();

        assertThat(settings.getSocketSettings().getConnectTimeout(TimeUnit.MILLISECONDS)).isEqualTo(5_000L);
        assertThat(settings.getSocketSettings().getReadTimeout(TimeUnit.MILLISECONDS)).isEqualTo(10_000L);
        assertThat(settings.getClusterSettings().getServerSelectionTimeout(TimeUnit.MILLISECONDS)).isEqualTo(5_000L);
    }
}
