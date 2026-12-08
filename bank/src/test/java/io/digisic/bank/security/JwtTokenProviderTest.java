package io.digisic.bank.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.MapPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.digisic.bank.exception.RestInvalidArguementException;
import io.digisic.bank.model.security.Role;
import io.digisic.bank.service.UserSecurityService;
import io.digisic.bank.util.Constants;

/*
 * Kestrel Bank RACM-03 (KB-IA-06 / KB-DP-02): API token signing key management.
 */
class JwtTokenProviderTest {

	private static final String USER = "jsmith@demo.io";

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
			.withInitializer(ctx -> ctx.getBeanFactory()
					.registerSingleton("userSecurityService", Mockito.mock(UserSecurityService.class)))
			.withUserConfiguration(JwtTokenProvider.class);

	// io.digisic.bank.jwt.secret absent; blank DIGITALBANK_JWT_SECRET shadows any value inherited from the build environment
	private final ApplicationContextRunner noConfiguredSecret = runner.withPropertyValues("DIGITALBANK_JWT_SECRET=");

	private ListAppender<ILoggingEvent> logs;

	@BeforeEach
	void captureLogs() {
		logs = new ListAppender<>();
		logs.start();
		((Logger) LoggerFactory.getLogger(JwtTokenProvider.class)).addAppender(logs);
	}

	@AfterEach
	void releaseLogs() {
		((Logger) LoggerFactory.getLogger(JwtTokenProvider.class)).detachAppender(logs);
	}

	private static String randomSecret(int bytes) {
		byte[] b = new byte[bytes];
		new SecureRandom().nextBytes(b);
		return Base64.getEncoder().encodeToString(b);
	}

	private static List<Role> apiRole() {
		return Collections.singletonList(new Role(Role.ROLE_API));
	}

	@Test
	void tokenRoundTripWorksWithConfiguredKey() {
		runner.withPropertyValues(Constants.API_JWT_SECRET + "=" + randomSecret(48)).run(ctx -> {
			JwtTokenProvider provider = ctx.getBean(JwtTokenProvider.class);
			String token = provider.createToken(USER, apiRole());
			assertTrue(provider.validateToken(token));
			assertEquals(USER, provider.getUsername(token));
		});
	}

	@Test
	void configuredKeyIsReadFromDigitalbankJwtSecretEnvironmentVariable() {
		String secret = randomSecret(48);
		runner.withPropertyValues("DIGITALBANK_JWT_SECRET=" + secret).run(ctx -> {
			JwtTokenProvider provider = ctx.getBean(JwtTokenProvider.class);
			assertThat((byte[]) ReflectionTestUtils.getField(provider, "signingKey"))
					.isEqualTo(secret.getBytes(StandardCharsets.UTF_8));
		});
	}

	@Test
	void tokenForgedWithLegacyHardCodedKeyIsRejectedWithConfiguredKey() throws Exception {
		String forged = LegacyJwtKey.forgeToken(USER, "ROLE_ADMIN", "ROLE_API");
		runner.withPropertyValues(Constants.API_JWT_SECRET + "=" + randomSecret(48)).run(ctx -> {
			JwtTokenProvider provider = ctx.getBean(JwtTokenProvider.class);
			assertThrows(RestInvalidArguementException.class, () -> provider.validateToken(forged));
		});
	}

	@Test
	void tokenForgedWithLegacyHardCodedKeyIsRejectedWithGeneratedKey() throws Exception {
		String forged = LegacyJwtKey.forgeToken(USER, "ROLE_ADMIN", "ROLE_API");
		noConfiguredSecret.run(ctx -> {
			JwtTokenProvider provider = ctx.getBean(JwtTokenProvider.class);
			assertThrows(RestInvalidArguementException.class, () -> provider.validateToken(forged));
		});
	}

