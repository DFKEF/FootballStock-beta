package com.dfkef.footballstock.global.error;

import lombok.Getter;

/** 서비스 로직이 던지는 예외 — {@link ErrorCode}를 품고 {@link GlobalExceptionHandler}가 HTTP 응답으로 변환한다. */
@Getter
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;

    /**
     * 서비스 오류 코드를 HTTP 응답까지 전달할 비즈니스 예외로 만든다.
     *
     * @param errorCode 이 예외에 대응하는 에러 코드
     */
    public BusinessException(ErrorCode errorCode) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
    }
}
