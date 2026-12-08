package io.digisic.bank.test.junit.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import javax.servlet.http.Cookie;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.test.web.servlet.MvcResult;

import io.digisic.bank.service.AccountService;
import io.digisic.bank.service.UserService;

/**
 * Kestrel Bank RACM-02 (MBA-4035): KB-IV-02 CSRF, KB-AC-04 admin/diagnostic surfaces,
 * KB-IA-05 remember-me and concurrent sessions.
 */
@SpringBootTest
@ContextConfiguration(initializers = SecurityControlsTest.RandomAdminPassword.class)
public class SecurityControlsTest {

	// Generated per run: the seeded admin has no published password
	private static final String ADMIN_PASSWORD = UUID.randomUUID().toString();

	static class RandomAdminPassword implements ApplicationContextInitializer<ConfigurableApplicationContext> {
		@Override
		public void initialize(ConfigurableApplicationContext context) {
			TestPropertyValues.of("io.digisic.admin.password=" + ADMIN_PASSWORD).applyTo(context);
		}
	}

	private static final String CUSTOMER = "jsmith@demo.io";
	private static final String SEED_PASSWORD = "Demo123!";

	@Autowired
	private WebApplicationContext context;

	private MockMvc mvc;

	// The form-login chain only serves HTTPS, as the browser reaches it on 8443
	@BeforeEach
	public void httpsMockMvc() {
		mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).defaultRequest(get("/").secure(true)).build();
	}

	@Autowired
	private UserService userService;

	@Autowired
	private AccountService accountService;

	// ---- KB-IV-02 CSRF ----

	@Test
	public void loginPostWithoutCsrfTokenIsForbidden() throws Exception {
		mvc.perform(post("/login").param("username", CUSTOMER).param("password", SEED_PASSWORD))
			.andExpect(status().isForbidden());
	}

	@Test
	public void loginPostWithCsrfTokenSucceeds() throws Exception {
		mvc.perform(post("/login").with(csrf()).param("username", CUSTOMER).param("password", SEED_PASSWORD))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/home"));
	}

	@Test
	public void transferPostWithoutCsrfTokenIsForbidden() throws Exception {
		Long acctId = accountService.getCheckingAccounts(userService.findByUsername(CUSTOMER)).get(0).getId();
		mvc.perform(post("/account/xfer-between").with(user(CUSTOMER).roles("USER", "API"))
				.param("fromAccount", acctId.toString()).param("toAccount", acctId.toString()).param("amount", "1.00"))
			.andExpect(status().isForbidden());
	}

	@Test
	public void transferPostWithCsrfTokenIsProcessed() throws Exception {
		Long acctId = accountService.getCheckingAccounts(userService.findByUsername(CUSTOMER)).get(0).getId();
		// Same from/to account: controller returns its validation error view, no money moves
		mvc.perform(post("/account/xfer-between").with(user(CUSTOMER).roles("USER", "API")).with(csrf())
				.param("fromAccount", acctId.toString()).param("toAccount", acctId.toString()).param("amount", "1.00"))
			.andExpect(status().isOk());
	}

	@Test
	public void formPostAfterSessionTimeoutRedirectsToLogin() throws Exception {
		Long acctId = accountService.getCheckingAccounts(userService.findByUsername(CUSTOMER)).get(0).getId();
		mvc.perform(post("/account/xfer-between")
				.with(request -> { request.setRequestedSessionId("timed-out"); request.setRequestedSessionIdValid(false); return request; })
				.param("fromAccount", acctId.toString()).param("toAccount", acctId.toString()).param("amount", "1.00"))
			.andExpect(redirectedUrl("/login"));
	}

	@Test
	public void ajaxPostAfterSessionTimeoutIsForbidden() throws Exception {
		mvc.perform(post("/account/xfer-between").header("X-Requested-With", "XMLHttpRequest")
				.with(request -> { request.setRequestedSessionId("timed-out"); request.setRequestedSessionIdValid(false); return request; }))
			.andExpect(status().isForbidden());
	}

	@Test
	public void logoutAfterSessionTimeoutRevokesRememberMe() throws Exception {
		Cookie rememberMe = rememberMeLogin();
		mvc.perform(post("/logout").cookie(rememberMe)
				.with(request -> { request.setRequestedSessionId("timed-out"); request.setRequestedSessionIdValid(false); return request; }))
			.andExpect(redirectedUrl("/login?logout"));
		mvc.perform(get("/home").cookie(rememberMe)).andExpect(redirectedUrlPattern("**/login"));
	}

	@Test
	public void passwordChangePostWithoutCsrfTokenIsForbidden() throws Exception {
		mvc.perform(post("/user/password").with(user(CUSTOMER).roles("USER", "API"))
				.param("currentPassword", SEED_PASSWORD).param("newPassword", "Attacker123!"))
			.andExpect(status().isForbidden());
	}

	@Test
	public void accountRenameAjaxWithoutCsrfHeaderIsForbidden() throws Exception {
		Long acctId = accountService.getCheckingAccounts(userService.findByUsername(CUSTOMER)).get(0).getId();
		mvc.perform(post("/account/update").with(user(CUSTOMER).roles("USER", "API"))
				.param("id", acctId.toString()).param("newName", "Forged Name"))
			.andExpect(status().isForbidden());
	}

	@Test
	public void accountRenameAjaxWithCsrfHeaderSucceeds() throws Exception {
		Long acctId = accountService.getCheckingAccounts(userService.findByUsername(CUSTOMER)).get(0).getId();
		String currentName = accountService.getAccountById(acctId).getName();
		mvc.perform(post("/account/update").with(user(CUSTOMER).roles("USER", "API")).with(csrf().asHeader())
				.param("id", acctId.toString()).param("newName", currentName))
			.andExpect(status().isOk());
	}

	@Test
	public void stateChangingActionsRejectGet() throws Exception {
		for (String uri : new String[] {"/user/create-data", "/user/delete-data", "/credit/credit-delete", "/obp/obp-delete"}) {
			mvc.perform(get(uri).with(user(CUSTOMER).roles("USER", "API"))).andExpect(status().isMethodNotAllowed());
		}
	}

	@Test
	public void logoutRequiresPostWithCsrfToken() throws Exception {
		mvc.perform(get("/logout").with(user(CUSTOMER).roles("USER", "API"))).andExpect(status().isNotFound());
		mvc.perform(post("/logout").with(user(CUSTOMER).roles("USER", "API"))).andExpect(status().isForbidden());
		mvc.perform(post("/logout").with(user(CUSTOMER).roles("USER", "API")).with(csrf()))
			.andExpect(redirectedUrl("/login?logout"));
	}

	@Test
	public void deleteDataWithoutCsrfTokenIsForbidden() throws Exception {
		mvc.perform(post("/user/delete-data").with(user(CUSTOMER).roles("USER", "API"))).andExpect(status().isForbidden());
	}

	@Test
	public void plaintextRequestsRedirectToHttps() throws Exception {
		mvc.perform(get("/login").secure(false)).andExpect(redirectedUrl("https://localhost/login"));
	}

	@Test
	public void apiChainStaysStatelessWithoutCsrf() throws Exception {
		mvc.perform(post("/api/v1/auth").param("username", CUSTOMER).param("password", SEED_PASSWORD))
			.andExpect(status().isOk());
	}

	@Test
	public void pagesExposeCsrfTokenForScripts() throws Exception {
		String html = mvc.perform(get("/login")).andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertTrue(html.contains("type=\"hidden\" name=\"_csrf\""), "login form carries the hidden _csrf field");
		assertTrue(html.contains("name=\"_csrf_header\""), "page exposes the CSRF header name for $.ajax");
	}

	// ---- KB-AC-04 admin / diagnostic surfaces ----

	@Test
	public void anonymousAdminSurfacesRedirectToLogin() throws Exception {
		for (String uri : new String[] {"/h2-console", "/h2-console/login.do", "/swagger-ui.html", "/v2/api-docs",
				"/swagger-resources", "/configuration/ui", "/manager/promotions"}) {
			mvc.perform(get(uri))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrlPattern("**/login"));
		}
	}

	@Test
	public void customerCannotReachAdminSurfaces() throws Exception {
		for (String uri : new String[] {"/h2-console", "/swagger-ui.html", "/swagger-ui.html/", "/v2/api-docs", "/v2/api-docs/",
				"/manager/promotions"}) {
			mvc.perform(get(uri).with(user(CUSTOMER).roles("USER", "API"))).andExpect(status().isForbidden());
		}
	}

	@Test
	public void adminCanReachSwagger() throws Exception {
		mvc.perform(get("/v2/api-docs").with(user("admin@demo.io").roles("ADMIN", "API")))
			.andExpect(status().isOk());
	}

	@Test
	public void adminH2ConsolePostIsNotBlockedByCsrf() throws Exception {
		int status = mvc.perform(post("/h2-console/login.do").with(user("admin@demo.io").roles("ADMIN")))
			.andReturn().getResponse().getStatus();
		assertNotEquals(403, status, "H2's native login form has no Spring CSRF token");
	}

	@Test
	public void frameOptionsRestoredToSameOrigin() throws Exception {
		mvc.perform(get("/login")).andExpect(header().string("X-Frame-Options", "SAMEORIGIN"));
	}

	// ---- KB-IA-05 remember-me and concurrent sessions ----

	private Cookie rememberMeLogin() throws Exception {
		return mvc.perform(post("/login").with(csrf())
				.param("username", "nsmith@demo.io").param("password", SEED_PASSWORD).param("remember-me", "on"))
			.andExpect(redirectedUrl("/home"))
			.andReturn().getResponse().getCookie("remember-me");
	}

	@Test
	public void rememberMeCookieIsARandomSecureToken() throws Exception {
		String username = "nsmith@demo.io";
		Cookie cookie = mvc.perform(post("/login").with(csrf())
				.param("username", username).param("password", SEED_PASSWORD).param("remember-me", "on"))
			.andExpect(redirectedUrl("/home"))
			.andReturn().getResponse().getCookie("remember-me");
		assertNotNull(cookie, "remember-me cookie issued");
		assertTrue(cookie.getSecure(), "remember-me cookie is never sent over plaintext HTTP");

		// series:token, both random; no username/expiry/signature that a static key could forge
		String[] parts = new String(Base64.getDecoder().decode(cookie.getValue()), StandardCharsets.UTF_8).split(":");
		assertEquals(2, parts.length);
		assertFalse(String.join(":", parts).contains(username));
	}

	@Test
	public void rememberMeTokenIsRevokedOnLogout() throws Exception {
		Cookie issued = mvc.perform(post("/login").with(csrf())
				.param("username", "nsmith@demo.io").param("password", SEED_PASSWORD).param("remember-me", "on"))
			.andReturn().getResponse().getCookie("remember-me");

		// Cookie alone signs the customer back in (and rotates the token)
		MvcResult autoLogin = mvc.perform(get("/home").cookie(issued)).andExpect(status().isOk()).andReturn();
		Cookie rotated = autoLogin.getResponse().getCookie("remember-me");
		assertNotNull(rotated, "token rotated on use");

		mvc.perform(post("/logout").with(csrf()).session((MockHttpSession) autoLogin.getRequest().getSession()).cookie(rotated))
			.andExpect(redirectedUrl("/login?logout"));

		mvc.perform(get("/home").cookie(rotated))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("**/login"));
	}

	@Test
	public void seededAdminHasNoPublishedPassword() throws Exception {
		mvc.perform(post("/login").with(csrf()).param("username", "admin@demo.io").param("password", SEED_PASSWORD))
			.andExpect(redirectedUrl("/login?error"));
	}

	@Test
	public void passwordChangeRevokesRememberMe() throws Exception {
		Cookie rememberMe = rememberMeLogin();
		userService.changePassword(userService.findByUsername("nsmith@demo.io"), SEED_PASSWORD);
		mvc.perform(get("/home").cookie(rememberMe)).andExpect(redirectedUrlPattern("**/login"));
	}

	@Test
	public void concurrentSessionsPerUserAreLimited() throws Exception {
		// application.properties: io.digisic.max.sessions=3 (admin@demo.io is not used by other tests).
		// A new sign-in expires the oldest session rather than locking the owner out.
		MockHttpSession oldest = (MockHttpSession) mvc.perform(post("/login").with(csrf()).param("username", "admin@demo.io").param("password", ADMIN_PASSWORD))
			.andExpect(redirectedUrl("/home"))
			.andReturn().getRequest().getSession();
		for (int i = 0; i < 3; i++) {
			mvc.perform(post("/login").with(csrf()).param("username", "admin@demo.io").param("password", ADMIN_PASSWORD))
				.andExpect(redirectedUrl("/home"));
		}
		mvc.perform(post("/account/update").with(csrf()).session(oldest).header("X-Requested-With", "XMLHttpRequest"))
			.andExpect(status().isUnauthorized());
		mvc.perform(get("/home").session(oldest)).andExpect(redirectedUrlPattern("**/login"));
	}
}
