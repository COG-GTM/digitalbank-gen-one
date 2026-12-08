package io.digisic.bank.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.web.client.RestTemplate;

/*
 * Kestrel Bank RACM-03 / KB-DP-02: the keystore password has no committed default.
 */
class KeystorePasswordConfigTest {

	@Configuration
	static class Builder {
		@Bean
		RestTemplateBuilder restTemplateBuilder() {
			return new RestTemplateBuilder();
		}
	}

	// Blank DIGITALBANK_KEYSTORE_PASSWORD shadows any value inherited from the build environment
	private final ApplicationContextRunner noPassword = new ApplicationContextRunner()
			.withUserConfiguration(Builder.class, RestClientCertificateConfig.class)
			.withPropertyValues(RestClientCertificateConfig.KEYSTORE_PASSWORD_ENV + "=");

	@Test
	void applicationPropertiesShipsNoKeystorePasswordDefault() throws Exception {
		Properties props = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"));

		assertThat(props.getProperty("server.ssl.key-store-password")).isEqualTo("${DIGITALBANK_KEYSTORE_PASSWORD}");
	}

	@Test
	void localProfileDisablesTls() throws Exception {
		Properties props = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application-local.properties"));

		assertThat(props.getProperty("server.ssl.enabled")).isEqualTo("false");
	}

	@Test
	void httpsWithoutKeystorePasswordFailsStartup() {
		noPassword.withPropertyValues("server.ssl.enabled=true").run(ctx -> {
			assertThat(ctx).hasFailed();
			assertThat(ctx.getStartupFailure()).hasRootCauseInstanceOf(IllegalStateException.class);
			assertThat(ctx.getStartupFailure().getCause()).hasMessageContaining(RestClientCertificateConfig.KEYSTORE_PASSWORD_ENV);
		});
	}

	@Test
	void plainHttpWithoutKeystorePasswordStarts() {
		noPassword.withPropertyValues("server.ssl.enabled=false").run(ctx -> {
			assertThat(ctx).hasNotFailed();
			assertThat(ctx).hasSingleBean(RestTemplate.class);
		});
	}
}
