package io.digisic.bank.security;

import java.util.Date;
import java.util.concurrent.TimeUnit;
import javax.persistence.EntityManager;
import javax.persistence.LockModeType;
import javax.persistence.PersistenceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.stereotype.Component;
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

	@PersistenceContext
	private EntityManager entityManager;

	@Value("${io.digisic.security.lockout.max-attempts:5}")
	private int maxFailedAttempts;

	@Value("${io.digisic.security.lockout.duration-minutes:15}")
	private long lockoutDurationMinutes;

	// Joins the API auth transaction when there is one; the row lock serialises concurrent attempts
	@EventListener
	@Transactional
	public void onFailure(AuthenticationFailureBadCredentialsEvent event) {

		Users user = findAndLock(event.getAuthentication().getName());

		if (user == null || !user.isAccountNonLocked()) {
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
	}

	// A password check that raced with a newly imposed lock must not get in or clear the lock
	@EventListener
	@Transactional(noRollbackFor = LockedException.class)
	public void onSuccess(AuthenticationSuccessEvent event) {

		Users user = findAndLock(event.getAuthentication().getName());

		if (user == null) {
			return;
		}

		if (!user.isAccountNonLocked()) {
			throw new LockedException("User account is locked");
		}

		if (user.getFailedLoginAttempts() > 0 || user.getLockedUntil() != null) {
			user.setAccountNonLocked(true);
		}
	}

	private Users findAndLock(String username) {

		Users user = userRepository.findByUsername(username);

		if (user != null) {
			// Re-read under a row lock so a concurrent update is neither lost nor overwritten
			entityManager.refresh(user, LockModeType.PESSIMISTIC_WRITE);
		}

		return user;
	}
}
