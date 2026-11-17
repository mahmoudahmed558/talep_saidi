package com.elsaidi.TalebSaidi.common.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    public static final String BEARER_AUTH_SCHEME = "bearerAuth";

    @Bean
    public OpenAPI talebSaidiOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("منصة طالب صعيدي — REST API")
                        .description("التوثيق الرسمي لواجهات برمجة التطبيقات لمنصة طالب صعيدي التعليمية (Multi-tenant Modular Monolith LMS)")
                        .version("v1.0.0")
                        .contact(new Contact()
                                .name("فريق هندسة طالب صعيدي")
                                .email("dev@talebsaidi.com"))
                        .license(new License()
                                .name("Proprietary")
                                .url("https://talebsaidi.com")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH_SCHEME))
                .components(new Components()
                        .addSecuritySchemes(BEARER_AUTH_SCHEME,
                                new SecurityScheme()
                                        .name(BEARER_AUTH_SCHEME)
                                        .type(SecurityScheme.Type.HTTP)
                                        .scheme("bearer")
                                        .bearerFormat("JWT")
                                        .description("أدخل رمز JWT للوصول إلى الواجهات المحمية. مثال: Bearer {token}")));
    }
}
