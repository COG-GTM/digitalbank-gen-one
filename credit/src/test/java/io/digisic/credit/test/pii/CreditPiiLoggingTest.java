package io.digisic.credit.test.pii;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.stream.Collectors;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.LoggerFactory;
import org.springframework.test.util.ReflectionTestUtils;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.digisic.credit.jms.CreditConsumer;
import io.digisic.credit.model.UserProfile;
import io.digisic.credit.model.security.Users;
import io.digisic.credit.repository.UserRepository;
import io.digisic.credit.service.CreditApplicationService;
import io.digisic.credit.service.UserSecurityService;
import io.digisic.credit.service.UserService;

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

	@Before
	public void setUp() {
		appender.start();
		logger.addAppender(appender);
		logger.setLevel(Level.DEBUG);
	}

	@After
	public void tearDown() {
		logger.detachAppender(appender);
	}

	@Test
	public void creditApplicationProcessingNeverLogsSsnHashOrContactDetails() throws Exception {

		CreditConsumer consumer = new CreditConsumer();
		ReflectionTestUtils.setField(consumer, "creditApplicationService", mock(CreditApplicationService.class));
		String application = "{\"ssn\":\"" + SSN + "\",\"address\":\"" + ADDRESS + "\",\"homePhone\":\"" + PHONE + "\"}";
		try {
			consumer.recieveCreditApplication(application, "kb-correlation-1");
		} catch (RuntimeException expected) {
			// the mocked service does not assign an application id
		}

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

		List<String> lines = appender.list.stream().map(ILoggingEvent::getFormattedMessage).collect(Collectors.toList());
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
