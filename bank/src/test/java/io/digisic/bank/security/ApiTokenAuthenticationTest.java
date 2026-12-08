package io.digisic.bank.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.SecureRandom;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.web.servlet.MockMvc;

import com.jayway.jsonpath.JsonPath;

import io.digisic.bank.service.SampleDataService;
import io.digisic.bank.util.Constants;

/*
 * Kestrel Bank RACM-03: end-to-end API authentication through the real security filter chain.
 */
@ExtendWith(SpringExtension.class)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@ContextConfiguration(initializers = ApiTokenAuthenticationTest.RandomJwtSecret.class)
class ApiTokenAuthenticationTest {

	static class RandomJwtSecret implements ApplicationContextInitializer<ConfigurableApplicationContext> {
		@Override
		public void initialize(ConfigurableApplicationContext ctx) {
			byte[] b = new byte[48];
			new SecureRandom().nextBytes(b);
			TestPropertyValues.of(Constants.API_JWT_SECRET + "=" + Base64.getEncoder().encodeToString(b)).applyTo(ctx);
		}
	}

	@Autowired
	private MockMvc mvc;

	@Test
	void seededUserObtainsUsableToken() throws Exception {
		String body = mvc.perform(post("/api/v1/auth")
					.param("username", SampleDataService.SMPL_MALE_EMAIL)
					.param("password", SampleDataService.SMPL_COMMON_PASSWORD))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.authToken").isNotEmpty())
				.andReturn().getResponse().getContentAsString();
		String token = JsonPath.read(body, "$.authToken");

		mvc.perform(get(Constants.URI_API_USR_ROLE_CURR).header(Constants.API_AUTH_HEADER, Constants.API_TOKEN_BEGIN + token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[*].authority").isNotEmpty());
	}

	@Test
	void tokenForgedWithLegacyHardCodedKeyIsRejected() throws Exception {
		String forged = LegacyJwtKey.forgeToken(SampleDataService.SMPL_MALE_EMAIL, "ROLE_ADMIN", "ROLE_API");

		mvc.perform(get(Constants.URI_API_USR_ROLE_CURR).header(Constants.API_AUTH_HEADER, Constants.API_TOKEN_BEGIN + forged))
				.andExpect(status().isBadRequest());
	}

	@Test
	void requestWithoutTokenIsNotAuthorised() throws Exception {
		mvc.perform(get(Constants.URI_API_USR_ROLE_CURR))
				.andExpect(status().is4xxClientError());
	}
}
