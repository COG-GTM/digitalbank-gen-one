package io.digisic.bank.test.unit;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.isEmptyOrNullString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.digisic.bank.service.SampleDataService;
import io.digisic.bank.util.Constants;

/**
 * Security smoke tests for the stateless REST API (JWT) filter chain.
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
public class ApiSecuritySmokeTest {

	@Autowired
	private MockMvc mvc;

	@Test
	public void healthCheckIsPublic() throws Exception {
		mvc.perform(get(Constants.URI_API_HEALTHCHECK)).andExpect(status().isOk());
	}

	@Test
	public void anonymousApiCallIsDenied() throws Exception {
		mvc.perform(get(Constants.URI_API_USR_PROF_CURR)).andExpect(status().isForbidden());
	}

	@Test
	public void invalidTokenIsDenied() throws Exception {
		mvc.perform(get(Constants.URI_API_USR_PROF_CURR)
				.header(HttpHeaders.AUTHORIZATION, Constants.API_TOKEN_BEGIN + "invalid"))
			.andExpect(status().is4xxClientError());
	}

	@Test
	public void seededUserGetsTokenAndCanCallApi() throws Exception {
		String body = mvc.perform(post(Constants.URI_API_AUTH)
				.param("username", SampleDataService.SMPL_MALE_EMAIL)
				.param("password", SampleDataService.SMPL_COMMON_PASSWORD))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.authToken", not(isEmptyOrNullString())))
			.andReturn().getResponse().getContentAsString();

		String token = new ObjectMapper().readTree(body).get("authToken").asText();

		mvc.perform(get(Constants.URI_API_USR_PROF_CURR)
				.header(HttpHeaders.AUTHORIZATION, Constants.API_TOKEN_BEGIN + token))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.emailAddress").value(SampleDataService.SMPL_MALE_EMAIL));
	}
}