	@Test
	void tokenSignedByAnotherKeyIsRejected() {
		String[] foreign = new String[1];
		runner.withPropertyValues(Constants.API_JWT_SECRET + "=" + randomSecret(48))
				.run(ctx -> foreign[0] = ctx.getBean(JwtTokenProvider.class).createToken(USER, apiRole()));
		runner.withPropertyValues(Constants.API_JWT_SECRET + "=" + randomSecret(48)).run(ctx -> {
			JwtTokenProvider provider = ctx.getBean(JwtTokenProvider.class);
			assertThrows(RestInvalidArguementException.class, () -> provider.validateToken(foreign[0]));
		});
	}

	@Test
	void shortKeyFailsStartup() {
		runner.withPropertyValues(Constants.API_JWT_SECRET + "=" + String.join("", Collections.nCopies(JwtTokenProvider.MIN_KEY_BYTES - 1, "k"))).run(ctx -> {
			assertThat(ctx).hasFailed();
			assertThat(ctx.getStartupFailure()).hasRootCauseInstanceOf(IllegalStateException.class);
			assertThat(ctx.getStartupFailure()).hasStackTraceContaining("at least 256 bits");
		});
	}

	@Test
	void legacyKeyConfiguredExplicitlyFailsStartup() throws Exception {
		String legacy = new String(LegacyJwtKey.fromGitHistory(), StandardCharsets.UTF_8);
		runner.withPropertyValues(Constants.API_JWT_SECRET + "=" + legacy).run(ctx -> {
			assertThat(ctx).hasFailed();
			assertThat(ctx.getStartupFailure()).hasStackTraceContaining("revoked legacy key");
		});
	}

	@Test
	void whitespaceOnlyKeyFailsStartup() {
		runner.withInitializer(ctx -> ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("blank-key",
				Collections.<String, Object>singletonMap(Constants.API_JWT_SECRET, String.join("", Collections.nCopies(JwtTokenProvider.MIN_KEY_BYTES, " "))))))
			.run(ctx -> {
				assertThat(ctx).hasFailed();
				assertThat(ctx.getStartupFailure()).hasStackTraceContaining("must be at least 256 bits");
			});
	}

	@Test
	void legacyKeyWithTrailingNewlineOrAsBase64FailsStartup() throws Exception {
		byte[] legacy = LegacyJwtKey.fromGitHistory();
		for (String variant : new String[] { new String(legacy, StandardCharsets.UTF_8) + "\n", Base64.getEncoder().encodeToString(legacy) }) {
			runner.withInitializer(ctx -> ctx.getEnvironment().getPropertySources().addFirst(
					new MapPropertySource("reformatted-legacy-key", Collections.<String, Object>singletonMap(Constants.API_JWT_SECRET, variant))))
				.run(ctx -> {
					assertThat(ctx).hasFailed();
					assertThat(ctx.getStartupFailure()).hasStackTraceContaining("revoked legacy key");
				});
		}
	}

	@Test
	void missingKeyGeneratesRandom256BitKeyAndWarnsWithoutLoggingIt() {
		byte[][] keys = new byte[2][];
		noConfiguredSecret.run(ctx -> keys[0] = (byte[]) ReflectionTestUtils.getField(ctx.getBean(JwtTokenProvider.class), "signingKey"));
		noConfiguredSecret.run(ctx -> {
			JwtTokenProvider provider = ctx.getBean(JwtTokenProvider.class);
			keys[1] = (byte[]) ReflectionTestUtils.getField(provider, "signingKey");
			String token = provider.createToken(USER, apiRole());
			assertEquals(USER, provider.getUsername(token));
		});

		assertThat(keys[0]).hasSize(32);
		assertThat(keys[1]).hasSize(32);
		assertThat(keys[0]).isNotEqualTo(keys[1]);

		assertThat(logs.list).filteredOn(e -> e.getLevel() == Level.WARN).hasSize(2);
		for (ILoggingEvent e : logs.list) {
			for (byte[] key : keys) {
				assertThat(e.getFormattedMessage())
						.doesNotContain(Base64.getEncoder().encodeToString(key))
						.doesNotContain(new String(key, StandardCharsets.ISO_8859_1));
			}
		}
	}
}
