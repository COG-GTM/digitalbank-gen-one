package io.digisic.bank.test.junit.security;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Kestrel Bank RACM KB-AC-04: a relocated H2 console (spring.h2.console.path) stays ADMIN-only.
 */
@SpringBootTest(properties = "spring.h2.console.path=/kb-db-console")
@AutoConfigureMockMvc
public class CustomH2ConsolePathTest {

	@Autowired
	private MockMvc mvc;

	@Test
	public void anonymousIsRedirectedToLogin() throws Exception {
		mvc.perform(get("/kb-db-console/login.do"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("**/login"));
	}

	@Test
	public void customerIsForbidden() throws Exception {
		mvc.perform(get("/kb-db-console").with(user("jsmith@demo.io").roles("USER", "API")))
			.andExpect(status().isForbidden());
	}
}
