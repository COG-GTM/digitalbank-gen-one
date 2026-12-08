package io.digisic.bank.security;

import java.util.Date;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import io.digisic.bank.model.security.Users;
import io.digisic.bank.repository.UserRepository;

/*
 * Account lockout (NIST 800-53 AC-7, PCI DSS v4.0 8.3.4): counts consecutive
 * failed logins from the web form and the API, temporarily locks the account
 * once the threshold is reached and resets the counter on a successful login.
 */
@Component
public class AuthenticationEventListener {

	private static final Logger LOG = LoggerFactory.getLogger(AuthenticationEventListener.class);

	@Autowired
	private UserRepository userRepository;

	@Value("${io.digisic.security.lockout.max-attempts:5}")
	private int maxFailedAttempts;

	@Value("${io.digisic.security.lockout.duration-minutes:15}")
	private long lockoutDurationMinutes;

	// Own transaction: the API auth path rolls back its transaction on failure
	@EventListener
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public synchronized void onFailure(AuthenticationFailureBadCredentialsEvent event) {

		Users user = userRepository.findByUsername(event.getAuthentication().getName());

		if (user == null) {
			return;
		}

		// A lapsed temporary lock starts a fresh counting window
		if (user.getLockedUntil() != null) {
			user.setAccountNonLocked(true);
		}

		int attempts = user.getFailedLoginAttempts() + 1;
		user.setFailedLoginAttempts(attempts);

		if (attempts >= maxFailedAttempts) {
			user.setAccountNonLocked(false);
			user.setLockedUntil(new Date(System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(lockoutDurationMinutes)));
			LOG.warn("Account locked for " + lockoutDurationMinutes + " minutes after " + attempts + " failed login attempts: user id " + user.getId());
		}

		userRepository.save(user);
	}

	@EventListener
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public synchronized void onSuccess(AuthenticationSuccessEvent event) {

		Users user = userRepository.findByUsername(event.getAuthentication().getName());

		if (user != null && (user.getFailedLoginAttempts() > 0 || user.getLockedUntil() != null)) {
			user.setAccountNonLocked(true);
			userRepository.save(user);
		}
	}
}
