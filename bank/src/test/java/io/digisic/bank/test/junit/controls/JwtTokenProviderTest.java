package io.digisic.bank.test.junit.controls;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Date;

import org.junit.jupiter.api.Test;

import io.digisic.bank.exception.RestInvalidArguementException;
import io.digisic.bank.security.JwtTokenProvider;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

/**
 * KB-VM-01: API tokens keep working after the jjwt 0.9.1 -> 0.11.x upgrade and forged tokens are rejected.
 */
class JwtTokenProviderTest {

	private final JwtTokenProvider provider = new JwtTokenProvider();

	@Test
	void issuedTokenRoundTrips() {
		String token = provider.createToken("jsmith@demo.io", Collections.emptyList());

		assertThat(provider.validateToken(token)).isTrue();
		assertThat(provider.getUsername(token)).isEqualTo("jsmith@demo.io");
	}

	@Test
	void tamperedTokenIsRejected() {
		String token = provider.createToken("jsmith@demo.io", Collections.emptyList());
		String tampered = token.substring(0, token.length() - 2) + (token.endsWith("AA") ? "BB" : "AA");

		assertThatThrownBy(() -> provider.validateToken(tampered)).isInstanceOf(RestInvalidArguementException.class);
	}

	@Test
	void tokenSignedWithAnotherKeyIsRejected() {
		String forged = Jwts.builder()
				.subject("admin@demo.io")
				.expiration(new Date(System.currentTimeMillis() + 60_000))
				.signWith(Keys.hmacShaKeyFor("an-attacker-controlled-256-bit-key!!".getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256)
				.compact();

		assertThatThrownBy(() -> provider.validateToken(forged)).isInstanceOf(RestInvalidArguementException.class);
	}

	@Test
	void unsignedTokenIsRejected() {
		String unsigned = Jwts.builder().subject("admin@demo.io").compact();

		assertThatThrownBy(() -> provider.validateToken(unsigned)).isInstanceOf(RestInvalidArguementException.class);
	}
}
