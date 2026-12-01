package org.example.eshop.commerce.web;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfiguration {
    @Bean
    OpenAPI nepNhaOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Nếp Nhà — Interior Commerce REST API")
                        .version("1.10.0")
                        .description("""
                                REST API cho hệ thống thương mại điện tử nội thất Nếp Nhà (Spring Boot + MariaDB + Redis).
                                Xác thực bằng HttpSession cookie (`JSESSIONID`) qua `POST /api/session/login`;
                                các request ghi (`POST`, `PUT`, `PATCH`, `DELETE`) yêu cầu CSRF token lấy từ `GET /api/csrf`.
                                """))
                .components(new Components()
                        .addSecuritySchemes("sessionCookie", new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.COOKIE)
                                .name("JSESSIONID")
                                .description("Session cookie được cấp sau khi đăng nhập tại POST /api/session/login"))
                        .addSecuritySchemes("csrfToken", new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.HEADER)
                                .name("X-CSRF-TOKEN")
                                .description("CSRF token lấy từ GET /api/csrf (bắt buộc cho các request ghi)")));
    }
}
