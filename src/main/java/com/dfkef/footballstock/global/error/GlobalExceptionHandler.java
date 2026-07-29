package com.dfkef.footballstock.global.error;

import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 전역 예외 처리기.
 * <p>
 * {@link BusinessException}을 {@link ProblemDetail} 응답으로 변환한다.
 * 클라이언트는 {@code detail}(사람이 읽는 메시지)이 아니라 {@code code} 프로퍼티
 * (에러 코드 상수 이름)로 분기해야 한다 — {@link ErrorCode} 클래스 문서 참고.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * @param e 서비스 계층에서 던진 비즈니스 예외
     * @return {@code detail}에 메시지, {@code code} 프로퍼티에 에러 코드 이름을 담은 응답
     */
    @ExceptionHandler(BusinessException.class)
    public ProblemDetail handleBusiness(BusinessException e) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(e.getErrorCode().getStatus(), e.getMessage());
        pd.setProperty("code", e.getErrorCode().name());
        return pd;
    }
}
