package com.enterprise.automation.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI justRunItOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Just Run It API")
                .version("0.1")
                .description("Calls use the signed-in browser session. "
                        + "Operators and admins can call this API. "
                        + "A remote agent sends an IdP access token as Bearer. "
                        + "Deleting a job, a group, or an agent pool requires an admin."));
    }
}
