package io.digisic.credit.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Date;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import javax.servlet.RequestDispatcher;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.digisic.credit.config.SecurityConfig;
import io.digisic.credit.model.UserProfile;
import io.digisic.credit.model.security.Role;
import io.digisic.credit.model.security.Users;
import io.digisic.credit.service.UserService;

@SpringBootTest
@AutoConfigureMockMvc
class DigitalCreditApplicationTests {

	@Autowired
	private MockMvc mvc;

	@Autowired
	private UserService userService;

	@Test
	void contextLoads() {
	}

	@Test
	void springdocReplacesSpringfox() throws Exception {
		mvc.perform(get("/v3/api-docs/api").header(HttpHeaders.ACCEPT_LANGUAGE, "fr-FR"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.info.version").value("v1"))
				.andExpect(jsonPath("$.components.securitySchemes.bearerToken").exists());
		mvc.perform(get("/v2/api-docs")).andExpect(status().isForbidden());
		assertThat(SecurityConfig.encoder().matches("x", SecurityConfig.encoder().encode("x"))).isTrue();
	}

	@Test
	void jwtIssuedAtLoginAuthenticatesApiCalls() throws Exception {
		String email = "kestrel.api." + UUID.randomUUID() + "@demo.io";
		String password = UUID.randomUUID().toString();
		UserProfile profile = new UserProfile();
		profile.setEmailAddress(email);
		profile.setFirstName("Kestrel");
		profile.setLastName("Tester");
		profile.setTitle("Mr.");
		profile.setGender("M");
		profile.setDob(new Date(0));
		ThreadLocalRandom random = ThreadLocalRandom.current();
		profile.setSsn(String.format(Locale.ROOT, "9%02d-%02d-%04d", random.nextInt(100), random.nextInt(1, 100), random.nextInt(1, 10000)));
		profile.setAddress("1 Kestrel Way");
		profile.setCountry("United States");
		profile.setLocality("Internet City");
		profile.setPostalCode("94302");
		profile.setRegion("CA");
		profile.setHomePhone("123-456-7890");
		profile.setMobilePhone("123-456-7890");
		profile.setWorkPhone("123-456-7890");
		Users user = new Users(email, password);
		user.setUserProfile(profile);
		userService.createUser(user, Role.ROLE_API);

		String body = mvc.perform(post("/api/v1/auth").param("username", email).param("password", password))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		String token = new ObjectMapper().readTree(body).path("authToken").asText();

		mvc.perform(get("/api/v1/user/role").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[*].authority").value(org.hamcrest.Matchers.hasItem(Role.ROLE_API)));
		mvc.perform(get("/api/v1/user/role")).andExpect(status().is4xxClientError());
	}

	@Test
	@WithMockUser(roles = "API")
	void defaultErrorResponsesKeepTheMessage() throws Exception {
		mvc.perform(get("/error")
					.accept(MediaType.APPLICATION_JSON)
					.requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 404)
					.requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/credit/api/v1/user/42")
					.requestAttr(RequestDispatcher.ERROR_MESSAGE, "User not found"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.message").value("User not found"));
	}

}
