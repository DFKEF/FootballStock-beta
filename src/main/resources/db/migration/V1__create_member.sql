-- 계정. 봇도 같은 테이블에 role=BOT으로 들어간다 (D9).
CREATE TABLE member (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    email         VARCHAR(255) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    nickname      VARCHAR(20)  NOT NULL,
    role          VARCHAR(20)  NOT NULL,
    profileImgURL VARCHAR(255),
    created_at    DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_member_email (email),
    UNIQUE KEY uk_member_nickname (nickname)
) ENGINE = InnoDB;

CREATE TABLE wallet
(
    memberId      BIGINT NOT NULL,
    balance       BIGINT NOT NULL,
    lockedBalance BIGINT NOT NULL,
    PRIMARY KEY (memberId),
    FOREIGN KEY (memberId) REFERENCES member (id)
);

CREATE TABLE player
(
    id               BIGINT       NOT NULL,
    name             VARCHAR(255) NOT NULL,
    team             VARCHAR(255) NOT NULL,
    position         VARCHAR(20)  NOT NULL,
    marketValueEurM  INT          NOT NULL,
    listingPrice     BIGINT       NOT NULL,
    totalShares      BIGINT       NOT NULL,
    es0BaselineMilli BIGINT       NOT NULL,
    dividendUnit     BIGINT       NOT NULL,
    botIntensity     VARCHAR(10)  NOT NULL,
    status           VARCHAR(20)  NOT NULL,
    listedAt         DATETIME(6) NOT NULL,
    PRIMARY KEY (id)
);

CREATE TABLE holding
(
    memberId       BIGINT NOT NULL,
    playerId       BIGINT NOT NULL,
    quantity       BIGINT NOT NULL,
    lockedQuantity BIGINT NOT NULL,
    version        BIGINT NOT NULL,
    PRIMARY KEY (memberId, playerId),
    FOREIGN KEY (memberId) REFERENCES member (id),
    FOREIGN KEY (playerId) REFERENCES player (id)
);

CREATE TABLE orders
(
    id                BIGINT      NOT NULL,
    memberId          BIGINT      NOT NULL,
    playerId          BIGINT      NOT NULL,
    side              VARCHAR(10) NOT NULL,
    price             BIGINT      NOT NULL,
    quantity          BIGINT      NOT NULL,
    feeRateSnapshotBp INT         NOT NULL,
    createdAt         DATETIME(6) NOT NULL,
    updatedAt         DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    FOREIGN KEY (memberId) REFERENCES member (id),
    FOREIGN KEY (playerId) REFERENCES player (id)
);
