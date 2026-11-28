package com.docintel.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.time.Clock;

/**
 * Web-layer configuration: CORS for the Next.js frontend and the OpenAPI (Swagger) description.
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final AppProperties props;

    public WebConfig(AppProperties props) {
        this.props = props;
    }

    /** Allow the frontend (default http://localhost:3000) to call the API from the browser. */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins(props.security().allowedOrigins().toArray(String[]::new))
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .maxAge(3600);
    }

    /** Swagger UI metadata + the X-API-Key header so endpoints can be tried from the browser. */
    @Bean
    public OpenAPI openApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Document Intelligence API")
                        .version("1.0.0")
                        .description("Upload invoices (PDF, images, Excel, CSV), track processing, "
                                + "review extracted data, correct values and search documents."))
                .components(new Components().addSecuritySchemes(ApiKeyFilter.HEADER,
                        new SecurityScheme().type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.HEADER).name(ApiKeyFilter.HEADER)))
                .addSecurityItem(new SecurityRequirement().addList(ApiKeyFilter.HEADER));
    }

    /** A single injectable clock makes time-dependent code (backoff, date checks) testable. */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
