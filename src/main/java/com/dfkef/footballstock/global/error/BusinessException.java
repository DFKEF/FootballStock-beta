package com.dfkef.footballstock.global.error;

import lombok.Getter;

/**
 * 서비스·도메인 로직이 "이 요청은 처리할 수 없다"고 알릴 때 던지는 예외 — {@link ErrorCode}를 품는다.
 * <p>
 * <b>흐름</b> — 던지면 진행 중인 트랜잭션이 롤백되고, {@link GlobalExceptionHandler}가
 * {@link ErrorCode}의 HTTP 상태와 {@code code}(상수 이름)를 담은 응답으로 바꾼다.
 * <p>
 * 있어서는 안 되는 내부 상태(예: 주문 접수 중 지갑 행이 없음)는 코드에서 {@code IllegalStateException}으로 던진다.
 * 그 예외는 이 처리기를 거치지 않아 서버 오류로 드러난다.
 */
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
