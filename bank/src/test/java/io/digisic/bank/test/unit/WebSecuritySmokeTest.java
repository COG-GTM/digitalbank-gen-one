package io.digisic.bank.test.unit;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import io.digisic.bank.service.SampleDataService;
import io.digisic.bank.util.Constants;

/**
 * Security smoke tests for the browser (form login) filter chain.
 */
@SpringBootTest
@AutoConfigureMockMvc
public class WebSecuritySmokeTest {

	@Autowired
	private MockMvc mvc;

	@Test
	public void anonymousUserIsRedirectedToLogin() throws Exception {
		mvc.perform(get(Constants.URI_HOME))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("**" + Constants.URI_LOGIN))
			.andExpect(unauthenticated());
	}

	@Test
	public void loginPageIsPublic() throws Exception {
		mvc.perform(get(Constants.URI_LOGIN)).andExpect(status().isOk());
	}

	@Test
	public void seededUserCanLogIn() throws Exception {
		mvc.perform(formLogin(Constants.URI_LOGIN)
				.user(SampleDataService.SMPL_MALE_EMAIL)
				.password(SampleDataService.SMPL_COMMON_PASSWORD))
			.andExpect(redirectedUrl(Constants.URI_HOME))
			.andExpect(authenticated().withUsername(SampleDataService.SMPL_MALE_EMAIL));
	}

	@Test
	public void wrongPasswordIsRejected() throws Exception {
		mvc.perform(formLogin(Constants.URI_LOGIN)
				.user(SampleDataService.SMPL_MALE_EMAIL)
				.password("not-the-password"))
			.andExpect(redirectedUrl(Constants.URI_LOGIN_ERR))
			.andExpect(unauthenticated());
	}
}
