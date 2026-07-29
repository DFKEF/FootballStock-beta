package com.dfkef.footballstock;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@Disabled("2단계: Spring Context, JPA, MySQL 환경 구성 후 활성화")
class FootballstockApplicationTests {

	@Test
	void contextLoads() {
	}

}
