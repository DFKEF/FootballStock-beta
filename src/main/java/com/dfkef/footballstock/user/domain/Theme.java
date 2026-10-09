package com.dfkef.footballstock.user.domain;

/** 회원이 선택한 화면 테마. SYSTEM은 기기의 테마를 따른다. 저장하는 곳: {@code MemberSettings.theme}. */
public enum Theme {
    /** 밝은 화면. 기본값. */
    LIGHT,
    /** 어두운 화면. */
    DARK,
    /** 기기 설정을 따른다. */
    SYSTEM
}
