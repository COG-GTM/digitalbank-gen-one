package io.digisic.bank.config;

import java.security.KeyStore;

import javax.net.ssl.SSLContext;

import org.apache.http.client.HttpClient;
import org.apache.http.conn.ssl.NoopHostnameVerifier;
import org.apache.http.conn.ssl.SSLConnectionSocketFactory;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.ssl.SSLContextBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.servlet.server.ConfigurableServletWebServerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.util.ResourceUtils;
import org.springframework.web.client.RestTemplate;

@Configuration
public class RestClientCertificateConfig {
	
	private static final Logger LOG = LoggerFactory.getLogger(RestClientCertificateConfig.class);
	
	public static final String KEYSTORE_PASSWORD_ENV = "DIGITALBANK_KEYSTORE_PASSWORD";
	
	@Value("${server.ssl.key-store:${DIGITALBANK_KEYSTORE:classpath:keystore/digisic.p12}}")
	private String keystore;
	
	// No default: the keystore password must come from the environment (Kestrel Bank KB-DP-02)
	@Value("${" + KEYSTORE_PASSWORD_ENV + ":}")
	private String keystorePassword;
	
	@Value("${server.ssl.enabled:false}")
	private boolean sslEnabled;
	
	// Embedded server only: a WAR in an external Tomcat gets its HTTPS keystore from server.xml
	@Bean
	public WebServerFactoryCustomizer<ConfigurableServletWebServerFactory> requireKeystorePassword() {
		return factory -> {
			if (sslEnabled && keystorePassword.isEmpty()) {
				throw new IllegalStateException(KEYSTORE_PASSWORD_ENV + " is not set. HTTPS (server.ssl.enabled=true) requires the keystore "
						+ "password from the environment; no default is shipped. For local development run with the 'local' profile.");
			}
		};
	}
	
	@Bean
    public RestTemplate restTemplate(RestTemplateBuilder builder) throws Exception {

		SSLContext sslContext;
		
		if (keystorePassword.isEmpty()) {
			// Fail closed: an empty trust store refuses every HTTPS peer instead of falling back to the JVM's CAs
			LOG.warn(KEYSTORE_PASSWORD_ENV + " is not set; HTTPS calls to Digital Credit are refused (plain HTTP still works).");
			KeyStore noTrustedCertificates = KeyStore.getInstance(KeyStore.getDefaultType());
			noTrustedCertificates.load(null, null);
			sslContext = SSLContextBuilder.create().loadTrustMaterial(noTrustedCertificates, null).build();
		} else {
			char[] password = keystorePassword.toCharArray();
			sslContext = SSLContextBuilder
					.create()
					.loadKeyMaterial(ResourceUtils.getFile(keystore), password, password)
					.loadTrustMaterial(ResourceUtils.getFile(keystore), password)
					.build();
		}
        
        SSLConnectionSocketFactory csf = new SSLConnectionSocketFactory(sslContext, NoopHostnameVerifier.INSTANCE);

        HttpClient client = HttpClients.custom()
        		.setSSLSocketFactory(csf).build();

        return builder
                .requestFactory(() -> new HttpComponentsClientHttpRequestFactory(client))
                .build();
    }

}
