package com.dfkef.footballstock.bot.domain;

/**
 * 주문 근거의 처리 상태. 실제 부분·전량 체결은 연결 주문에서 읽는다.
 * <ul>
 *   <li>{@code PENDING} — 고정했지만 아직 접수가 끝나지 않았다. 다음 접수 시도의 대상이다</li>
 *   <li>{@code PLACED} — 주문이 접수·연결됐다. 잔량이 남아 있으면 활성 근거로 본다</li>
 *   <li>{@code SKIPPED} — 주문 없이 기회만 소비했다(0주·비참여 틱·한도 등)</li>
 *   <li>{@code INVALIDATED} — 근거가 사라져 관리를 끝냈다(경계 이탈·사건 정정·봇 정지 등)</li>
 *   <li>{@code REJECTED} — 접수 불가가 확정됐다. 다시 접수하지 않는다</li>
 * </ul>
 */
public enum BotOrderSignalStatus {
    PENDING, PLACED, SKIPPED, INVALIDATED, REJECTED
}
