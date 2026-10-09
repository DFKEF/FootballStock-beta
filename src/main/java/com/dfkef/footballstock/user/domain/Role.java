package com.dfkef.footballstock.user.domain;

/**
 * 회원 종류. 봇도 회원이다({@code BOT}) — 유저와 같은 지갑·보유·주문 경로를 쓴다(D9/D30).
 * <ul>
 *   <li>{@code USER} — 사람 유저. Refresh Token 발급 대상
 *   <li>{@code BOT} — 합성 투자자. 저자산 보너스 대상이 아니고(D42), 종목 봇 강도가 OFF면 주문이 거절된다
 *   <li>{@code ADMIN} — 운영자. {@code /api/admin/**}에 접근한다
 * </ul>
 * JWT의 {@code role} claim과 Spring Security 권한({@code ROLE_역할})으로도 쓰인다.
 */
public enum Role {
    USER, BOT, ADMIN
}
