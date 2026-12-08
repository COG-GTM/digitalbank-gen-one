package io.digisic.credit.test.pii;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.util.ReflectionTestUtils;

import com.fasterxml.jackson.databind.ObjectMapper;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import io.digisic.credit.controller.UserController;
import io.digisic.credit.jms.CreditConsumer;
import io.digisic.credit.model.ApplicationNumberSeq;
import io.digisic.credit.model.CreditApplication;
import io.digisic.credit.model.UserProfile;
import io.digisic.credit.model.security.Users;
import io.digisic.credit.repository.UserRepository;
import io.digisic.credit.service.CreditApplicationService;
import io.digisic.credit.service.UserSecurityService;
import io.digisic.credit.service.UserService;
import io.digisic.credit.util.Constants;

/*
 * Kestrel Bank RACM-06 / KB-DP-03: the credit service never writes SSNs, password hashes
 * or contact details to its logs while receiving and processing credit applications.
 */
public class CreditPiiLoggingTest {

	private static final String SSN_DIGITS = "900124039";
	private static final String SSN = "900-12-4039";
	private static final String HASH = "$2a$10$abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123";
	private static final String ADDRESS = "1 Audit Way";
	private static final String PHONE = "555-010-0100";

	private final Logger logger = (Logger) LoggerFactory.getLogger("io.digisic.credit");
	private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
	private Level originalLevel;

	@Before
	public void setUp() {
		appender.start();
		logger.addAppender(appender);
		originalLevel = logger.getLevel();
		logger.setLevel(Level.DEBUG);
	}

	@After
	public void tearDown() {
		logger.detachAppender(appender);
		logger.setLevel(originalLevel);
	}

	@Test
	public void creditApplicationProcessingNeverLogsSsnHashOrContactDetails() throws Exception {

		CreditApplicationService service = mock(CreditApplicationService.class);
		doAnswer(invocation -> {
			CreditApplication app = invocation.getArgument(0);
			ApplicationNumberSeq number = new ApplicationNumberSeq();
			ReflectionTestUtils.setField(number, "id", 4039L);
			ReflectionTestUtils.setField(app, "applicationNumber", number);
			app.setId(1L);
			app.setApplicationStatus("Approved");
			app.setApplicationStatusDetails("Approved");
			return null;
		}).when(service).submitCreditApplication(any(CreditApplication.class));
		CreditConsumer consumer = new CreditConsumer();
		ReflectionTestUtils.setField(consumer, "creditApplicationService", service);
		String application = "{\"ssn\":\"" + SSN + "\",\"address\":\"" + ADDRESS + "\",\"homePhone\":\"" + PHONE + "\"}";

		String response = consumer.recieveCreditApplication(application, "kb-correlation-1");

		ArgumentCaptor<CreditApplication> submitted = ArgumentCaptor.forClass(CreditApplication.class);
		verify(service).submitCreditApplication(submitted.capture());
		assertThat(submitted.getValue().getSsn()).isEqualTo(SSN);
		assertThat(submitted.getValue().getCorrelationId()).isEqualTo("kb-correlation-1");
		assertThat(response).contains("Approved").doesNotContain(SSN);

		assertThat(new UserService().normalizeSSNFormat(SSN_DIGITS)).isEqualTo(SSN);

		Users user = new Users();
		user.setId(7L);
		user.setUsername("kestrel.customer@example.com");
		user.setPassword(HASH);
		user.setUserProfile(profile());
		UserRepository repository = mock(UserRepository.class);
		when(repository.findByUsername(user.getUsername())).thenReturn(user);
		UserSecurityService security = new UserSecurityService();
		ReflectionTestUtils.setField(security, "userRepository", repository);
		security.loadUserByUsername(user.getUsername());

		List<String> lines = appender.list.stream()
				.map(e -> e.getFormattedMessage() + (e.getThrowableProxy() == null ? "" : " " + ThrowableProxyUtil.asString(e.getThrowableProxy())))
				.collect(Collectors.toList());
		assertThat(lines).anyMatch(l -> l.contains("New Credit Application"));
		assertThat(lines).anyMatch(l -> l.contains("Normalize SSN"));
		assertThat(lines).anyMatch(l -> l.contains("Load User by Username"));
		assertThat(lines)
				.noneMatch(l -> l.contains(SSN))
				.noneMatch(l -> l.contains(SSN_DIGITS))
				.noneMatch(l -> l.contains(HASH))
				.noneMatch(l -> l.contains(ADDRESS))
				.noneMatch(l -> l.contains(PHONE));
	}

	@Test
	public void rejectedApplicationNeverPrintsApplicationText() throws Exception {

		CreditConsumer consumer = new CreditConsumer();
		ReflectionTestUtils.setField(consumer, "creditApplicationService", mock(CreditApplicationService.class));
		String malformed = "{\"ssn\":\"" + SSN + "\",\"address\":\"" + ADDRESS + "\",\"homePhone\":" + PHONE + "}";

		PrintStream originalErr = System.err;
		ByteArrayOutputStream err = new ByteArrayOutputStream();
		System.setErr(new PrintStream(err, true, "UTF-8"));
		String response;
		try {
			response = consumer.recieveCreditApplication(malformed, "kb-correlation-2");
		} finally {
			System.setErr(originalErr);
		}

		List<String> lines = appender.list.stream()
				.map(e -> e.getFormattedMessage() + (e.getThrowableProxy() == null ? "" : " " + ThrowableProxyUtil.asString(e.getThrowableProxy())))
				.collect(Collectors.toList());
		assertThat(response).contains("ERROR");
		assertThat(lines).anyMatch(l -> l.contains("Unable to parse application"));
		assertThat(lines).noneMatch(l -> l.contains(SSN)).noneMatch(l -> l.contains(ADDRESS));
		assertThat(err.toString("UTF-8")).doesNotContain(SSN).doesNotContain(ADDRESS);
	}

	@Test
	public void profileJsonMasksSsnAndUpdateByIdIsAdminOnly() throws Exception {

		UserProfile profile = profile();

		String json = new ObjectMapper().writeValueAsString(profile);

		assertThat(json).contains("***-**-4039").doesNotContain(SSN);
		assertThat(profile.getSsn()).isEqualTo(SSN);
		Method updateById = Arrays.stream(UserController.class.getMethods())
				.filter(m -> m.getName().equals("updateUserProfile") && m.getParameterCount() == 2)
				.findFirst().orElseThrow(AssertionError::new);
		PreAuthorize rule = updateById.getAnnotation(PreAuthorize.class);
		assertThat(rule).isNotNull();
		assertThat(rule.value()).isEqualTo(Constants.HAS_ROLE_ADMIN);
	}

	@Test
	public void toStringMasksSsnAndOmitsPasswordAndContactDetails() {

		Users user = new Users();
		user.setPassword(HASH);
		user.setUserProfile(profile());

		String text = user.toString();

		assertThat(text).contains("***-**-4039");
		assertThat(text).doesNotContain(SSN).doesNotContain(HASH).doesNotContain("Password")
				.doesNotContain(ADDRESS).doesNotContain(PHONE).doesNotContain("DOB");
	}

	private static UserProfile profile() {
		UserProfile profile = new UserProfile();
		profile.setSsn(SSN);
		profile.setDob(new java.util.Date(0));
		profile.setAddress(ADDRESS);
		profile.setHomePhone(PHONE);
		profile.setMobilePhone(PHONE);
		profile.setWorkPhone(PHONE);
		profile.setPostalCode("62701");
		return profile;
	}
}
