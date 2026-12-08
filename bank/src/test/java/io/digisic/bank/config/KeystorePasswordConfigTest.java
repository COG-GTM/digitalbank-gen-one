package io.digisic.bank.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;
import java.util.UUID;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLServerSocket;

import org.apache.http.ssl.SSLContextBuilder;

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
import org.springframework.web.client.ResourceAccessException;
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
	void missingKeystorePasswordRefusesDigitalCreditHttpsWithoutBlockingStartup() throws Exception {
		// e.g. a WAR in an external Tomcat whose own server.xml terminates HTTPS
		// Throwaway self-signed server certificate generated at test time (random password, never stored)
		Path serverKeystore = Files.createTempFile("kestrel-credit", ".p12");
		Files.delete(serverKeystore);
		char[] serverPassword = UUID.randomUUID().toString().toCharArray();
		Process keytool = new ProcessBuilder(Paths.get(System.getProperty("java.home"), "bin", "keytool").toString(),
				"-genkeypair", "-alias", "credit", "-keyalg", "RSA", "-dname", "CN=localhost", "-validity", "1",
				"-storetype", "PKCS12", "-keystore", serverKeystore.toString(),
				"-storepass", new String(serverPassword), "-keypass", new String(serverPassword)).inheritIO().start();
		assertThat(keytool.waitFor()).isZero();
		SSLContext serverContext = SSLContextBuilder.create().loadKeyMaterial(serverKeystore.toFile(), serverPassword, serverPassword).build();
		Files.delete(serverKeystore);

		try (SSLServerSocket server = (SSLServerSocket) serverContext.getServerSocketFactory().createServerSocket(0)) {
			int port = server.getLocalPort();
			Thread acceptor = new Thread(() -> {
				try (Socket peer = server.accept()) {
					peer.getInputStream().read();
				} catch (Exception ignored) {
				}
			});
			acceptor.setDaemon(true);
			acceptor.start();

			noPassword.withPropertyValues("server.ssl.enabled=true").run(ctx -> {
				assertThat(ctx).hasNotFailed();
				RestTemplate restTemplate = ctx.getBean(RestTemplate.class);

				// Refused by the empty trust store itself; a JVM-default-CA fallback would fail with "PKIX path building failed" instead
				assertThatThrownBy(() -> restTemplate.getForObject("https://localhost:" + port + "/credit", String.class))
						.isInstanceOf(ResourceAccessException.class)
						.hasCauseInstanceOf(SSLException.class)
						.hasStackTraceContaining("the trustAnchors parameter must be non-empty");
			});
		}
	}
}
