package io.digisic.credit.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import io.digisic.credit.config.SecurityConfig;

@SpringBootTest
@AutoConfigureMockMvc
class DigitalCreditApplicationTests {

	@Autowired
	private MockMvc mvc;

	@Test
	void contextLoads() {
	}

	@Test
	void springdocReplacesSpringfox() throws Exception {
		mvc.perform(get("/v3/api-docs/api")).andExpect(status().isOk());
		mvc.perform(get("/v2/api-docs")).andExpect(status().isForbidden());
		assertThat(SecurityConfig.encoder().matches("x", SecurityConfig.encoder().encode("x"))).isTrue();
	}

}
