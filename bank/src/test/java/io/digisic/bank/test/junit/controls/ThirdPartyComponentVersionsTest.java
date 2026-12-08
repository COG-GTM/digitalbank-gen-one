package io.digisic.bank.test.junit.controls;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.apache.catalina.util.ServerInfo;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootVersion;
import org.springframework.core.SpringVersion;
import org.springframework.security.core.SpringSecurityCoreVersion;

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
}
