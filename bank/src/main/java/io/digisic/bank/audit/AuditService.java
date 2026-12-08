package io.digisic.bank.audit;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import javax.annotation.PreDestroy;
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
 * audited change commits; their AUDIT line is written once it completes, and a
 * rollback turns them into a FAILURE event. FAILURE events are written in their
 * own transaction, after the caller's transaction has ended, so they survive
 * its rollback without the request holding two pooled connections.
 */
@Service
public class AuditService {

	public static final String SYSTEM_ACTOR = "SYSTEM";
	public static final String CORRELATION_HEADER = "X-Correlation-Id";

	private static final Logger AUDIT = LoggerFactory.getLogger("AUDIT");
	private static final String CORRELATION_ATTR = AuditService.class.getName() + ".correlationId";
	private static final Pattern SAFE_CORRELATION_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");
	private static final int MAX_QUEUED_WRITES = 10_000;

	private final AuditTrailRepository auditTrailRepository;
	private final TransactionTemplate independentTransaction;
	private final ExecutorService asyncWriter = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
			new LinkedBlockingQueue<>(MAX_QUEUED_WRITES), runnable -> {
				Thread thread = new Thread(runnable, "kestrel-audit-writer");
				thread.setDaemon(true);
				return thread;
			});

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

		if (amount != null && (amount.scale() > 10 || (long) amount.precision() - amount.scale() > 17
				|| amount.setScale(2, RoundingMode.HALF_UP).precision() > 19)) {
			// Outside the DECIMAL(19,2) column: keep the row and carry the value (never expanded) in details.
			details = "amountOutOfRange=" + limit(amount.toString(), 64) + (details == null ? "" : " " + details);
			amount = null;
		}

		AuditEvent event = new AuditEvent(Instant.now(),
				limit(actor == null || actor.isEmpty() ? SYSTEM_ACTOR : actor, 255), type, outcome,
				limit(target, 255), amount, request == null ? null : limit(request.getRemoteAddr(), 64),
				sessionRef(request), correlationId(request), limit(details, 255));

		if (!(TransactionSynchronizationManager.isActualTransactionActive()
				&& TransactionSynchronizationManager.isSynchronizationActive())) {
			return persist(event);
		}

		if (outcome == AuditOutcome.FAILURE) {
			// Written after the failed transaction has released its connection, so a request
			// never waits on a second pooled connection while holding its first.
			AuditEvent failure = event;
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronizationAdapter() {
				@Override
				public void afterCompletion(int status) {
					persistAfterTransaction(failure);
				}
			});
			return event;
		}

		try {
			event = auditTrailRepository.save(event);
			AuditEvent saved = event;
			String line = format(saved);
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronizationAdapter() {
				@Override
				public void afterCompletion(int status) {
					if (status == STATUS_COMMITTED) {
						AUDIT.info(line);
					} else if (status == STATUS_ROLLED_BACK) {
						AUDIT.error(line + " persisted=false error=TransactionRolledBack");
						persistAfterTransaction(rolledBack(saved));
					} else {
						AUDIT.error(line + " persisted=unknown error=TransactionOutcomeUnknown");
					}
				}
			});
		} catch (RuntimeException e) {
			// Never lose the record: the structured log line is the fallback trail.
			AUDIT.error(format(event) + " persisted=false error=" + e.getClass().getSimpleName());
		}
		return event;
	}

	private AuditEvent persist(AuditEvent event) {
		try {
			AuditEvent saved = independentTransaction.execute(status -> auditTrailRepository.save(event));
			AUDIT.info(format(saved));
			return saved;
		} catch (RuntimeException e) {
			AUDIT.error(format(event) + " persisted=false error=" + e.getClass().getSimpleName());
			return event;
		}
	}

	private void persistAfterTransaction(AuditEvent event) {
		try {
			asyncWriter.execute(() -> persist(event));
		} catch (RejectedExecutionException e) {
			if (asyncWriter.isShutdown()) {
				persist(event);
			} else {
				AUDIT.error(format(event) + " persisted=false error=AuditQueueFull");
			}
		}
	}

	/*
	 * A SUCCESS event whose transaction rolled back (e.g. a commit-time failure)
	 * becomes a durable FAILURE event.
	 */
	private static AuditEvent rolledBack(AuditEvent event) {
		String details = event.getDetails() == null ? "rolledBack=true" : event.getDetails() + " rolledBack=true";
		return new AuditEvent(event.getEventTime(), event.getActor(), event.getEventType(), AuditOutcome.FAILURE,
				event.getTarget(), event.getAmount(), event.getSourceIp(), event.getSessionRef(),
				event.getCorrelationId(), limit(details, 255));
	}

	@PreDestroy
	void flushPendingWrites() throws InterruptedException {
		asyncWriter.shutdown();
		if (!asyncWriter.awaitTermination(5, TimeUnit.SECONDS)) {
			// Still-queued events are written (or logged as unpersisted) on this thread.
			asyncWriter.shutdownNow().forEach(Runnable::run);
		}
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
		String safe = value.toString().replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}]", "_").replace("\"", "'");
		line.append(key).append("=\"").append(safe).append("\" ");
	}
}
