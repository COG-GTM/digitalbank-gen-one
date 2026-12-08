package io.digisic.bank.audit;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationAdapter;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import com.google.common.hash.Hashing;

/*
 * Records Kestrel Bank security and financial audit events (control KB-AU-01)
 * to the append-only audit_event table and to the dedicated AUDIT logger.
 *
 * Callers pass only identifiers, amounts and short reason codes: passwords,
 * SSNs and tokens are never accepted. Raw session ids are bearer credentials,
 * so only a truncated SHA-256 reference of the session id is stored.
 *
 * SUCCESS events join the caller's transaction, so they commit only if the
 * audited change commits. FAILURE events are written in their own transaction
 * so they survive the rollback of the failed operation. The AUDIT log line for
 * a SUCCESS event is written only once the caller's transaction completes.
 */
@Service
public class AuditService {

	public static final String SYSTEM_ACTOR = "SYSTEM";
	public static final String CORRELATION_HEADER = "X-Correlation-Id";

	private static final Logger AUDIT = LoggerFactory.getLogger("AUDIT");
	private static final String CORRELATION_ATTR = AuditService.class.getName() + ".correlationId";
	private static final Pattern SAFE_CORRELATION_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

	private final AuditTrailRepository auditTrailRepository;
	private final TransactionTemplate independentTransaction;

	public AuditService(AuditTrailRepository auditTrailRepository, PlatformTransactionManager transactionManager) {
		this.auditTrailRepository = auditTrailRepository;
		this.independentTransaction = new TransactionTemplate(transactionManager);
		this.independentTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	/*
	 * Record an event performed by the currently authenticated principal
	 * (or SYSTEM when there is none, e.g. start-up data seeding).
	 */
	public AuditEvent record(AuditEventType type, AuditOutcome outcome, String target, BigDecimal amount,
			String details) {
		return record(type, outcome, currentActor(), target, amount, details);
	}

	public AuditEvent record(AuditEventType type, AuditOutcome outcome, String actor, String target,
			BigDecimal amount, String details) {

		HttpServletRequest request = currentRequest();

		AuditEvent event = new AuditEvent(Instant.now(),
				limit(actor == null || actor.isEmpty() ? SYSTEM_ACTOR : actor, 255), type, outcome,
				limit(target, 255), amount, request == null ? null : limit(request.getRemoteAddr(), 64),
				sessionRef(request), correlationId(request), limit(details, 255));

		try {
			AuditEvent pending = event;
			event = outcome == AuditOutcome.FAILURE
					? independentTransaction.execute(status -> auditTrailRepository.save(pending))
					: auditTrailRepository.save(event);
			String line = format(event);
			if (outcome == AuditOutcome.SUCCESS && TransactionSynchronizationManager.isSynchronizationActive()) {
				TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronizationAdapter() {
					@Override
					public void afterCompletion(int status) {
						if (status == STATUS_COMMITTED) {
							AUDIT.info(line);
						} else {
							AUDIT.error(line + " persisted=false error=TransactionRolledBack");
						}
					}
				});
			} else {
				AUDIT.info(line);
			}
		} catch (RuntimeException e) {
			// Never lose the record: the structured log line is the fallback trail.
			AUDIT.error(format(event) + " persisted=false error=" + e.getClass().getSimpleName());
		}
		return event;
	}

	private static String currentActor() {
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth == null || auth instanceof AnonymousAuthenticationToken) {
			return SYSTEM_ACTOR;
		}
		return auth.getName();
	}

	private static HttpServletRequest currentRequest() {
		RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
		if (attributes instanceof ServletRequestAttributes) {
			return ((ServletRequestAttributes) attributes).getRequest();
		}
		return null;
	}

	private static String sessionRef(HttpServletRequest request) {
		HttpSession session = request == null ? null : request.getSession(false);
		if (session == null) {
			return null;
		}
		return Hashing.sha256().hashString(session.getId(), StandardCharsets.UTF_8).toString().substring(0, 16);
	}

	private static String correlationId(HttpServletRequest request) {
		if (request == null) {
			return null;
		}
		Object existing = request.getAttribute(CORRELATION_ATTR);
		if (existing != null) {
			return existing.toString();
		}
		String header = request.getHeader(CORRELATION_HEADER);
		String id = header != null && SAFE_CORRELATION_ID.matcher(header).matches() ? header
				: UUID.randomUUID().toString();
		request.setAttribute(CORRELATION_ATTR, id);
		return id;
	}

	private static String limit(String value, int max) {
		if (value == null) {
			return null;
		}
		return value.length() > max ? value.substring(0, max) : value;
	}

	static String format(AuditEvent event) {
		StringBuilder line = new StringBuilder();
		append(line, "ts", event.getEventTime());
		append(line, "event", event.getEventType());
		append(line, "outcome", event.getOutcome());
		append(line, "actor", event.getActor());
		append(line, "target", event.getTarget());
		append(line, "amount", event.getAmount());
		append(line, "ip", event.getSourceIp());
		append(line, "session", event.getSessionRef());
		append(line, "correlationId", event.getCorrelationId());
		append(line, "details", event.getDetails());
		append(line, "id", event.getId());
		return line.toString().trim();
	}

	private static void append(StringBuilder line, String key, Object value) {
		if (value == null) {
			return;
		}
		// Quote and neutralise control characters and quotes so values cannot forge log entries or keys.
		String safe = value.toString().replaceAll("\\p{Cntrl}", "_").replace("\"", "'");
		line.append(key).append("=\"").append(safe).append("\" ");
	}
}
