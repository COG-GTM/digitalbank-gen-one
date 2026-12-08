package io.digisic.bank.test.junit.pii;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.fasterxml.jackson.databind.ObjectMapper;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.digisic.bank.model.CreditCardApplication;
import io.digisic.bank.model.UserProfile;
import io.digisic.bank.model.security.Role;
import io.digisic.bank.model.security.Users;
import io.digisic.bank.service.CreditCardService;
import io.digisic.bank.service.UserService;

/*
 * Kestrel Bank RACM-06 / KB-DP-03 (NIST SC-28, AU-3(3)): after a customer is created and
 * logs in (form and API), no SSN, password, password hash or token is written to any log,
 * and the profile API and credit application page only expose a masked SSN.
 */
@ExtendWith(SpringExtension.class)
@SpringBootTest(properties = {
		"logging.level.io.digisic.bank=DEBUG",
		"logging.level.org.springframework.security=DEBUG" })
public class PiiLogScrubbingTest {

	@Autowired
	private WebApplicationContext context;

	@Autowired
	private UserService userService;

	@SpyBean
	private CreditCardService ccService;

	private MockMvc mvc;

	private final Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
	private final Logger bankLogger = (Logger) LoggerFactory.getLogger("io.digisic.bank");
	private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
	private Level originalLevel;

	@BeforeEach
	public void setUp() {
		mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
		appender.start();
		root.addAppender(appender);
		originalLevel = bankLogger.getLevel();
		bankLogger.setLevel(Level.DEBUG);
	}

	@AfterEach
	public void tearDown() {
		root.detachAppender(appender);
		bankLogger.setLevel(originalLevel);
	}

