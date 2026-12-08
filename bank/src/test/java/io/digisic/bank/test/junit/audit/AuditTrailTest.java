package io.digisic.bank.test.junit.audit;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Predicate;

import javax.persistence.EntityManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.repository.CrudRepository;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.RememberMeAuthenticationToken;
import org.springframework.security.authentication.event.InteractiveAuthenticationSuccessEvent;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.web.authentication.session.SessionAuthenticationException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.digisic.bank.audit.AuditController;
import io.digisic.bank.audit.AuditEvent;
import io.digisic.bank.audit.AuditTrailRepository;
import io.digisic.bank.audit.AuditEventType;
import io.digisic.bank.audit.AuditOutcome;
import io.digisic.bank.audit.AuditSecurityEventListener;
import io.digisic.bank.audit.AuditService;
import io.digisic.bank.model.Account;
import io.digisic.bank.model.AccountTransaction;
import io.digisic.bank.model.security.Users;
import io.digisic.bank.service.AccountService;
import io.digisic.bank.service.SampleDataService;
import io.digisic.bank.service.UserService;
import io.digisic.bank.util.Constants;

/*
 * Kestrel Bank control KB-AU-01: every security and financial event must be
 * written to the append-only audit trail with the right actor and outcome.
 */
@SpringBootTest
@AutoConfigureMockMvc
public class AuditTrailTest {

	private static final String ADMIN = "admin@demo.io";
	private static final String CUSTOMER = SampleDataService.SMPL_MALE_EMAIL;
	private static final String CO_OWNER = SampleDataService.SMPL_FEMALE_EMAIL;

	@Autowired
	private MockMvc mvc;

	@Autowired
	private AuditTrailRepository auditTrailRepository;

	@Autowired
	private UserService userService;

	@Autowired
	private AccountService accountService;

	@Autowired
	private EntityManager entityManager;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private AuditService auditService;

	@Autowired
	private AuditSecurityEventListener auditSecurityEventListener;

	private final ListAppender<ILoggingEvent> auditLog = new ListAppender<>();

	private String customerPassword;
	private String adminPassword;
	private String customerPasswordHash;
	private String adminPasswordHash;

	@BeforeEach
	void setUp() {
		customerPasswordHash = userService.findByUsername(CUSTOMER).getPassword();
		adminPasswordHash = userService.findByUsername(ADMIN).getPassword();
		customerPassword = randomPassword();
		adminPassword = randomPassword();
		userService.changePassword(userService.findByUsername(CUSTOMER), customerPassword);
		userService.changePassword(userService.findByUsername(ADMIN), adminPassword);
		auditLog.start();
		((Logger) LoggerFactory.getLogger("AUDIT")).addAppender(auditLog);
	}

	@AfterEach
	void tearDown() {
		((Logger) LoggerFactory.getLogger("AUDIT")).detachAppender(auditLog);
		restorePassword(CUSTOMER, customerPasswordHash);
		restorePassword(ADMIN, adminPasswordHash);
	}

	private void restorePassword(String username, String passwordHash) {
		Users user = userService.findByUsername(username);
		user.setPassword(passwordHash);
		userService.save(user);
	}

	@Test
	void failedLoginIsRecordedWithActorAndFailureOutcome() throws Exception {
		String wrongPassword = randomPassword();

		mvc.perform(post(Constants.URI_API_AUTH).param("username", CUSTOMER).param("password", wrongPassword))
				.andExpect(status().is4xxClientError());

		AuditEvent event = latest(AuditEventType.LOGIN_FAILURE, CUSTOMER);
		assertEquals(AuditOutcome.FAILURE, event.getOutcome());
		assertEquals(CUSTOMER, event.getTarget());
		assertTrue(event.getDetails().contains("reason=BadCredentialsException"));
		assertCommonFields(event);
		assertNoSecretsLogged(wrongPassword);
	}

