package io.digisic.bank.test.junit.pii;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.digisic.bank.model.UserProfile;
import io.digisic.bank.model.security.Users;

/*
 * Kestrel Bank RACM-06 / KB-DP-03: SSN masking and toString scrubbing.
 */
public class PiiMaskingTest {

	private static final String FULL_SSN = "900-12-3456";

	@Test
	public void maskSsnKeepsOnlyLastFourDigits() {
		assertThat(UserProfile.maskSsn(FULL_SSN)).isEqualTo("***-**-3456");
		assertThat(UserProfile.maskSsn("900123456")).isEqualTo("***-**-3456");
		assertThat(UserProfile.maskSsn("12")).isEqualTo("***-**-****");
		assertThat(UserProfile.maskSsn(null)).isNull();
	}

	@Test
	public void profileJsonExposesOnlyMaskedSsn() throws Exception {
		UserProfile profile = new UserProfile();
		profile.setSsn(FULL_SSN);

		String json = new ObjectMapper().writeValueAsString(profile);

		assertThat(new ObjectMapper().readTree(json).get("ssn").asText()).isEqualTo("***-**-3456");
		assertThat(json).doesNotContain(FULL_SSN).doesNotContain("900123456");
	}

	@Test
	public void profileJsonAcceptsFullSsnOnInput() throws Exception {
		UserProfile profile = new ObjectMapper().readValue("{\"ssn\":\"" + FULL_SSN + "\"}", UserProfile.class);

		assertThat(profile.getSsn()).isEqualTo(FULL_SSN);
	}

	@Test
	public void usersToStringExcludesPasswordHashAndFullSsn() {
		String hash = "$2a$10$abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123";
		Users user = new Users("kestrel.customer@example.com", hash);
		UserProfile profile = new UserProfile();
		profile.setSsn(FULL_SSN);
		user.setUserProfile(profile);

		String text = user.toString();

		assertThat(text).doesNotContain(hash).doesNotContain("Password").doesNotContain(FULL_SSN);
		assertThat(text).contains("***-**-3456");
	}

	@Test
	public void usersJsonNeverContainsPasswordOrFullSsn() throws Exception {
		String hash = "$2a$10$abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123";
		Users user = new Users("kestrel.customer@example.com", hash);
		UserProfile profile = new UserProfile();
		profile.setSsn(FULL_SSN);
		user.setUserProfile(profile);

		JsonNode node = new ObjectMapper().readTree(new ObjectMapper().writeValueAsString(user));

		assertThat(node.toString()).doesNotContain(hash).doesNotContain(FULL_SSN);
		assertThat(node.get("userProfile").get("ssn").asText()).isEqualTo("***-**-3456");
	}
}
