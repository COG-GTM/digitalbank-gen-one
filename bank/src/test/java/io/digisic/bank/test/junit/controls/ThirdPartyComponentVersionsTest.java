package io.digisic.bank.test.junit.controls;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.catalina.util.ServerInfo;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootVersion;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.SpringVersion;
import org.springframework.security.core.SpringSecurityCoreVersion;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import io.digisic.bank.config.MultiHttpSecurityConfig;
import io.restassured.filter.log.LogDetail;
import io.restassured.internal.print.ResponsePrinter;
import io.restassured.response.ResponseBody;
import io.restassured.response.ResponseOptions;

/**
 * KB-VM-01 (NIST 800-53 RA-5 / SI-2): the runtime must not ship end-of-life framework components.
 */
class ThirdPartyComponentVersionsTest {

	@Test
	void springBootIsTheSupported2xLine() {
		assertThat(SpringBootVersion.getVersion()).isEqualTo("2.7.18");
	}

	@Test
	void springFrameworkAndSecurityArePatched() {
		assertThat(SpringVersion.getVersion()).startsWith("5.3.");
		assertThat(SpringSecurityCoreVersion.getVersion()).startsWith("5.8.");
	}

	@Test
	void serenityRestAssuredReporterIsBinaryCompatible() throws Exception {
		assertThat(ResponsePrinter.class.getMethod("print", ResponseOptions.class, ResponseBody.class,
				PrintStream.class, LogDetail.class, boolean.class)).isNotNull();
	}

	@Test
	void passwordsLongerThan72BytesAreNotTruncated() {
		BCryptPasswordEncoder encoder = MultiHttpSecurityConfig.encoder();
		String prefix = "Kestrel1".repeat(9);
		String hash = encoder.encode(prefix);
		assertThat(encoder.matches(prefix, hash)).isTrue();
		assertThat(encoder.matches(prefix + "x", hash)).isFalse();
		assertThatThrownBy(() -> encoder.encode(prefix + "x")).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void embeddedTomcatIsPatched() {
		String[] parts = ServerInfo.getServerNumber().split("\\.");
		assertThat(Integer.parseInt(parts[0])).isEqualTo(9);
		assertThat(Integer.parseInt(parts[2])).isGreaterThanOrEqualTo(123);
	}

	@Test
	void jjwtUsesThe012SplitArtifactApi() throws ClassNotFoundException {
		assertThat(Class.forName("io.jsonwebtoken.Jwts$SIG")).isNotNull();
		assertThat(Class.forName("io.jsonwebtoken.impl.DefaultJwtParserBuilder")).isNotNull();
	}

	@Test
	void templateEngineAndJsonLibrariesArePatched() {
		assertThat(org.thymeleaf.Thymeleaf.getVersion()).startsWith("3.1.");
		assertThat(com.fasterxml.jackson.databind.cfg.PackageVersion.VERSION.toString()).startsWith("2.18.");
	}

	@Test
	void endOfLifeAndUnresolvableLibrariesAreGone() {
		assertThatThrownBy(() -> Class.forName("springfox.documentation.spring.web.plugins.Docket"))
				.isInstanceOf(ClassNotFoundException.class);
		assertThatThrownBy(() -> Class.forName("com.ca.codesv.engine.junit5.VirtualServerResolver"))
				.isInstanceOf(ClassNotFoundException.class);
	}

	@Test
	void exactlyOneJqueryCoreBuildIsShippedAndItIs371() throws Exception {
		Pattern banner = Pattern.compile("(?:/\\*! jQuery|jQuery JavaScript Library) v(\\d+\\.\\d+\\.\\d+)");
		Map<String, String> found = new TreeMap<>();
		for (Resource js : new PathMatchingResourcePatternResolver().getResources("classpath*:/static/**/*.js")) {
			Matcher m = banner.matcher(new String(js.getInputStream().readAllBytes(), StandardCharsets.ISO_8859_1));
			if (m.find()) {
				found.put(js.getFilename(), m.group(1));
			}
		}
		assertThat(found).containsExactly(org.assertj.core.api.Assertions.entry("jquery-3.7.1.min.js", "3.7.1"));
	}
}