	@Test
	void successfulApiLoginRecordsLoginAndTokenIssuedWithoutTheToken() throws Exception {
		String token = apiLogin(CUSTOMER, customerPassword);

		AuditEvent login = latest(AuditEventType.LOGIN_SUCCESS, CUSTOMER);
		assertEquals(AuditOutcome.SUCCESS, login.getOutcome());
		assertTrue(login.getDetails().contains("channel=API"));
		assertCommonFields(login);

		AuditEvent issued = latest(AuditEventType.API_TOKEN_ISSUED, CUSTOMER);
		assertEquals(AuditOutcome.SUCCESS, issued.getOutcome());
		assertEquals(CUSTOMER, issued.getTarget());
		assertFalse(String.valueOf(issued.getDetails()).contains(token));
		assertNoSecretsLogged(customerPassword, token);
	}

	@Test
	void webLoginAndLogoutAreRecorded() throws Exception {
		mvc.perform(formLogin(Constants.URI_LOGIN).user(CUSTOMER).password(customerPassword));

		AuditEvent login = latest(AuditEventType.LOGIN_SUCCESS, CUSTOMER);
		assertEquals(AuditOutcome.SUCCESS, login.getOutcome());
		assertTrue(login.getDetails().contains("channel=WEB"));

		mvc.perform(post(Constants.URI_LOGOUT).with(user(CUSTOMER).roles("USER")));

		AuditEvent logout = latest(AuditEventType.LOGOUT, CUSTOMER);
		assertEquals(AuditOutcome.SUCCESS, logout.getOutcome());
		assertNoSecretsLogged(customerPassword);
	}

	@Test
	void depositWithdrawalAndTransferAreRecordedWithAccountAndAmount() throws Exception {
		String token = apiLogin(CUSTOMER, customerPassword);
		List<Account> accounts = accountService.getAllAccounts(userService.findByUsername(CUSTOMER));
		Account from = accounts.get(0);
		Account to = accounts.get(1);
		String fromNumber = String.valueOf(from.getAccountNumber());

		mvc.perform(post(Constants.URI_API_ACCT_TRAN, from.getId()).header("Authorization", "Bearer " + token)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"amount\":25.00,\"transactionTypeCode\":\"DPT\",\"description\":\"Kestrel deposit\"}"))
				.andExpect(status().is2xxSuccessful());
		AuditEvent deposit = latest(AuditEventType.DEPOSIT, CUSTOMER);
		assertEquals(AuditOutcome.SUCCESS, deposit.getOutcome());
		assertEquals(fromNumber, deposit.getTarget());
		assertEquals(0, new BigDecimal("25.00").compareTo(deposit.getAmount()));

