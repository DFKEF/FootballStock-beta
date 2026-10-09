package com.dfkef.footballstock.global.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.context.annotation.Configuration;

/**
 * Swagger UI({@code /swagger-ui/index.html})에 보일 API 제목과 JWT 인증 방식을 정의한다.
 * <p>
 * <b>쓰는 곳</b> — 로그인이 필요한 Controller가 {@code @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)}를 붙여
 * Swagger 화면에 자물쇠를 표시한다. {@code Authorize} 칸에는 로그인으로 받은 Access Token을 넣는다(Refresh Token은 넣지 않는다).
 */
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

    /** 위 {@code @SecurityScheme}의 이름. Controller의 {@code @SecurityRequirement}가 같은 이름으로 이 인증 방식에 연결된다. */
    public static final String BEARER_AUTH = "bearerAuth";
}
