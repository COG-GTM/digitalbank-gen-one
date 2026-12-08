package io.digisic.bank.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.digisic.bank.config.MultiHttpSecurityConfig.FormLoginWebSecurityConfigurerAdapter;

/**
 * Kestrel Bank RACM-02 (MBA-4035) KB-IA-05: the remember-me signing key comes from
 * configuration or a secure random value, never a source-code constant.
 */
public class RememberMeKeyTest {

	@Test
	public void configuredKeyIsUsed() {
		assertEquals("configured-key-value", FormLoginWebSecurityConfigurerAdapter.resolveRememberMeKey("configured-key-value"));
	}

	@Test
	public void missingKeyFallsBackToSecureRandom() {
		String first = FormLoginWebSecurityConfigurerAdapter.resolveRememberMeKey("");
		String second = FormLoginWebSecurityConfigurerAdapter.resolveRememberMeKey(null);
		assertNotEquals(first, second);
		assertNotEquals("remeber-me", first);
		assertTrue(first.length() >= 43, "256-bit key");
	}
}
