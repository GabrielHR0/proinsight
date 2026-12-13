package com.prosup.proinsight.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prosup.proinsight.infrastructure.persistence.document.composite.PersistedComponentReadConverter;
import com.prosup.proinsight.infrastructure.persistence.document.composite.PersistedComponentWriteConverter;
import org.springframework.boot.autoconfigure.domain.EntityScanner;
import org.springframework.boot.autoconfigure.mongo.MongoClientSettingsBuilderCustomizer;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.task.TaskExecutor;
import org.springframework.data.annotation.TypeAlias;
import org.springframework.data.mongodb.MongoManagedTypes;
import org.springframework.data.mongodb.config.EnableMongoAuditing;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

@EnableMongoAuditing
@EnableAspectJAutoProxy

@Configuration
public class MongoConfig {

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public MongoClientSettingsBuilderCustomizer mongoTimeoutCustomizer() {
        return builder -> builder
                .applyToSocketSettings(socket -> socket
                        .connectTimeout(5, TimeUnit.SECONDS)
                        .readTimeout(10, TimeUnit.SECONDS))
                .applyToClusterSettings(cluster -> cluster
                        .serverSelectionTimeout(5, TimeUnit.SECONDS));
    }

    /**
     * Registra eagerly todos os documentos e aliases de tipo do projeto.
     *
     * O Spring Boot escaneia apenas classes anotadas com {@link Document}. Subclasses polimorficas
     * anotadas somente com {@link TypeAlias} (ex.: {@code MedicaoDocument}) ficam de fora e o alias
     * so passa a ser conhecido depois que a primeira escrita daquele subtipo acontece no processo.
     * Em uma leitura a frio (dados vindos de seed/importacao), o conversor nao consegue resolver
     * {@code _class = "medicaoBioimpedancia"} e tenta instanciar a classe abstrata.
     */
    @Bean
    public MongoManagedTypes mongoManagedTypes(ApplicationContext applicationContext) throws ClassNotFoundException {
        EntityScanner scanner = new EntityScanner(applicationContext);
        Set<Class<?>> managedTypes = new HashSet<>(scanner.scan(Document.class, TypeAlias.class));
        return MongoManagedTypes.fromIterable(managedTypes);
    }

    @Bean
    public MongoCustomConversions mongoCustomConversions(ObjectMapper objectMapper) {
        return MongoCustomConversions.create(adapter -> {
            adapter.registerConverter(new PersistedComponentReadConverter(objectMapper));
            adapter.registerConverter(new PersistedComponentWriteConverter(objectMapper));
        });
    }

    @Bean
    public TaskExecutor taskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(8);
        executor.setQueueCapacity(100);
        executor.setTaskDecorator(new TenantContextTaskDecorator());
        executor.setThreadNamePrefix("proinsight-async-");
        executor.initialize();
        return executor;
    }
}
