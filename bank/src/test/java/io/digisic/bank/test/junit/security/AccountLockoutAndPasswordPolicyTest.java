package io.digisic.bank.test.junit.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.util.Date;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.web.WebAttributes;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import io.digisic.bank.model.UserProfile;
import io.digisic.bank.model.security.Role;
import io.digisic.bank.model.security.Users;
import io.digisic.bank.security.AuthenticationEventListener;
import io.digisic.bank.service.UserService;
import io.digisic.bank.util.Messages;

/*
 * Kestrel Bank RACM-04 (KB-IA-03 / KB-IA-02): account lockout after failed
 * logins and server-side password policy.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
		"io.digisic.security.lockout.max-attempts=5",
		"io.digisic.security.lockout.duration-minutes=15" })
public class AccountLockoutAndPasswordPolicyTest {

	private static final int MAX_ATTEMPTS = 5;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private UserService userService;

	@Autowired
	private AuthenticationEventListener authenticationEventListener;

	private String username;
	private String password;

	@BeforeEach
	public void createUser() {
		String id = UUID.randomUUID().toString().substring(0, 8);
		username = "lockout." + id + "@kestrel.test";
		password = randomStrongPassword();
		userService.createUser(newUser(username, password), Role.ROLE_API);
	}

	@Test
	public void fiveBadWebLoginsLockAccountAndCorrectPasswordIsThenRefused() throws Exception {

		for (int i = 0; i < MAX_ATTEMPTS - 1; i++) {
			badWebLogin(username);
		}
		assertTrue(reload().isAccountNonLocked(), "account must stay unlocked below the threshold");

		badWebLogin(username);

		Users locked = reload();
		assertFalse(locked.isAccountNonLocked());
		assertEquals(MAX_ATTEMPTS, locked.getFailedLoginAttempts());
		long minutes = (locked.getLockedUntil().getTime() - System.currentTimeMillis()) / 60000;
		assertTrue(minutes >= 14 && minutes <= 15, "lock should last 15 minutes, was " + minutes);

		MvcResult result = mockMvc.perform(formLogin("/login").user(username).password(password))
				.andExpect(unauthenticated())
				.andExpect(redirectedUrl("/login?error"))
				.andReturn();

		MockHttpSession session = (MockHttpSession) result.getRequest().getSession();
		assertTrue(session.getAttribute(WebAttributes.AUTHENTICATION_EXCEPTION) instanceof LockedException);

		mockMvc.perform(get("/login").param("error", "").session(session))
				.andExpect(status().isOk())
				.andExpect(model().attribute("errorMsg", Messages.USER_ACCOUNT_LOCKED))
				.andExpect(content().string(org.hamcrest.Matchers.containsString("This account is locked.")));
	}

	@Test
	public void fiveBadApiLoginsLockAccountAndCorrectPasswordIsThenRefused() throws Exception {

		mockMvc.perform(post("/api/v1/auth").param("username", username).param("password", password))
				.andExpect(status().isOk());

		for (int i = 0; i < MAX_ATTEMPTS; i++) {
			mockMvc.perform(post("/api/v1/auth").param("username", username).param("password", "Wrong-" + i))
					.andExpect(status().is4xxClientError());
		}
		Users locked = reload();
		assertFalse(locked.isAccountNonLocked());
		assertEquals(MAX_ATTEMPTS, locked.getFailedLoginAttempts());

		mockMvc.perform(post("/api/v1/auth").param("username", username).param("password", password))
				.andExpect(status().is4xxClientError());
	}

	@Test
	public void concurrentBadApiLoginsAreAllCounted() throws Exception {

		ExecutorService pool = Executors.newFixedThreadPool(MAX_ATTEMPTS);
		CountDownLatch start = new CountDownLatch(1);
		List<Future<Integer>> results = new ArrayList<>();
		try {
			for (int i = 0; i < MAX_ATTEMPTS; i++) {
				String wrong = "Wrong-" + i;
				results.add(pool.submit(() -> {
					start.await();
					return mockMvc.perform(post("/api/v1/auth").param("username", username).param("password", wrong))
							.andReturn().getResponse().getStatus();
				}));
			}
			start.countDown();
			for (Future<Integer> result : results) {
				assertEquals(400, result.get().intValue());
			}
		} finally {
			pool.shutdownNow();
		}

		Users locked = reload();
		assertEquals(MAX_ATTEMPTS, locked.getFailedLoginAttempts(), "no failed attempt may be lost under concurrency");
		assertFalse(locked.isAccountNonLocked());
	}

	@Test
	public void successRacingWithNewLockIsRefusedAndKeepsLock() throws Exception {

		for (int i = 0; i < MAX_ATTEMPTS; i++) {
			badWebLogin(username);
		}

		// Simulates a correct guess that passed the pre-authentication lock check just before the lock was saved
		assertThrows(LockedException.class, () -> authenticationEventListener.onSuccess(
				new AuthenticationSuccessEvent(new UsernamePasswordAuthenticationToken(username, null))));

		Users user = reload();
		assertFalse(user.isAccountNonLocked());
		assertEquals(MAX_ATTEMPTS, user.getFailedLoginAttempts());
		assertTrue(userService.passwordMatches(user, password), "stale password write must not be stored");
	}

	@Test
	public void adminPasswordResetRejectsWeakPasswordWith400() throws Exception {

		String admin = "admin." + UUID.randomUUID().toString().substring(0, 8) + "@kestrel.test";
		String adminPassword = randomStrongPassword();
		userService.createUser(newUser(admin, adminPassword), Role.ROLE_API);
		userService.addRole(userService.findByUsername(admin), Role.ROLE_ADMIN);

		String body = mockMvc.perform(post("/api/v1/auth").param("username", admin).param("password", adminPassword))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		String token = new ObjectMapper().readTree(body).get("authToken").asText();

		mockMvc.perform(put("/api/v1/user/{id}/password", reload().getId())
				.header("Authorization", "Bearer " + token)
				.param("newPassword", "Short1Aa"))
				.andExpect(status().isBadRequest())
				.andExpect(content().string(org.hamcrest.Matchers.containsString(Messages.USER_PASSWORD_FORMAT)));

		assertTrue(userService.passwordMatches(reload(), password));
	}

	@Test
	public void staleUserWriteCannotClearConcurrentLock() throws Exception {

		Users stale = reload();

		for (int i = 0; i < MAX_ATTEMPTS; i++) {
			badWebLogin(username);
		}

		assertThrows(ObjectOptimisticLockingFailureException.class,
				() -> userService.changePassword(stale, randomStrongPassword()));

		Users user = reload();
		assertFalse(user.isAccountNonLocked());
		assertEquals(MAX_ATTEMPTS, user.getFailedLoginAttempts());
	}

	@Test
	public void newUserCannotPresetFailedLoginCounter() {

		String other = "preset." + UUID.randomUUID().toString().substring(0, 8) + "@kestrel.test";
		Users user = newUser(other, randomStrongPassword());
		user.setFailedLoginAttempts(-100);
		userService.createUser(user, Role.ROLE_API);

		assertEquals(0, userService.findByUsername(other).getFailedLoginAttempts());
	}

	@Test
	public void successfulLoginResetsCounter() throws Exception {

		for (int i = 0; i < MAX_ATTEMPTS - 1; i++) {
			badWebLogin(username);
		}
		assertEquals(MAX_ATTEMPTS - 1, reload().getFailedLoginAttempts());

		mockMvc.perform(formLogin("/login").user(username).password(password))
				.andExpect(authenticated());
		assertEquals(0, reload().getFailedLoginAttempts());

		for (int i = 0; i < MAX_ATTEMPTS - 1; i++) {
			badWebLogin(username);
		}
		assertTrue(reload().isAccountNonLocked(), "counter must have restarted after the successful login");
	}

	@Test
	public void lockExpiresAfterDurationAndLoginResetsState() throws Exception {

		for (int i = 0; i < MAX_ATTEMPTS; i++) {
			badWebLogin(username);
		}
		Users user = reload();
		assertFalse(user.isAccountNonLocked());

		user.setLockedUntil(new Date(System.currentTimeMillis() - 1000));
		userService.save(user);

		mockMvc.perform(formLogin("/login").user(username).password(password))
				.andExpect(authenticated());

		Users after = reload();
		assertTrue(after.isAccountNonLocked());
		assertEquals(0, after.getFailedLoginAttempts());
		assertNull(after.getLockedUntil());
	}

	@Test
	public void adminUnlockRestoresAccess() throws Exception {

		for (int i = 0; i < MAX_ATTEMPTS; i++) {
			badWebLogin(username);
		}
		userService.unlockUser(reload(), true);

		assertEquals(0, reload().getFailedLoginAttempts());
		mockMvc.perform(formLogin("/login").user(username).password(password))
				.andExpect(authenticated());
	}

	@Test
	public void unknownUserGetsGenericErrorNotLockedMessage() throws Exception {

		String unknown = "nobody." + UUID.randomUUID().toString().substring(0, 8) + "@kestrel.test";
		MockHttpSession session = null;
		for (int i = 0; i < MAX_ATTEMPTS + 1; i++) {
			session = (MockHttpSession) badWebLogin(unknown).getRequest().getSession();
		}

		mockMvc.perform(get("/login").param("error", "").session(session))
				.andExpect(status().isOk())
				.andExpect(model().attributeDoesNotExist("errorMsg"))
				.andExpect(content().string(org.hamcrest.Matchers.containsString("Invalid credentials")));
	}

	@Test
	public void weakNewPasswordRejectedOnWebChangePassword() throws Exception {

		String before = reload().getPassword();

		for (String weak : new String[] { "Short1Aa", "alllowercase123", "ALLUPPERCASE123", "NoDigitsHereAtAll" }) {
			mockMvc.perform(post("/user/password").with(user(username).roles("USER"))
					.param("currentPassword", password).param("newPassword", weak))
					.andExpect(status().isOk())
					.andExpect(model().attribute("errorMsg", Messages.USER_PASSWORD_FORMAT));
		}
		assertEquals(before, reload().getPassword(), "weak password must not be stored");

		String strong = randomStrongPassword();
		mockMvc.perform(post("/user/password").with(user(username).roles("USER"))
				.param("currentPassword", password).param("newPassword", strong))
				.andExpect(model().attribute("successMsg", Messages.USER_PASSWORD_UPDATED));
		assertTrue(userService.passwordMatches(reload(), strong));
	}

	@Test
	public void weakPasswordRejectedOnSignupAndRegister() throws Exception {

		String email = "signup." + UUID.randomUUID().toString().substring(0, 8) + "@kestrel.test";

		mockMvc.perform(post("/signup").param("password", "Short1Aa").param("emailAddress", email)
				.param("ssn", randomSsn()))
				.andExpect(view().name("signup"))
				.andExpect(model().attribute("errorMsg", Messages.USER_PASSWORD_FORMAT));

		mockMvc.perform(post("/register").param("password", "Short1Aa").param("emailAddress", email)
				.param("ssn", randomSsn()).param("title", "Mr.").param("gender", "M")
				.param("firstName", "Test").param("lastName", "User").param("dob", "01/01/1980")
				.param("address", "1 Test St").param("locality", "Testville").param("region", "TX")
				.param("postalCode", "75001").param("country", "US").param("homePhone", "555-555-0100"))
				.andExpect(view().name("signup"))
				.andExpect(model().attribute("errorMsg", Messages.USER_PASSWORD_FORMAT));

		assertNull(userService.findByUsername(email), "user with weak password must not be registered");
	}

	private MvcResult badWebLogin(String user) throws Exception {
		return mockMvc.perform(formLogin("/login").user(user).password("Wrong-" + UUID.randomUUID()))
				.andExpect(unauthenticated())
				.andExpect(redirectedUrl("/login?error"))
				.andReturn();
	}

	private Users reload() {
		return userService.findByUsername(username);
	}

	private static String randomStrongPassword() {
		return "Kb" + UUID.randomUUID().toString().replace("-", "") + "9z";
	}

	private static String randomSsn() {
		ThreadLocalRandom r = ThreadLocalRandom.current();
		return String.format("9%02d-%02d-%04d", r.nextInt(100), r.nextInt(1, 100), r.nextInt(1, 10000));
	}

	private static Users newUser(String email, String rawPassword) {
		Users user = new Users(email, rawPassword);
		UserProfile profile = new UserProfile();
		profile.setEmailAddress(email);
		profile.setFirstName("Lockout");
		profile.setLastName("Tester");
		profile.setTitle("Mr.");
		profile.setGender("M");
		profile.setDob(new Date(0));
		profile.setSsn(randomSsn());
		profile.setAddress("1 Test Street");
		profile.setCountry("US");
		profile.setLocality("Testville");
		profile.setPostalCode("75001");
		profile.setRegion("TX");
		profile.setHomePhone("555-555-0100");
		user.setUserProfile(profile);
		return user;
	}
}