	@Test
	public void createAndLoginNeverLogsSecretsAndOnlyExposesMaskedSsn() throws Exception {

		Random random = new Random();
		String ssnDigits = "9" + String.format("%08d", random.nextInt(100_000_000));
		String normalizedSsn = ssnDigits.substring(0, 3) + "-" + ssnDigits.substring(3, 5) + "-" + ssnDigits.substring(5);
		String maskedSsn = "***-**-" + ssnDigits.substring(5);
		String email = "kb.audit." + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
		String password = "Kb" + UUID.randomUUID().toString().replace("-", "").substring(0, 10) + "a1";

		// 1. Create customer (SSN supplied in full, without separators, to exercise normalisation)
		Users user = new Users(email, password);
		user.setUserProfile(profile(email, ssnDigits));
		userService.createUser(user, Role.ROLE_USER);
		userService.addRole(user, Role.ROLE_API);
		userService.addRole(user, Role.ROLE_ADMIN);

		Users stored = userService.findByUsername(email);
		String passwordHash = stored.getPassword();
		assertThat(stored.getUserProfile().getSsn()).isEqualTo(normalizedSsn);

		// 2. Web form login
		MockHttpSession session = (MockHttpSession) mvc.perform(formLogin("/login").user(email).password(password))
				.andExpect(redirectedUrl("/home"))
				.andReturn().getRequest().getSession();

		// 3. API login (JWT)
		String authJson = mvc.perform(post("/api/v1/auth").param("username", email).param("password", password))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		String token = new ObjectMapper().readTree(authJson).get("authToken").asText();
		assertThat(token).isNotBlank();

		// 4. Profile APIs expose only the masked SSN
		String currentProfile = mvc.perform(get("/api/v1/user/profile").header("Authorization", "Bearer " + token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.ssn").value(maskedSsn))
				.andReturn().getResponse().getContentAsString();
		assertThat(currentProfile).doesNotContain(normalizedSsn).doesNotContain(ssnDigits);

		String profileById = mvc.perform(get("/api/v1/user/" + stored.getId() + "/profile").header("Authorization", "Bearer " + token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.ssn").value(maskedSsn))
				.andReturn().getResponse().getContentAsString();
		assertThat(profileById).doesNotContain(normalizedSsn).doesNotContain(ssnDigits);

		// 5. Credit application page renders the masked SSN only
		String creditApp = mvc.perform(get("/credit/credit-app").session(session))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		assertThat(creditApp).contains(maskedSsn).doesNotContain(normalizedSsn).doesNotContain(ssnDigits);

		// 6. Submitting the form (which only carries the masked SSN, and a tampered email) still sends the
		//    customer's own full SSN, email and name to credit processing
		doReturn(true).when(ccService).submitCreditApplication(any(), any());
		mvc.perform(post("/credit/credit-app").session(session)
				.param("ssn", maskedSsn)
				.param("emailAddress", "someone.else@example.com")
				.param("firstName", "Forged")
				.param("employmentStatus", "Employed")
				.param("annualIncome", "50000"))
				.andExpect(status().is3xxRedirection());
		ArgumentCaptor<CreditCardApplication> submitted = ArgumentCaptor.forClass(CreditCardApplication.class);
		verify(ccService).submitCreditApplication(any(), submitted.capture());
		assertThat(submitted.getValue().getSsn()).isEqualTo(normalizedSsn);
		assertThat(submitted.getValue().getEmailAddress()).isEqualTo(email);
		assertThat(submitted.getValue().getFirstName()).isEqualTo("Kestrel");

		// 7. Log scrubbing: debug logging was active, yet nothing sensitive was written
		List<String> logLines = appender.list.stream()
				.flatMap(e -> Stream.concat(Stream.of(e.getFormattedMessage()),
						e.getArgumentArray() == null ? Stream.empty() : Stream.of(e.getArgumentArray()).map(String::valueOf)))
				.collect(Collectors.toList());

		assertThat(logLines).anyMatch(l -> l.contains("Normalize SSN"));
		assertThat(logLines).anyMatch(l -> l.contains("Load User by Username"));
		assertThat(logLines)
				.noneMatch(l -> l.contains(ssnDigits))
				.noneMatch(l -> l.contains(normalizedSsn))
				.noneMatch(l -> l.contains(password))
				.noneMatch(l -> l.contains(passwordHash))
				.noneMatch(l -> l.contains(token))
				.noneMatch(l -> l.contains("1 Audit Way"))
				.noneMatch(l -> l.contains("555-010-0100"));
	}

	@Test
	public void apiUserCannotUpdateAnotherCustomersProfileById() throws Exception {

		String suffix = UUID.randomUUID().toString().substring(0, 8);
		String password = "Kb" + UUID.randomUUID().toString().replace("-", "").substring(0, 10) + "a1";

		Users victim = new Users("kb.victim." + suffix + "@example.com", password);
		victim.setUserProfile(profile(victim.getUsername(), "8" + String.format("%08d", new Random().nextInt(100_000_000))));
		userService.createUser(victim, Role.ROLE_USER);

		Users caller = new Users("kb.caller." + suffix + "@example.com", password);
		caller.setUserProfile(profile(caller.getUsername(), "7" + String.format("%08d", new Random().nextInt(100_000_000))));
		userService.createUser(caller, Role.ROLE_USER);
		userService.addRole(caller, Role.ROLE_API);

		String authJson = mvc.perform(post("/api/v1/auth").param("username", caller.getUsername()).param("password", password))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		String token = new ObjectMapper().readTree(authJson).get("authToken").asText();

		String update = "{\"title\":\"Mr.\",\"firstName\":\"Forged\",\"lastName\":\"Customer\",\"gender\":\"M\","
				+ "\"homePhone\":\"555-010-0199\",\"address\":\"Forged Address\",\"locality\":\"Springfield\","
				+ "\"region\":\"IL\",\"postalCode\":\"62701\",\"country\":\"US\"}";

		Long victimId = userService.findByUsername(victim.getUsername()).getId();
		mvc.perform(put("/api/v1/user/" + victimId + "/profile")
				.header("Authorization", "Bearer " + token)
				.contentType("application/json")
				.content(update))
				.andExpect(status().isForbidden());

		UserProfile unchanged = userService.findByUsername(victim.getUsername()).getUserProfile();
		assertThat(unchanged.getFirstName()).isEqualTo("Kestrel");
		assertThat(unchanged.getAddress()).isEqualTo("1 Audit Way");
	}

	private static UserProfile profile(String email, String ssn) {
		UserProfile profile = new UserProfile();
		profile.setEmailAddress(email);
		profile.setFirstName("Kestrel");
		profile.setLastName("Customer");
		profile.setTitle("Ms.");
		profile.setGender("F");
		profile.setDob(new java.util.Date(0));
		profile.setSsn(ssn);
		profile.setAddress("1 Audit Way");
		profile.setLocality("Springfield");
		profile.setRegion("IL");
		profile.setPostalCode("62701");
		profile.setCountry("US");
		profile.setHomePhone("555-010-0100");
		return profile;
	}
}
