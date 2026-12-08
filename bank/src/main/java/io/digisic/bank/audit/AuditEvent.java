package io.digisic.bank.audit;

import java.math.BigDecimal;
import java.time.Instant;
import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.EnumType;
import javax.persistence.Enumerated;
import javax.persistence.GeneratedValue;
import javax.persistence.GenerationType;
import javax.persistence.Id;
import javax.persistence.Index;
import javax.persistence.PreRemove;
import javax.persistence.PreUpdate;
import javax.persistence.Table;
import org.hibernate.annotations.Immutable;

/*
 * Append-only security and financial audit record (Kestrel Bank control KB-AU-01).
 * Hibernate treats the entity as immutable and the lifecycle callbacks reject
 * any update or delete that bypasses AuditTrailRepository.
 */
@Entity
@Immutable
@Table(name = "audit_event", indexes = {
		@Index(name = "idx_audit_event_actor", columnList = "actor"),
		@Index(name = "idx_audit_event_type", columnList = "event_type") })
public class AuditEvent {

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE)
	@Column(updatable = false)
	private Long id;

	@Column(name = "event_time", nullable = false, updatable = false)
	private Instant eventTime;

	@Column(nullable = false, updatable = false, length = 255)
	private String actor;

	@Enumerated(EnumType.STRING)
	@Column(name = "event_type", nullable = false, updatable = false, length = 40)
	private AuditEventType eventType;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, length = 10)
	private AuditOutcome outcome;

	@Column(updatable = false, length = 255)
	private String target;

	@Column(updatable = false, precision = 19, scale = 2)
	private BigDecimal amount;

	@Column(name = "source_ip", updatable = false, length = 64)
	private String sourceIp;

	@Column(name = "session_ref", updatable = false, length = 64)
	private String sessionRef;

	@Column(name = "correlation_id", updatable = false, length = 64)
	private String correlationId;

	@Column(updatable = false, length = 255)
	private String details;

	protected AuditEvent() {
	}

	public AuditEvent(Instant eventTime, String actor, AuditEventType eventType, AuditOutcome outcome,
			String target, BigDecimal amount, String sourceIp, String sessionRef, String correlationId,
			String details) {
		this.eventTime = eventTime;
		this.actor = actor;
		this.eventType = eventType;
		this.outcome = outcome;
		this.target = target;
		this.amount = amount;
		this.sourceIp = sourceIp;
		this.sessionRef = sessionRef;
		this.correlationId = correlationId;
		this.details = details;
	}

	@PreUpdate
	@PreRemove
	void rejectModification() {
		throw new UnsupportedOperationException("Audit events are append-only");
	}

	public Long getId() {
		return id;
	}

	public Instant getEventTime() {
		return eventTime;
	}

	public String getActor() {
		return actor;
	}

	public AuditEventType getEventType() {
		return eventType;
	}

	public AuditOutcome getOutcome() {
		return outcome;
	}

	public String getTarget() {
		return target;
	}

	public BigDecimal getAmount() {
		return amount;
	}

	public String getSourceIp() {
		return sourceIp;
	}

	public String getSessionRef() {
		return sessionRef;
	}

	public String getCorrelationId() {
		return correlationId;
	}

	public String getDetails() {
		return details;
	}
}
