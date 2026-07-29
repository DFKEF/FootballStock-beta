package com.dfkef.footballstock.player.domain;

/** 선수 종목의 거래 가능 상태. */
public enum PlayerStatus {
    /** 상장되어 거래할 수 있는 상태. */
    LISTED,
    /** 관리 사유로 거래가 중단된 상태. */
    SUSPENDED
}
