package io.digisic.bank.test.junit.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import javax.servlet.http.Cookie;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Kestrel Bank RACM KB-IV-02: the CSRF token must not be bound to the server session, so a
 * remember-me customer can still submit a form left open past server.servlet.session.timeout.
 *
 * Runs in its own application context: spring-security-test's csrf() post-processor swaps the
 * CsrfFilter's repository for a session-backed test double in any context it is used in.
 */
@SpringBootTest(properties = "io.digisic.remember-me.validity-seconds=86401")
@AutoConfigureMockMvc
public class CsrfTokenPersistenceTest {

	@Autowired
	private MockMvc mvc;

	@Test
	public void csrfTokenIsNotTiedToServerSession() throws Exception {
		// No session: simulates a form left open past the session timeout
		mvc.perform(post("/login").cookie(new Cookie("XSRF-TOKEN", "idle-form-token"))
				.param("_csrf", "idle-form-token").param("username", "jsmith@demo.io").param("password", "Demo123!"))
			.andExpect(redirectedUrl("/home"));
	}

	@Test
	public void mismatchedCookieTokenIsForbidden() throws Exception {
		mvc.perform(post("/login").cookie(new Cookie("XSRF-TOKEN", "idle-form-token"))
				.param("_csrf", "forged-token").param("username", "jsmith@demo.io").param("password", "Demo123!"))
			.andExpect(status().isForbidden());
	}
}
