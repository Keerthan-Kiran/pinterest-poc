package com.bloomsocial.pinterest.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.unit.DataSize;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * Supplies the {@code WebClient.Builder} that {@link com.bloomsocial.pinterest.client.PinterestClient}
 * builds its per-host clients from — same bean the main backend's {@code WebClientConfig} provides,
 * so the client class needs no change on merge.
 *
 * <p>Boot does not auto-configure this builder for a servlet application, and the codec limit has
 * to be set here rather than left to {@code spring.codec.max-in-memory-size}: that property is
 * applied to Boot's own auto-configured builder, which is not the one in use.
 */
@Configuration
public class WebClientConfig {

    private final DataSize maxInMemorySize;

    public WebClientConfig(@Value("${spring.codec.max-in-memory-size:8MB}") DataSize maxInMemorySize) {
        this.maxInMemorySize = maxInMemorySize;
    }

    @Bean
    public WebClient.Builder webClientBuilder() {
        return WebClient.builder()
                // A base64 Pin body, and Pinterest's board listings, both exceed the 256KB default.
                .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize((int) maxInMemorySize.toBytes()));
    }
}
