package com.dfkef.footballstock.global.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.context.annotation.Configuration;

/** Swagger UI에 표시할 FootballStock API 정보와 JWT 인증 방식을 정의한다. */
@Configuration
@OpenAPIDefinition(info = @Info(
        title = "FootballStock API",
        version = "v1",
        description = "FootballStock 백엔드 HTTP API"
))
@SecurityScheme(
        name = OpenApiConfig.BEARER_AUTH,
        type = SecuritySchemeType.HTTP,
        scheme = "bearer",
        bearerFormat = "JWT",
        description = "로그인으로 발급받은 Access Token을 입력합니다."
)
public class OpenApiConfig {

    public static final String BEARER_AUTH = "bearerAuth";
}
