package io.digisic.bank.audit;

import java.io.IOException;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.RememberMeAuthenticationToken;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.authentication.event.InteractiveAuthenticationSuccessEvent;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler;
import org.springframework.security.web.authentication.session.SessionAuthenticationException;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.util.UrlPathHelper;

import io.digisic.bank.util.Constants;

/*
 * Audits Spring Security authentication outcomes (web form login, remember-me
 * and API token requests) and web logouts.
 */
@Component
public class AuditSecurityEventListener implements LogoutHandler, AuthenticationFailureHandler {

	private static final String ADMITTED_USER = AuditSecurityEventListener.class.getName() + ".ADMITTED_USER";

	private final AuthenticationFailureHandler loginFailureRedirect =
			new SimpleUrlAuthenticationFailureHandler(Constants.URI_LOGIN_ERR);

	// Spring's default for session-management rejections (401): redirecting a
	// remember-me login to the login page would replay the cookie in a loop.
	private final AuthenticationFailureHandler sessionFailure = new SimpleUrlAuthenticationFailureHandler();

	@Autowired
	private AuditService auditService;

	/*
	 * API token requests have no later admission step, so the provider event is final.
	 */
	@EventListener
	public void onAuthenticationSuccess(AuthenticationSuccessEvent event) {
		if ("API".equals(channel())) {
			recordLoginSuccess(event.getAuthentication());
		}
	}

	/*
	 * Web logins are recorded only after the session-limit check and session id
	 * rotation, so rejected logins are not reported as successful.
	 */
	@EventListener
	public void onInteractiveAuthenticationSuccess(InteractiveAuthenticationSuccessEvent event) {
		recordLoginSuccess(event.getAuthentication());
		RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
		if (attributes != null) {
			// The security context is cleared before a session-limit rejection reaches the failure handler.
			attributes.setAttribute(ADMITTED_USER, event.getAuthentication().getName(), RequestAttributes.SCOPE_REQUEST);
		}
	}

	private void recordLoginSuccess(Authentication auth) {
		String method = auth instanceof RememberMeAuthenticationToken ? "REMEMBER_ME" : "PASSWORD";
		auditService.record(AuditEventType.LOGIN_SUCCESS, AuditOutcome.SUCCESS, auth.getName(), auth.getName(),
				null, "channel=" + channel() + " method=" + method);
	}

	@EventListener
	public void onAuthenticationFailure(AbstractAuthenticationFailureEvent event) {
		String username = event.getAuthentication().getName();
		auditService.record(AuditEventType.LOGIN_FAILURE, AuditOutcome.FAILURE, username, username, null,
				"channel=" + channel() + " reason=" + event.getException().getClass().getSimpleName());
	}

	/*
	 * Web form login and session authentication failure handler. Logins rejected by the
	 * session cap (form or remember-me) fail after authentication succeeded, so Spring
	 * publishes no failure event for them.
	 */
	@Override
	public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
			AuthenticationException exception) throws IOException, ServletException {
		// Set only when an already-authenticated (remember-me) login is denied after admission.
		String admittedUser = (String) request.getAttribute(ADMITTED_USER);
		if (exception instanceof SessionAuthenticationException) {
			String username = admittedUser != null ? admittedUser : request.getParameter("username");
			auditService.record(AuditEventType.LOGIN_FAILURE, AuditOutcome.FAILURE, username, username, null,
					"channel=WEB reason=SessionLimit");
		}
		(admittedUser != null ? sessionFailure : loginFailureRedirect).onAuthenticationFailure(request, response,
				exception);
	}

	@Override
	public void logout(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
		if (authentication != null) {
			auditService.record(AuditEventType.LOGOUT, AuditOutcome.SUCCESS, authentication.getName(),
					authentication.getName(), null, "channel=WEB");
		}
	}

	private static String channel() {
		Object attributes = RequestContextHolder.getRequestAttributes();
		if (!(attributes instanceof ServletRequestAttributes)) {
			return "UNKNOWN";
		}
		HttpServletRequest request = ((ServletRequestAttributes) attributes).getRequest();
		String path = new UrlPathHelper().getPathWithinApplication(request);
		return path.startsWith(Constants.URI_API_AUTH) ? "API" : "WEB";
	}
}
