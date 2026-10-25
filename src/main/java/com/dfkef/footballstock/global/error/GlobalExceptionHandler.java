package com.dfkef.footballstock.global.error;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Arrays;

/**
 * 전역 예외 처리기.
 * <p>
 * {@link BusinessException}을 {@link ProblemDetail} 응답으로 변환한다.
 * 클라이언트는 {@code detail}(사람이 읽는 메시지)이 아니라 {@code code} 프로퍼티
 * (에러 코드 상수 이름)로 분기해야 한다 — {@link ErrorCode} 클래스 문서 참고.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    // 예외를 던진 위치를 찾을 때 스택에서 이 패키지로 시작하는 첫 줄을 고른다.
    private static final String PROJECT_PACKAGE = "com.dfkef.footballstock";

    /**
     * {@link BusinessException}을 표준 오류 응답 형식인 {@link ProblemDetail}로 바꾼다.
     * <p>
     * 응답에는 {@code status}, {@code detail}(영어 메시지), {@code code}(에러 코드 상수 이름)가 들어간다.
     * 이 처리기가 없는 다른 예외({@code IllegalStateException}·입력 검증 실패 등)는 Spring 기본 오류 응답으로 나간다.
     * <p>
     * <b>로그</b>
     * <ul>
     *   <li>요청 메서드·경로, 에러 코드, HTTP 상태, 예외를 던진 코드 위치({@code 클래스.메서드:줄})를 WARN으로 남긴다.</li>
     *   <li>비즈니스 예외는 예상한 거절이라 스택 전체 대신 던진 위치 한 줄만 남긴다.</li>
     *   <li>쿼리 문자열은 남기지 않는다. 이메일·닉네임 같은 값이 들어갈 수 있어서다.</li>
     * </ul>
     *
     * @param e 서비스 계층에서 던진 비즈니스 예외
     * @param request 예외가 난 HTTP 요청
     * @return {@code detail}에 메시지, {@code code} 프로퍼티에 에러 코드 이름을 담은 응답
     */
    @ExceptionHandler(BusinessException.class)
    public ProblemDetail handleBusiness(BusinessException e, HttpServletRequest request) {
        log.warn("Business exception. method={}, uri={}, code={}, status={}, thrownAt={}",
                request.getMethod(),
                request.getRequestURI(),
                e.getErrorCode().name(),
                e.getErrorCode().getStatus(),
                thrownAt(e));

        ProblemDetail pd = ProblemDetail.forStatusAndDetail(e.getErrorCode().getStatus(), e.getMessage());
        pd.setProperty("code", e.getErrorCode().name());
        return pd;
    }

    /*
        PRIVATE
     */

    /**
     * 예외를 던진 프로젝트 코드 위치를 {@code 클래스.메서드:줄} 형태로 돌려준다.
     * <p>
     * 스택 맨 위부터 내려가며 {@code com.dfkef.footballstock}로 시작하는 첫 줄을 쓴다.
     * {@code orElseThrow(() -> new BusinessException(...))}처럼 람다 안에서 던졌다면
     * 메서드 이름이 {@code lambda$getPlayer$0}처럼 찍히지만, 클래스와 줄 번호는 실제로 던진 곳이다.
     * <p>
     * 호출: {@link #handleBusiness}
     *
     * @param e 위치를 찾을 예외
     * @return 던진 위치, 프로젝트 코드 줄이 없으면 {@code unknown}
     */
    private String thrownAt(Throwable e) {
        return Arrays.stream(e.getStackTrace())
                .filter(frame -> frame.getClassName().startsWith(PROJECT_PACKAGE))
                .findFirst()
                .map(frame -> frame.getClassName().substring(frame.getClassName().lastIndexOf('.') + 1)
                        + "." + frame.getMethodName()
                        + ":" + frame.getLineNumber())
                .orElse("unknown");
    }
}
