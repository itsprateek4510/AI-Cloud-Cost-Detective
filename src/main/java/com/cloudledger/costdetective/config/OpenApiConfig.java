package com.cloudledger.costdetective.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI cloudLedgerOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("CloudLedger Cost Detective API")
                        .version("1.0.0")
                        .description("Read-only AWS cost and misconfiguration scanner. "
                                + "All resource endpoints are scoped to the authenticated owner."))
                .schemaRequirement("bearerAuth", new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT"));
    }
}
