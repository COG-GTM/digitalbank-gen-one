package io.digisic.bank.audit;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.RememberMeAuthenticationToken;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import io.digisic.bank.util.Constants;

/*
 * Audits Spring Security authentication outcomes (web form login, remember-me
 * and API token requests) and web logouts.
 */
@Component
public class AuditSecurityEventListener implements LogoutHandler {

	@Autowired
	private AuditService auditService;

	@EventListener
	public void onAuthenticationSuccess(AuthenticationSuccessEvent event) {
		Authentication auth = event.getAuthentication();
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
		String path = request.getRequestURI().substring(request.getContextPath().length());
		return path.startsWith(Constants.URI_API_AUTH) ? "API" : "WEB";
	}
}
