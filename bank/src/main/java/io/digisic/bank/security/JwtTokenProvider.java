package io.digisic.bank.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import javax.annotation.PostConstruct;
import javax.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

import io.digisic.bank.exception.RestInvalidArguementException;
import io.digisic.bank.model.security.Role;
import io.digisic.bank.service.UserSecurityService;
import io.digisic.bank.util.Constants;
import io.digisic.bank.util.Messages;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;

@Component
public class JwtTokenProvider {
	
	private static final Logger LOG = LoggerFactory.getLogger(JwtTokenProvider.class);
	
	// HS256 requires a key of at least 256 bits (NIST SP 800-107, RFC 7518 3.2)
	static final int MIN_KEY_BYTES = 32;
	
	// SHA-256 fingerprint of the revoked signing key that was hard-coded in source until MBA-4036
	static final String REVOKED_LEGACY_KEY_SHA256 = "a15cb2b6a881a481b72c9de0abe9f066284b9f6c4b6a9afd89fb7871e39d4caf";
	
	@Value("${" + Constants.API_JWT_SECRET + ":${DIGITALBANK_JWT_SECRET:}}")
	private String configuredSecret;
	
	private byte[] signingKey;
	
	// Token expiration -> 1 hour (3600000)
	private long validityInMilliseconds = 3600000;
	
	@Autowired
	private UserSecurityService userSecurityService;
	  
	@PostConstruct
	protected void init() {
		
		if (configuredSecret == null || configuredSecret.isEmpty()) {
			signingKey = new byte[MIN_KEY_BYTES];
			new SecureRandom().nextBytes(signingKey);
			LOG.warn("No JWT signing secret configured (" + Constants.API_JWT_SECRET + " / DIGITALBANK_JWT_SECRET). "
					+ "Generated an ephemeral random 256-bit key; API tokens will be invalidated on restart "
					+ "and will not be accepted by other instances.");
			return;
		}
		
		byte[] key = configuredSecret.getBytes(StandardCharsets.UTF_8);
		String trimmed = configuredSecret.trim();
		int effectiveBytes = trimmed.getBytes(StandardCharsets.UTF_8).length;
		
		// Surrounding whitespace (e.g. 32 spaces) adds no key material, so it does not count toward the minimum
		if (effectiveBytes < MIN_KEY_BYTES) {
			throw new IllegalStateException("JWT signing secret (" + Constants.API_JWT_SECRET + " / DIGITALBANK_JWT_SECRET) "
					+ "must be at least 256 bits (" + MIN_KEY_BYTES + " bytes); configured secret is " + (effectiveBytes * 8) + " bits excluding surrounding whitespace");
		}
		
		// Also catch the published key with surrounding whitespace (e.g. a trailing newline from --from-file) or as Base64 text
		List<byte[]> candidates = new ArrayList<>();
		candidates.add(trimmed.getBytes(StandardCharsets.UTF_8));
		try {
			candidates.add(Base64.getDecoder().decode(trimmed));
		} catch (IllegalArgumentException notBase64) {
			// not Base64 text
		}
		
		try {
			MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
			for (byte[] candidate : candidates) {
				StringBuilder hex = new StringBuilder();
				for (byte b : sha256.digest(candidate)) {
					hex.append(String.format("%02x", b));
				}
				if (REVOKED_LEGACY_KEY_SHA256.equals(hex.toString())) {
					throw new IllegalStateException("JWT signing secret (" + Constants.API_JWT_SECRET + " / DIGITALBANK_JWT_SECRET) "
							+ "is the revoked legacy key that was published in source control; configure a new secret");
				}
			}
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 not available", e);
		}
		
		signingKey = key;
	}
	
	/*
	 * Create Token
	 */
	public String createToken(String username, List<Role> roles) {
	
		Claims claims = Jwts.claims().setSubject(username);
	    claims.put("auth", roles.stream().map(s -> new SimpleGrantedAuthority(s.getName())).filter(Objects::nonNull).collect(Collectors.toList()));
	
	    Date now = new Date();
	    Date validity = new Date(now.getTime() + validityInMilliseconds);
	
	    return Jwts.builder()
	        .setClaims(claims)
	        .setIssuedAt(now)
	        .setExpiration(validity)
	        .signWith(SignatureAlgorithm.HS256, signingKey)
	        .compact();
	}
	
	/*
	 * Get Authentication
	 */
	public Authentication getAuthentication(String token) {
		
		UserDetails userDetails = userSecurityService.loadUserByUsername(getUsername(token));
	    
		return new UsernamePasswordAuthenticationToken(userDetails, "", userDetails.getAuthorities());
	}
	
	/*
	 * Get Username
	 */
	public String getUsername(String token) {
	    
		return Jwts.parser().setSigningKey(signingKey).parseClaimsJws(token).getBody().getSubject();
	}
	
	/*
	 * Resolve Token 
	 */
	public String resolveToken(HttpServletRequest req) {
	
		String bearerToken = req.getHeader(Constants.API_AUTH_HEADER);
	
		if (bearerToken != null && bearerToken.startsWith(Constants.API_TOKEN_BEGIN)) {
			return bearerToken.substring(7);
	    }
	   
		return null;
	}
	
	/*
	 * Validate Token  
	 */
	public boolean validateToken(String token) {
		  
		try {
			  
			Jwts.parser().setSigningKey(signingKey).parseClaimsJws(token);
			return true;
			  
	    } catch (JwtException | IllegalArgumentException e) {
	    	
	    	throw new RestInvalidArguementException (Messages.API_INVALID_TOKEN);
	    }
	}
	
}
