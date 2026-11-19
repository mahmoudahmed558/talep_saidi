package com.elsaidi.TalebSaidi;

import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
class TalebSaidiApplicationTests {

	private static Postgres18TestServer postgres;

	@BeforeAll
	static void startPostgres() {
		if (Postgres18TestServer.isAvailable()) {
			postgres = Postgres18TestServer.start();
		}
	}

	@AfterAll
	static void stopPostgres() {
		if (postgres != null) {
			postgres.close();
		}
	}

	@DynamicPropertySource
	static void configureProperties(DynamicPropertyRegistry registry) {
		if (postgres != null) {
			registry.add("spring.datasource.url", postgres::getJdbcUrl);
			registry.add("spring.datasource.username", postgres::getUsername);
			registry.add("spring.datasource.password", postgres::getPassword);
		}
	}

	@Test
	void contextLoads() {
	}

}