		mvc.perform(post(Constants.URI_API_ACCT_TRAN, from.getId()).header("Authorization", "Bearer " + token)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"amount\":10.00,\"transactionTypeCode\":\"WTH\",\"description\":\"Kestrel withdrawal\"}"))
				.andExpect(status().is2xxSuccessful());
		AuditEvent withdrawal = latest(AuditEventType.WITHDRAWAL, CUSTOMER);
		assertEquals(AuditOutcome.SUCCESS, withdrawal.getOutcome());
		assertEquals(fromNumber, withdrawal.getTarget());
		assertEquals(0, new BigDecimal("10.00").compareTo(withdrawal.getAmount()));

		long movementsBefore = auditTrailRepository.count();
		mvc.perform(post(Constants.URI_API_ACCT_XFER, from.getId()).header("Authorization", "Bearer " + token)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"toAccountId\":" + to.getId() + ",\"amount\":5.00}"))
				.andExpect(status().is2xxSuccessful());
		AuditEvent transfer = latest(AuditEventType.TRANSFER, CUSTOMER);
		assertEquals(AuditOutcome.SUCCESS, transfer.getOutcome());
		assertEquals(fromNumber, transfer.getTarget());
		assertEquals(0, new BigDecimal("5.00").compareTo(transfer.getAmount()));
		assertEquals("toAccount=" + to.getAccountNumber(), transfer.getDetails());
		assertEquals(movementsBefore + 1, auditTrailRepository.count(), "a transfer is one TRANSFER event");
		assertCommonFields(transfer);
	}

	@Test
	void failedMoneyMovementIsRecordedEvenThoughTheTransactionRollsBack() {
		Account missing = new Account();
		missing.setId(Long.MAX_VALUE);
		AccountTransaction transaction = new AccountTransaction();
		transaction.setAmount(new BigDecimal("42.00"));

		assertThrows(RuntimeException.class, () -> accountService.debitTransaction(missing, transaction));

		AuditEvent event = awaitLatest(AuditEventType.WITHDRAWAL, e -> ("accountId=" + Long.MAX_VALUE).equals(e.getTarget()));
		assertEquals(AuditOutcome.FAILURE, event.getOutcome());
		assertEquals("accountId=" + Long.MAX_VALUE, event.getTarget());
		assertEquals(0, new BigDecimal("42.00").compareTo(event.getAmount()));
	}

	@Test
	void moneyMovementRejectedByTheControllerIsRecordedAsFailure() throws Exception {
		String token = apiLogin(CUSTOMER, customerPassword);
		Account from = accountService.getAllAccounts(userService.findByUsername(CUSTOMER)).get(0);

		mvc.perform(post(Constants.URI_API_ACCT_TRAN, from.getId()).header("Authorization", "Bearer " + token)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"amount\":99999999.00,\"transactionTypeCode\":\"WTH\",\"description\":\"Kestrel over limit\"}"))
				.andExpect(status().is4xxClientError());
		AuditEvent withdrawal = latest(AuditEventType.WITHDRAWAL, CUSTOMER);
		assertEquals(AuditOutcome.FAILURE, withdrawal.getOutcome());
		assertEquals(String.valueOf(from.getAccountNumber()), withdrawal.getTarget());
		assertEquals("reason=OverLimit", withdrawal.getDetails());

		mvc.perform(post(Constants.URI_API_ACCT_XFER, from.getId()).header("Authorization", "Bearer " + token)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"toAccountId\":" + Long.MAX_VALUE + ",\"amount\":5.00}"))
				.andExpect(status().is4xxClientError());
		AuditEvent transfer = latest(AuditEventType.TRANSFER, CUSTOMER);
		assertEquals(AuditOutcome.FAILURE, transfer.getOutcome());
		assertEquals("toAccountId=" + Long.MAX_VALUE + " reason=AccountNotFound", transfer.getDetails());
	}

	@Test
	void successEventOfARolledBackTransactionBecomesAFailureEvent() {
		String target = "rollback-" + UUID.randomUUID();
		new TransactionTemplate(transactionManager).execute(status -> {
			auditService.record(AuditEventType.DEPOSIT, AuditOutcome.SUCCESS, target, new BigDecimal("7.00"), null);
			status.setRollbackOnly();
			return null;
		});

		AuditEvent event = awaitLatest(AuditEventType.DEPOSIT, e -> target.equals(e.getTarget()));
		assertEquals(AuditOutcome.FAILURE, event.getOutcome());
		assertEquals("rolledBack=true", event.getDetails());
	}

	@Test
	void webLoginRejectedBySessionLimitIsRecorded() throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest("POST", Constants.URI_LOGIN);
		request.addParameter("username", CUSTOMER);
		MockHttpServletResponse response = new MockHttpServletResponse();

		auditSecurityEventListener.onAuthenticationFailure(request, response,
				new SessionAuthenticationException("Maximum sessions exceeded"));

		assertEquals(Constants.URI_LOGIN_ERR, response.getRedirectedUrl());
		AuditEvent event = latest(AuditEventType.LOGIN_FAILURE, CUSTOMER);
		assertEquals(AuditOutcome.FAILURE, event.getOutcome());
		assertEquals("channel=WEB reason=SessionLimit", event.getDetails());

		mvc.perform(formLogin(Constants.URI_LOGIN).user(CUSTOMER).password(randomPassword()))
				.andExpect(redirectedUrl(Constants.URI_LOGIN_ERR));
		assertEquals("channel=WEB reason=BadCredentialsException",
				latest(AuditEventType.LOGIN_FAILURE, CUSTOMER).getDetails());
		mvc.perform(get(Constants.URI_LOGIN_ERR)).andExpect(status().isOk())
				.andExpect(content().string(containsString("alert-danger")));
	}

	@Test
	void rememberMeLoginRejectedBySessionLimitIsRecordedAgainstTheUser() throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", Constants.URI_HOME);
		request.setParameter("username", "someone-else@demo.io");
		MockHttpServletResponse response = new MockHttpServletResponse();
		RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
		try {
			auditSecurityEventListener.onInteractiveAuthenticationSuccess(new InteractiveAuthenticationSuccessEvent(
					new RememberMeAuthenticationToken("kestrel", CUSTOMER, AuthorityUtils.createAuthorityList("ROLE_USER")),
					getClass()));
			auditSecurityEventListener.onAuthenticationFailure(request, response,
					new SessionAuthenticationException("Maximum sessions exceeded"));
		} finally {
			RequestContextHolder.resetRequestAttributes();
		}

		assertEquals(401, response.getStatus());
		AuditEvent event = latest(AuditEventType.LOGIN_FAILURE, CUSTOMER);
		assertEquals("channel=WEB reason=SessionLimit", event.getDetails());
		assertEquals(CUSTOMER, event.getTarget());
	}

	@Test
	void outOfRangeAmountsAndUnicodeLineBreaksAreKeptSafe() {
		String target = "overflow-" + UUID.randomUUID();
		auditService.record(AuditEventType.DEPOSIT, AuditOutcome.FAILURE, "kestrel\u2028forged\u0085line", target,
				new BigDecimal("1E+30"), "reason=Test");

		AuditEvent event = awaitLatest(AuditEventType.DEPOSIT, e -> target.equals(e.getTarget()));
		assertNull(event.getAmount());
		assertEquals("amountOutOfRange=1E+30 reason=Test", event.getDetails());

		String roundingTarget = "overflow-" + UUID.randomUUID();
		auditService.record(AuditEventType.TRANSFER, AuditOutcome.FAILURE, roundingTarget,
				new BigDecimal("99999999999999999.995"), null);
		AuditEvent rounded = awaitLatest(AuditEventType.TRANSFER, e -> roundingTarget.equals(e.getTarget()));
		assertNull(rounded.getAmount());
		assertEquals("amountOutOfRange=99999999999999999.995", rounded.getDetails());
		assertTrue(auditLog.list.stream().map(ILoggingEvent::getFormattedMessage)
				.anyMatch(line -> line.contains(target) && line.contains("kestrel_forged_line")));
	}

	@Test
	void passwordChangeSuccessAndFailureAreRecorded() throws Exception {
		String token = apiLogin(CUSTOMER, customerPassword);
		String newPassword = randomPassword();

		mvc.perform(put(Constants.URI_API_USR_CHG_PASS).header("Authorization", "Bearer " + token)
				.contentType(MediaType.APPLICATION_JSON)
				.content(passwordBody(randomPassword(), newPassword)))
				.andExpect(status().is4xxClientError());
		AuditEvent failure = latest(AuditEventType.PASSWORD_CHANGE, CUSTOMER);
		assertEquals(AuditOutcome.FAILURE, failure.getOutcome());
		assertEquals("reason=CURRENT_PASSWORD_MISMATCH", failure.getDetails());

		mvc.perform(put(Constants.URI_API_USR_CHG_PASS).header("Authorization", "Bearer " + token)
				.contentType(MediaType.APPLICATION_JSON)
				.content(passwordBody(customerPassword, newPassword)))
				.andExpect(status().is2xxSuccessful());
		AuditEvent success = latest(AuditEventType.PASSWORD_CHANGE, CUSTOMER);
		assertEquals(AuditOutcome.SUCCESS, success.getOutcome());
		assertEquals(CUSTOMER, success.getTarget());
		assertNoSecretsLogged(customerPassword, newPassword, token);
	}

	@Test
	void adminRoleEnableAndLockChangesAreRecordedAgainstTheTargetUser() throws Exception {
		String token = apiLogin(ADMIN, adminPassword);
		Long targetId = userService.findByUsername(CO_OWNER).getId();

		mvc.perform(put(Constants.URI_API_USR_ROLE, targetId).param("role", "ADMIN")
				.header("Authorization", "Bearer " + token)).andExpect(status().is2xxSuccessful());
		assertAdminEvent(AuditEventType.ADMIN_ROLE_ADD, "role=ROLE_ADMIN");

		mvc.perform(delete(Constants.URI_API_USR_ROLE, targetId).param("role", "ADMIN")
				.header("Authorization", "Bearer " + token)).andExpect(status().is2xxSuccessful());
		assertAdminEvent(AuditEventType.ADMIN_ROLE_REMOVE, "role=ROLE_ADMIN");

		mvc.perform(put(Constants.URI_API_USR_ENABLE, targetId).param("enabled", "true")
				.header("Authorization", "Bearer " + token)).andExpect(status().is2xxSuccessful());
		assertAdminEvent(AuditEventType.ADMIN_ENABLE_CHANGE, "enabled=true");

		mvc.perform(put(Constants.URI_API_USR_UNLOCK, targetId).param("unlock", "true")
				.header("Authorization", "Bearer " + token)).andExpect(status().is2xxSuccessful());
		assertAdminEvent(AuditEventType.ADMIN_LOCK_CHANGE, "unlocked=true");
	}

	@Test
	void auditEndpointIsReadableByAdminsOnly() throws Exception {
		mvc.perform(post(Constants.URI_API_AUTH).param("username", CUSTOMER).param("password", randomPassword()));
		String customerToken = apiLogin(CUSTOMER, customerPassword);
		String adminToken = apiLogin(ADMIN, adminPassword);

		mvc.perform(get(AuditController.URI_API_AUDIT)).andExpect(status().is4xxClientError());
		mvc.perform(get(AuditController.URI_API_AUDIT).header("Authorization", "Bearer " + customerToken))
				.andExpect(status().isForbidden());
		mvc.perform(get(AuditController.URI_API_AUDIT).param("type", "LOGIN_FAILURE").param("actor", CUSTOMER)
				.header("Authorization", "Bearer " + adminToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].eventType", is("LOGIN_FAILURE")))
				.andExpect(jsonPath("$.content[*].outcome", everyItem(is("FAILURE"))))
				.andExpect(jsonPath("$.content[0].actor", is(CUSTOMER)));
	}

	@Test
	void auditTrailIsAppendOnly() {
		for (Method method : AuditTrailRepository.class.getMethods()) {
			String name = method.getName().toLowerCase();
			assertFalse(name.startsWith("delete") || name.startsWith("update") || name.startsWith("remove"),
					"audit repository must not expose " + method.getName());
		}
		assertFalse(CrudRepository.class.isAssignableFrom(AuditTrailRepository.class));
		assertTrue(Arrays.stream(AuditController.class.getDeclaredMethods())
				.noneMatch(m -> m.isAnnotationPresent(org.springframework.web.bind.annotation.PostMapping.class)
						|| m.isAnnotationPresent(org.springframework.web.bind.annotation.PutMapping.class)
						|| m.isAnnotationPresent(org.springframework.web.bind.annotation.DeleteMapping.class)));

		Long id = auditTrailRepository.findAll(PageRequest.of(0, 1)).getContent().get(0).getId();
		TransactionTemplate tx = new TransactionTemplate(transactionManager);
		assertThrows(RuntimeException.class,
				() -> tx.execute(status -> {
					entityManager.remove(entityManager.find(AuditEvent.class, id));
					entityManager.flush();
					return null;
				}));
		assertNotNull(tx.execute(status -> entityManager.find(AuditEvent.class, id)));
	}

	private void assertAdminEvent(AuditEventType type, String details) {
		AuditEvent event = latest(type, ADMIN);
		assertEquals(AuditOutcome.SUCCESS, event.getOutcome());
		assertEquals(CO_OWNER, event.getTarget());
		assertEquals(details, event.getDetails());
		assertNull(event.getAmount());
	}

	private void assertCommonFields(AuditEvent event) {
		assertNotNull(event.getEventTime());
		assertNotNull(event.getSourceIp());
		assertNotNull(event.getCorrelationId());
		assertTrue(auditLog.list.stream().anyMatch(log -> log.getFormattedMessage().contains("id=\"" + event.getId() + "\"")
				&& log.getFormattedMessage().contains("event=\"" + event.getEventType() + "\"")
				&& log.getFormattedMessage().contains("outcome=\"" + event.getOutcome() + "\"")
				&& log.getFormattedMessage().contains("actor=\"" + event.getActor() + "\"")),
				"AUDIT logger must emit a structured line for event " + event.getId());
	}

	private void assertNoSecretsLogged(String... secrets) {
		for (ILoggingEvent log : auditLog.list) {
			for (String secret : secrets) {
				assertFalse(log.getFormattedMessage().contains(secret), "AUDIT log leaked a secret");
			}
		}
	}

	private AuditEvent awaitLatest(AuditEventType type, Predicate<AuditEvent> match) {
		for (int attempt = 0; attempt < 50; attempt++) {
			List<AuditEvent> events = auditTrailRepository
					.findByEventType(type, PageRequest.of(0, 1, Sort.by(Sort.Direction.DESC, "id"))).getContent();
			if (!events.isEmpty() && match.test(events.get(0))) {
				return events.get(0);
			}
			LockSupport.parkNanos(100_000_000L);
		}
		throw new AssertionError("no matching " + type + " audit event was written");
	}

	@Test
	void apiLoginOnAnEncodedPathIsRecordedAsApiLogin() throws Exception {
		apiLogin(CUSTOMER, customerPassword);
		Long previous = latest(AuditEventType.LOGIN_SUCCESS, CUSTOMER).getId();

		mvc.perform(post(URI.create("/bank" + Constants.URI_API_AUTH.replace("auth", "%61uth"))).contextPath("/bank")
				.param("username", CUSTOMER).param("password", customerPassword)).andExpect(status().isOk());

		AuditEvent login = latest(AuditEventType.LOGIN_SUCCESS, CUSTOMER);
		assertTrue(login.getId() > previous);
		assertEquals("channel=API method=PASSWORD", login.getDetails());
	}

	private AuditEvent latest(AuditEventType type, String actor) {
		List<AuditEvent> events = auditTrailRepository.findByActorIgnoreCaseAndEventType(actor, type,
				PageRequest.of(0, 1, Sort.by(Sort.Direction.DESC, "id"))).getContent();
		assertFalse(events.isEmpty(), "no " + type + " audit event for " + actor);
		return events.get(0);
	}

	private String apiLogin(String username, String password) throws Exception {
		String body = mvc.perform(post(Constants.URI_API_AUTH).param("username", username).param("password", password))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return objectMapper.readTree(body).get("authToken").asText();
	}

	private String passwordBody(String current, String next) throws Exception {
		return objectMapper.createObjectNode().put("currentPasword", current).put("newPassword", next).toString();
	}

	private static String randomPassword() {
		return "Kb" + UUID.randomUUID().toString().replace("-", "").substring(0, 12) + "Z9";
	}
}
