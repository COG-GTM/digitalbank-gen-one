package io.digisic.bank.test.junit.security;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;

import io.digisic.bank.DigitalBankApplication;

/**
 * Kestrel Bank RACM-02 (MBA-4035) KB-AC-04: an H2 console moved off /h2-console would miss the ADMIN rule,
 * so the application refuses to start.
 */
public class H2ConsolePathGuardTest {

	@Test
	public void relocatedH2ConsoleFailsStartup() {
		SpringApplicationBuilder app = new SpringApplicationBuilder(DigitalBankApplication.class)
			.properties("spring.h2.console.enabled=true", "spring.h2.console.path=/kb-db-console", "server.port=0");

		Throwable cause = assertThrows(Exception.class, app::run);
		while (cause.getCause() != null)
			cause = cause.getCause();
		assertTrue(cause.getMessage().contains("spring.h2.console.path must be /h2-console"), cause.getMessage());
	}
}
