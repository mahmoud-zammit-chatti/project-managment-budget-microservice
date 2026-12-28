package mahmoudrihem.budget.auditservice.controller;

import mahmoudrihem.budget.auditservice.dto.StoredAuditEvent;
import mahmoudrihem.budget.auditservice.service.AuditService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/audit-events")
public class AuditController {
    private final AuditService service;

    public AuditController(AuditService service) {
        this.service = service;
    }

    @GetMapping("/{eventId}")
    public StoredAuditEvent get(@PathVariable UUID eventId) {
        return service.find(eventId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @GetMapping
    public List<StoredAuditEvent> search(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID correlationId,
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) String entityId,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        if (limit < 1 || limit > 100 || offset < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be 1..100 and offset >= 0");
        }
        return service.search(projectId, correlationId, entityType, entityId, limit, offset);
    }
}
