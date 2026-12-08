package io.digisic.bank.test.junit.controls;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import java.util.Locale;

import javax.servlet.RequestDispatcher;
import javax.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.digisic.bank.service.SampleDataService;
import io.digisic.bank.util.Messages;

/**
 * KB-VM-01: the application still boots and serves login, dashboard, transfer, Swagger and the JWT API on
 * Spring Boot 2.7.18, and every page loads exactly one supported jQuery 3.x build.
 */
@SpringBootTest
@AutoConfigureMockMvc
class UpgradedApplicationFlowsTest {

	private static final Pattern JQUERY_CORE_SCRIPT = Pattern.compile("src=\"[^\"]*/js/vendor/jquery-(\\d+\\.\\d+\\.\\d+)(\\.min)?\\.js\"");
	private static final Pattern ACCOUNT_OPTION = Pattern.compile("<option value=\"(\\d+)\"");

	@Autowired
	@Qualifier("openApiLocaleFilter")
	private FilterRegistrationBean<?> openApiLocaleFilter;

	@Autowired
	private MockMvc mvc;

	@Autowired
	private Environment env;

	@Test
	void loginPageLoadsOnlyJquery371() throws Exception {
		String html = mvc.perform(get("/login")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

		assertThat(jqueryVersions(html)).containsExactly("3.7.1");
	}

	@Test
	void vulnerableJqueryBuildsAreNoLongerServed() throws Exception {
		mvc.perform(get("/js/vendor/jquery-3.7.1.min.js"))
				.andExpect(status().isOk())
				.andExpect(content().string(org.hamcrest.Matchers.startsWith("/*! jQuery v3.7.1")));
		mvc.perform(get("/js/vendor/jquery-ui-1.13.3.min.js")).andExpect(status().isOk());
		mvc.perform(get("/css/images/ui-icons_444444_256x240.png")).andExpect(status().isOk());
		mvc.perform(get("/js/vendor/jquery-1.12.4.js")).andExpect(status().isNotFound());
		mvc.perform(get("/js/vendor/jquery-2.1.4.min.js")).andExpect(status().isNotFound());
		mvc.perform(get("/js/vendor/jquery-1.11.3.min.js")).andExpect(status().isNotFound());
	}

	@Test
	void seededUserCanLogIn() throws Exception {
		mvc.perform(formLogin("/login").user(SampleDataService.SMPL_MALE_EMAIL).password(SampleDataService.SMPL_COMMON_PASSWORD))
				.andExpect(authenticated())
				.andExpect(redirectedUrl("/home"));
	}

	@Test
	@WithUserDetails("jsmith@demo.io")
	void dashboardRendersWithJquery371() throws Exception {
		String html = mvc.perform(get("/home")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

		assertThat(html).contains("Account Balance Summary");
		assertThat(jqueryVersions(html)).containsExactly("3.7.1");
	}

	@Test
	@WithUserDetails("jsmith@demo.io")
	void accountViewDoesNotLoadABundledLegacyJquery() throws Exception {
		String html = mvc.perform(get("/account/checking-view")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

		assertThat(jqueryVersions(html)).containsExactly("3.7.1");
		assertThat(html).contains("/js/lib/data-table/jquery.dataTables-1.13.11.min.js", "/js/lib/data-table/dataTables.bootstrap4-1.13.11.min.js").doesNotContain("datatables.min.js");
	}

	@Test
	@WithUserDetails("jsmith@demo.io")
	void transferBetweenAccountsSucceeds() throws Exception {
		String html = mvc.perform(get("/account/xfer-between")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		List<String> accounts = new ArrayList<>();
		Matcher m = ACCOUNT_OPTION.matcher(html);
		while (m.find()) {
			accounts.add(m.group(1));
		}
		assertThat(accounts).hasSizeGreaterThanOrEqualTo(2);

		mvc.perform(post("/account/xfer-between")
					.param("fromAccount", accounts.get(0))
					.param("toAccount", accounts.get(1))
					.param("amount", "1.00"))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrlPattern("*-view?selectSwitch=" + accounts.get(1)));
	}

	@Test
	void openApiDocsReplaceSpringfox() throws Exception {
		mvc.perform(get("/v3/api-docs/api"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.paths['/api/v1/auth']").exists());
		mvc.perform(get("/swagger-ui.html")).andExpect(status().is3xxRedirection());
		mvc.perform(get("/v3/api-docs.yaml/api")).andExpect(status().isOk());
	}

	@Test
	void openApiServerUrlIsNotTakenFromRequestHost() throws Exception {
		mvc.perform(get("/v3/api-docs/api").header("Host", "attacker.example"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.servers[0].url").value("/bank"));
	}

	@Test
	void jwtApiAuthenticationWorks() throws Exception {
		String body = mvc.perform(post("/api/v1/auth")
					.param("username", SampleDataService.SMPL_MALE_EMAIL)
					.param("password", SampleDataService.SMPL_COMMON_PASSWORD))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		String token = new ObjectMapper().readTree(body).path("authToken").asText();
		assertThat(token).isNotBlank();

		mvc.perform(get("/api/v1/user/profile").header("Authorization", "Bearer " + token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.emailAddress").value(SampleDataService.SMPL_MALE_EMAIL));
		mvc.perform(get("/api/v1/user/profile").header("Authorization", "Bearer " + token + "x"))
				.andExpect(status().isBadRequest());
	}

	@Test
	@WithUserDetails("jsmith@demo.io")
	void defaultErrorResponsesKeepTheMessage() throws Exception {
		mvc.perform(get("/error")
					.accept(MediaType.APPLICATION_JSON)
					.requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 400)
					.requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/bank/api/v1/atm/search")
					.requestAttr(RequestDispatcher.ERROR_MESSAGE, "Invalid zip code"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("Invalid zip code"));
	}

	@Test
	void openApiDocsArePinnedToOneLocale() throws Exception {
		assertThat(env.getProperty("springdoc.cache.disabled", Boolean.class, false)).isFalse();
		assertThat(openApiLocaleFilter.getUrlPatterns()).contains("/v3/api-docs/*", "/v3/api-docs.yaml/*");
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v3/api-docs/api");
		request.addHeader(HttpHeaders.ACCEPT_LANGUAGE, "fr-FR");
		request.addPreferredLocale(Locale.FRANCE);
		MockFilterChain chain = new MockFilterChain();
		openApiLocaleFilter.getFilter().doFilter(request, new MockHttpServletResponse(), chain);
		assertThat(chain.getRequest().getLocale()).isEqualTo(Locale.getDefault());
		assertThat(((HttpServletRequest) chain.getRequest()).getHeader(HttpHeaders.ACCEPT_LANGUAGE)).isNull();

		for (String locale : new String[] {"fr-FR", "de-DE", "x-kestrel-1"}) {
			mvc.perform(get("/v3/api-docs/api").header(HttpHeaders.ACCEPT_LANGUAGE, locale))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.info.version").value("v1"))
					.andExpect(jsonPath("$.components.securitySchemes.bearerToken").exists());
		}
	}

	@Test
	void apiRequestBodiesAreStillBeanValidated() throws Exception {
		String body = mvc.perform(post("/api/v1/auth")
					.param("username", SampleDataService.SMPL_MALE_EMAIL)
					.param("password", SampleDataService.SMPL_COMMON_PASSWORD))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		String token = new ObjectMapper().readTree(body).path("authToken").asText();

		String errors = mvc.perform(post("/api/v1/user/account")
					.header("Authorization", "Bearer " + token)
					.contentType(MediaType.APPLICATION_JSON)
					.content("{}"))
				.andExpect(status().isBadRequest())
				.andReturn().getResponse().getContentAsString();
		assertThat(errors).contains(Messages.ACCT_NAME_REQ);
	}

	private static List<String> jqueryVersions(String html) {
		List<String> versions = new ArrayList<>();
		Matcher m = JQUERY_CORE_SCRIPT.matcher(html);
		while (m.find()) {
			versions.add(m.group(1));
		}
		return versions;
	}
}
