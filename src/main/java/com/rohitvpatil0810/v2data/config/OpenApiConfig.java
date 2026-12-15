package com.rohitvpatil0810.v2data.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI v2dataOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("v2data API")
                        .description("Voice to structured data: audio upload, transcription, and structured notes.")
                        .version("0.0.1"));
    }
}
