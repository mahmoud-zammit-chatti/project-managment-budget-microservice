package mahmoudrihembaha.budget.expenseservice.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import mahmoudrihembaha.budget.expenseservice.dto.CreateExpenseRequest;
import mahmoudrihembaha.budget.expenseservice.dto.ExpensePage;
import mahmoudrihembaha.budget.expenseservice.dto.ExpenseResponse;
import mahmoudrihembaha.budget.expenseservice.dto.SpendingRequest;
import mahmoudrihembaha.budget.expenseservice.service.ExpenseService;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;

import java.net.URI;
import java.security.Principal;
import java.util.UUID;

@RestController
@RequestMapping("/api/expenses")
@Tag(name = "Demandes de dépenses", description = "Création, consultation et déclaration des dépenses. Les allocations proviennent de Decision Service via Kafka.")
public class ExpenseController {

    private final ExpenseService service;

    public ExpenseController(ExpenseService service) {
        this.service = service;
    }

    @Operation(summary = "Créer une demande",
        description = "Crée une demande pour un employé et un projet avec un montant positif. "
            + "Le statut initial est PENDING_DECISION. Un événement EXPENSE_CREATED est enregistré dans l’Outbox "
            + "pour publication asynchrone à Decision Service. La réponse ne contient pas encore de décision.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Demande créée, avec son requestId"),
        @ApiResponse(responseCode = "400", description = "Champ manquant ou invalide", content = @Content),
        @ApiResponse(responseCode = "401", description = "Identité employé authentifiée requise"),
        @ApiResponse(responseCode = "403", description = "Rôle employé requis")
    })
    @PostMapping
    public ResponseEntity<ExpenseResponse> create(@Valid @RequestBody CreateExpenseRequest request,
                                                  Principal principal, HttpServletRequest servletRequest) {
        ExpenseResponse response = service.create(request, employeeId(principal, servletRequest));
        return ResponseEntity.created(URI.create("/api/expenses/" + response.requestId())).body(response);
    }

    @Operation(summary = "Consulter une demande",
        description = "Retourne les données et le dernier statut local connu, mis à jour après réception des événements Kafka.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Demande trouvée"),
        @ApiResponse(responseCode = "400", description = "UUID invalide", content = @Content),
        @ApiResponse(responseCode = "404", description = "Demande inconnue", content = @Content),
        @ApiResponse(responseCode = "401", description = "Identité employé authentifiée requise"),
        @ApiResponse(responseCode = "403", description = "Rôle employé requis")
    })
    @GetMapping("/{requestId}")
    public ExpenseResponse get(@Parameter(description = "UUID retourné à la création", required = true)
                               @PathVariable UUID requestId, Principal principal, HttpServletRequest servletRequest) {
        return service.get(requestId, employeeId(principal, servletRequest));
    }

    @Operation(summary = "Lister les demandes d’un employé",
        description = "Retourne uniquement les demandes de l’employé authentifié, paginées par date de création décroissante par défaut.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Page de résultats, éventuellement vide"),
        @ApiResponse(responseCode = "401", description = "Identité employé authentifiée requise"),
        @ApiResponse(responseCode = "403", description = "Rôle employé requis")
    })
    @GetMapping
    public ExpensePage list(Principal principal, HttpServletRequest servletRequest,
                            @ParameterObject @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
                            Pageable pageable) {
        return service.list(employeeId(principal, servletRequest), pageable);
    }

    @Operation(summary = "Mettre à jour le montant dépensé",
        description = "Nécessite une allocation active reçue de Decision Service. Le montant cumulé déclaré doit être "
            + "positif ou nul, inférieur ou égal au montant alloué et déclaré avant l’échéance.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Montant mis à jour"),
        @ApiResponse(responseCode = "400", description = "UUID ou montant invalide", content = @Content),
        @ApiResponse(responseCode = "404", description = "Demande inconnue", content = @Content),
        @ApiResponse(responseCode = "409", description = "Allocation inactive, expirée ou montant supérieur à l’allocation", content = @Content),
        @ApiResponse(responseCode = "401", description = "Identité employé authentifiée requise"),
        @ApiResponse(responseCode = "403", description = "Rôle employé requis")
    })
    @PatchMapping("/{requestId}/spending")
    public ExpenseResponse updateSpending(@Parameter(description = "UUID de la demande", required = true)
                                          @PathVariable UUID requestId, @Valid @RequestBody SpendingRequest request,
                                          Principal principal, HttpServletRequest servletRequest) {
        return service.updateSpending(requestId, employeeId(principal, servletRequest), request.amount());
    }

    @Operation(summary = "Déclarer le montant final",
        description = "Soumet le montant final à Decision Service pour validation du manager. La demande reste en attente "
            + "jusqu’à l’événement d’approbation ou de rejet; un montant rejeté peut être corrigé puis resoumis.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Montant final soumis pour revue manager"),
        @ApiResponse(responseCode = "400", description = "UUID ou montant invalide", content = @Content),
        @ApiResponse(responseCode = "404", description = "Demande inconnue", content = @Content),
        @ApiResponse(responseCode = "409", description = "État incompatible, échéance dépassée ou montant hors allocation", content = @Content),
        @ApiResponse(responseCode = "401", description = "Identité employé authentifiée requise"),
        @ApiResponse(responseCode = "403", description = "Rôle employé requis")
    })
    @PostMapping("/{requestId}/finalize")
    public ExpenseResponse finalizeSpending(@Parameter(description = "UUID de la demande", required = true)
                                            @PathVariable UUID requestId, @Valid @RequestBody SpendingRequest request,
                                            Principal principal, HttpServletRequest servletRequest) {
        return service.finalizeSpending(requestId, employeeId(principal, servletRequest), request.amount());
    }

    private static UUID employeeId(Principal principal, HttpServletRequest request) {
        if (principal == null || principal.getName() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated employee identity is required");
        }
        if (!request.isUserInRole("EMPLOYEE")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "EMPLOYEE role is required");
        }
        try {
            return UUID.fromString(principal.getName());
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated employee ID must be a UUID");
        }
    }
}