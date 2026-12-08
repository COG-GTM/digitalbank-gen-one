package io.digisic.bank.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.servlet.server.ConfigurableServletWebServerFactory;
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
	@SuppressWarnings("unchecked")
	void embeddedHttpsWithoutKeystorePasswordFailsStartup() {
		noPassword.withPropertyValues("server.ssl.enabled=true").run(ctx -> {
			WebServerFactoryCustomizer<ConfigurableServletWebServerFactory> customizer = ctx.getBean(WebServerFactoryCustomizer.class);

			assertThatThrownBy(() -> customizer.customize(new TomcatServletWebServerFactory()))
					.isInstanceOf(IllegalStateException.class)
					.hasMessageContaining(RestClientCertificateConfig.KEYSTORE_PASSWORD_ENV);
		});
	}

	@Test
	@SuppressWarnings("unchecked")
	void embeddedPlainHttpWithoutKeystorePasswordStarts() {
		noPassword.withPropertyValues("server.ssl.enabled=false").run(ctx -> {
			WebServerFactoryCustomizer<ConfigurableServletWebServerFactory> customizer = ctx.getBean(WebServerFactoryCustomizer.class);

			customizer.customize(new TomcatServletWebServerFactory());
		});
	}

	@Test
	void digitalCreditOverHttpsWithoutKeystorePasswordFailsClosed() {
		noPassword.withPropertyValues("io.digisic.credit.enabled=true", "io.digisic.credit.protocol=https").run(ctx -> {
			assertThat(ctx).hasFailed();
			assertThat(ctx.getStartupFailure()).hasRootCauseInstanceOf(IllegalStateException.class);
			assertThat(ctx.getStartupFailure()).hasStackTraceContaining(RestClientCertificateConfig.KEYSTORE_PASSWORD_ENV);
		});
	}

	@Test
	void missingKeystorePasswordOnlyDisablesDigitalCreditMutualTls() {
		// e.g. a WAR in an external Tomcat whose own server.xml terminates HTTPS
		noPassword.withPropertyValues("server.ssl.enabled=true").run(ctx -> {
			assertThat(ctx).hasNotFailed();
			assertThat(ctx).hasSingleBean(RestTemplate.class);
		});
	}
}
