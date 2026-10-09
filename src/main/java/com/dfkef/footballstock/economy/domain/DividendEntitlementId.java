package com.dfkef.footballstock.economy.domain;

import java.io.Serializable;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * {@code DividendEntitlement}의 복합키.
 * <p>
 * 파생 식별자 규칙(JPA 2.4.1.3): 엔티티의 {@code @Id} 필드가 {@code @ManyToOne}
 * 연관관계이면, IdClass 필드는 <b>이름은 그 연관관계 필드명</b>({@code fixture} 등)을,
 * <b>타입은 대상 엔티티의 ID 타입</b>({@code Long})을 따른다. 이름이 어긋나면
 * 컴파일은 통과하지만 JPA 메타데이터 검증(부팅) 단계에서 실패한다.
 * <p>
 * <b>쓰는 곳</b> — {@code DividendEntitlementRepository}의 ID 타입으로만 쓰인다. 직접 만들어 쓰는 코드는 없다.
 */
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class DividendEntitlementId implements Serializable {

    private Long fixture;
    private Long player;
    private Long member;
}
