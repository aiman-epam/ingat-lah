package com.aiman.ingat_lah;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/** Boots the full context against a real Postgres, so Flyway V1 must match the entities (ddl-auto=validate). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class IngatLahApplicationTests {

	@Test
	void contextLoads() {
	}

}
