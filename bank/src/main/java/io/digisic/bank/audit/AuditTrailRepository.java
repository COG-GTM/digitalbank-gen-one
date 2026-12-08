package io.digisic.bank.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

/*
 * Deliberately extends the marker Repository (not CrudRepository) so the only
 * write operation exposed is save: no update or delete API exists.
 */
public interface AuditTrailRepository extends Repository<AuditEvent, Long> {

	AuditEvent save(AuditEvent event);

	long count();

	Page<AuditEvent> findAll(Pageable pageable);

	Page<AuditEvent> findByActorIgnoreCase(String actor, Pageable pageable);

	Page<AuditEvent> findByEventType(AuditEventType eventType, Pageable pageable);

	Page<AuditEvent> findByActorIgnoreCaseAndEventType(String actor, AuditEventType eventType, Pageable pageable);
}
