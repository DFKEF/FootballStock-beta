# Swagger API Documentation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 현재 작성된 모든 HTTP API가 Swagger UI에서 기능·입력·인증 요구사항별로 구분되어 보이게 한다.

**Architecture:** Springdoc의 OpenAPI Bean에 JWT Bearer 보안 스키마를 한 번 정의한다. 각 Controller에는 태그를, 각 매핑 메서드에는 요약·설명·보안 요구사항을 붙이며 실제 Spring Security 경로 정책은 바꾸지 않는다.

**Tech Stack:** Java 25, Spring Boot 4.1, Spring MVC, Spring Security, springdoc-openapi 3.0.3

## Global Constraints

- 테스트 파일은 수정하지 않는다.
- 공개 API는 회원가입·로그인·Refresh Token 재발급, 선수·시장 조회다.
- `/api/admin/**`는 관리자 Access Token이 필요하다.
- 그 외 API는 Access Token이 필요하다.
- 미구현 골격 API는 Swagger 설명에서 현재 미구현임을 숨기지 않는다.

---

### Task 1: OpenAPI 공통 인증 설정

**Files:**
- Create: `src/main/java/com/dfkef/footballstock/global/config/OpenApiConfig.java`

**Interfaces:**
- Consumes: HTTP Bearer JWT
- Produces: 이름이 `bearerAuth`인 OpenAPI Security Scheme

- [x] **Step 1: OpenAPI 정보와 Bearer 보안 스키마를 추가한다**

```java
@Bean
public OpenAPI footballStockOpenApi() {
    return new OpenAPI()
            .info(new Info().title("FootballStock API").version("v1"))
            .components(new Components().addSecuritySchemes(
                    "bearerAuth",
                    new SecurityScheme().type(SecurityScheme.Type.HTTP)
                            .scheme("bearer")
                            .bearerFormat("JWT")));
}
```

- [x] **Step 2: 소스 컴파일로 Springdoc 타입 연결을 확인한다**

Run: `gradlew.bat compileJava --no-daemon`
Expected: `BUILD SUCCESSFUL`

### Task 2: Controller별 Swagger 설명과 인증 표시

**Files:**
- Modify: `src/main/java/com/dfkef/footballstock/**/*Controller.java`

**Interfaces:**
- Consumes: 기존 Controller 매핑과 Javadoc
- Produces: `@Tag`, `@Operation`, `@SecurityRequirement`가 붙은 Swagger API 목록

- [x] **Step 1: Controller마다 기능 단위 태그를 추가한다**

```text
@Tag(name = "주문", description = "주문 접수·조회·수정·취소 API")
```

- [x] **Step 2: 모든 매핑 메서드에 요약과 필요한 설명을 추가한다**

```text
@Operation(summary = "내 주문 목록 조회", description = "status를 생략하면 전체 주문을 조회합니다.")
```

- [x] **Step 3: 인증이 필요한 Controller 또는 메서드에 Bearer 요구사항을 추가한다**

```text
@SecurityRequirement(name = "bearerAuth")
```

- [x] **Step 4: 공개 API에는 보안 요구사항을 붙이지 않고 보호 API에만 붙인다**

```text
@Operation(summary = "내 정보 조회", security = @SecurityRequirement(name = "bearerAuth"))
```

- [x] **Step 5: 소스 컴파일과 Javadoc을 실행한다**

Run: `gradlew.bat compileJava javadoc --no-daemon`
Expected: `BUILD SUCCESSFUL`

### Task 3: 문서와 최종 검증

**Files:**
- Modify: `D:/BackendStudy/Markdown/Project/FootballStock/System Structure.md`

**Interfaces:**
- Consumes: 최종 OpenAPI 설정과 Controller 주석
- Produces: Swagger UI 진입점·인증 사용법이 기록된 구조 문서

- [x] **Step 1: Swagger UI와 Authorize 사용법을 문서에 기록한다**

```text
/swagger-ui/index.html
→ Authorize
→ Bearer 입력란에 Access Token 입력
```

- [x] **Step 2: 테스트 파일을 수정하지 않고 전체 테스트를 실행해 현재 상태를 기록한다**

Run: `gradlew.bat test --no-daemon`
Result: 테스트 파일은 수정하지 않았으며, 전체 478개 중 기존 기능 영역 44개가 실패했다.
