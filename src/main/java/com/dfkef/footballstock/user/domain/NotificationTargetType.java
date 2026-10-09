package com.dfkef.footballstock.user.domain;

/** 관리자 공지의 수신 범위. 쓰는 곳: {@code NotificationService.send}. */
public enum NotificationTargetType {
    /** 탈퇴하지 않은 일반 회원 전체. */
    ALL,
    /** 지정한 선수를 보유한 회원. */
    HOLDERS,
    /** 지정한 회원 한 명. */
    MEMBER
}
