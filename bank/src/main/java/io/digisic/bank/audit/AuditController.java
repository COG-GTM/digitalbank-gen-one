package io.digisic.bank.audit;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.digisic.bank.util.Constants;

/*
 * ADMIN Role
 * Read-only access to the Kestrel Bank audit trail. There is intentionally no
 * create, update or delete endpoint.
 */
@RestController
public class AuditController {

	public static final String URI_API_AUDIT = "/api/v1/audit";
	static final int MAX_PAGE_SIZE = 500;

	@Autowired
	private AuditTrailRepository auditTrailRepository;

	@PreAuthorize(Constants.HAS_ROLE_ADMIN)
	@GetMapping(URI_API_AUDIT)
	public ResponseEntity<Page<AuditEvent>> getAuditEvents(@RequestParam(required = false) String actor,
			@RequestParam(required = false) AuditEventType type,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "50") int size) {
		return ResponseEntity.ok(search(auditTrailRepository, actor, type, page, size));
	}

	/*
	 * Newest-first page of audit events, optionally filtered by actor and/or event type.
	 */
	public static Page<AuditEvent> search(AuditTrailRepository repository, String actor, AuditEventType type,
			int page, int size) {
		Pageable pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE),
				Sort.by(Sort.Direction.DESC, "id"));
		boolean byActor = actor != null && !actor.trim().isEmpty();
		if (byActor && type != null) {
			return repository.findByActorIgnoreCaseAndEventType(actor.trim(), type, pageable);
		}
		if (byActor) {
			return repository.findByActorIgnoreCase(actor.trim(), pageable);
		}
		if (type != null) {
			return repository.findByEventType(type, pageable);
		}
		return repository.findAll(pageable);
	}
}
