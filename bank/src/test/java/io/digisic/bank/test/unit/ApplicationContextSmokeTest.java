package io.digisic.bank.test.unit;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.security.web.FilterChainProxy;

import io.digisic.bank.repository.UserRepository;
import io.digisic.bank.service.SampleDataService;
import io.digisic.bank.service.UserService;

/**
 * Baseline CI gate: the full Spring application context starts and the
 * seeded reference data is present.
 */
@SpringBootTest
public class ApplicationContextSmokeTest {

	@Autowired
	private ApplicationContext context;

	@Autowired
	private UserRepository userRepository;

	@Test
	public void contextLoadsWithSecurityAndServices() {
		assertThat(context.getBean(FilterChainProxy.class).getFilterChains().size()).isGreaterThanOrEqualTo(2);
		assertThat(context.getBean(UserService.class)).isNotNull();
	}

	@Test
	public void sampleUserIsSeeded() {
		assertThat(userRepository.findByUsername(SampleDataService.SMPL_MALE_EMAIL)).isNotNull();
	}
}
