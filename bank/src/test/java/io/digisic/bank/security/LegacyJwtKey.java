package io.digisic.bank.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Date;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.util.StreamUtils;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;

/*
 * Reproduces the attacker's view of the revoked signing key: it is read from the
 * public git history (commit c3f6fc4) rather than re-committed into the test sources.
 */
final class LegacyJwtKey {

	private static final String LEGACY_COMMIT_FILE = "c3f6fc4:bank/src/main/java/io/digisic/bank/util/Constants.java";

	private LegacyJwtKey() {
	}

	static byte[] fromGitHistory() throws Exception {
		String source = "";
		try {
			Process git = new ProcessBuilder("git", "show", LEGACY_COMMIT_FILE).start();
			source = StreamUtils.copyToString(git.getInputStream(), StandardCharsets.UTF_8);
			git.waitFor();
		} catch (IOException noGit) {
			// git not installed: same as a checkout without history
		}
		Matcher m = Pattern.compile("API_SECRET\\s*=\\s*\"([^\"]+)\"").matcher(source);
		assumeTrue(m.find(), "git and history containing " + LEGACY_COMMIT_FILE + " are required (run from a full clone)");

		byte[] key = m.group(1).getBytes(StandardCharsets.UTF_8);
		StringBuilder hex = new StringBuilder();
		for (byte b : MessageDigest.getInstance("SHA-256").digest(key)) {
			hex.append(String.format("%02x", b));
		}
		assertEquals(JwtTokenProvider.REVOKED_LEGACY_KEY_SHA256, hex.toString(), "extracted key is not the legacy key");
		return key;
	}

	static String forgeToken(String subject, String... roles) throws Exception {
		Date now = new Date();
		return Jwts.builder()
				.setSubject(subject)
				.claim("auth", roles)
				.setIssuedAt(now)
				.setExpiration(new Date(now.getTime() + 3600000))
				.signWith(SignatureAlgorithm.HS256, fromGitHistory())
				.compact();
	}
}
