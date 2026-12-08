package io.digisic.bank.test.junit.pii;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.test.util.ReflectionTestUtils;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.digisic.bank.config.data.SampleData;
import io.digisic.bank.model.UserProfile;
import io.digisic.bank.model.security.Users;
import io.digisic.bank.service.SampleDataService;
import io.digisic.bank.service.UserService;

/*
 * Kestrel Bank RACM-06 / KB-DP-03: seed data loader must not log credentials.
 */
public class SampleDataLoggingTest {

	private final Logger logger = (Logger) LoggerFactory.getLogger(SampleData.class);
	private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
	private Level originalLevel;

	@BeforeEach
	public void attachAppender() {
		appender.start();
		logger.addAppender(appender);
		originalLevel = logger.getLevel();
		logger.setLevel(Level.DEBUG);
	}

	@AfterEach
	public void detachAppender() {
		logger.detachAppender(appender);
		logger.setLevel(originalLevel);
	}

	@Test
	public void sampleDataDoesNotLogSeedPassword() throws Exception {
		UserService userService = mock(UserService.class);
		SampleDataService sampleDataService = mock(SampleDataService.class);
		when(userService.checkEmailAdressExists(anyString())).thenReturn(false);
		when(sampleDataService.createSampleMaleUser()).thenReturn(seedUser("Seed"));
		when(sampleDataService.createSampleFemaleUser()).thenReturn(seedUser("Seed"));

		SampleData sampleData = new SampleData();
		ReflectionTestUtils.setField(sampleData, "userService", userService);
		ReflectionTestUtils.setField(sampleData, "sampleDataService", sampleDataService);

		sampleData.run();

		assertThat(appender.list).isNotEmpty();
		assertThat(appender.list)
			.extracting(ILoggingEvent::getFormattedMessage)
			.noneMatch(m -> m.contains(SampleDataService.SMPL_COMMON_PASSWORD))
			.noneMatch(m -> m.toLowerCase().contains("password"));
	}

	private static Users seedUser(String firstName) {
		Users user = new Users();
		UserProfile profile = new UserProfile();
		profile.setFirstName(firstName);
		user.setUserProfile(profile);
		return user;
	}
}
