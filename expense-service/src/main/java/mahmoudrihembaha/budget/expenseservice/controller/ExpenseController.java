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
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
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
        @ApiResponse(responseCode = "400", description = "Champ manquant ou invalide", content = @Content)
    })
    @PostMapping
    public ResponseEntity<ExpenseResponse> create(@Valid @RequestBody CreateExpenseRequest request) {
        ExpenseResponse response = service.create(request);
        return ResponseEntity.created(URI.create("/api/expenses/" + response.requestId())).body(response);
    }

    @Operation(summary = "Consulter une demande",
        description = "Retourne les données et le dernier statut local connu, mis à jour après réception des événements Kafka.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Demande trouvée"),
        @ApiResponse(responseCode = "400", description = "UUID invalide", content = @Content),
        @ApiResponse(responseCode = "404", description = "Demande inconnue", content = @Content)
    })
    @GetMapping("/{requestId}")
    public ExpenseResponse get(@Parameter(description = "UUID retourné à la création", required = true)
                               @PathVariable UUID requestId) {
        return service.get(requestId);
    }

    @Operation(summary = "Lister les demandes d’un employé",
        description = "Filtre les demandes par employeeId et retourne une page triée par date de création décroissante par défaut. "
            + "Ce filtre de test ne vérifie pas l’identité de l’appelant.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Page de résultats, éventuellement vide"),
        @ApiResponse(responseCode = "400", description = "Paramètre obligatoire manquant", content = @Content)
    })
    @GetMapping
    public ExpensePage list(@Parameter(description = "Identifiant de l’employé à filtrer", required = true, example = "emp-001")
                            @RequestParam String employeeId,
                            @ParameterObject @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
                            Pageable pageable) {
        return service.list(employeeId, pageable);
    }

    @Operation(summary = "Mettre à jour le montant dépensé",
        description = "Nécessite une allocation active reçue de Decision Service. Le montant cumulé déclaré doit être "
            + "positif ou nul, inférieur ou égal au montant alloué et déclaré avant l’échéance.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Montant mis à jour"),
        @ApiResponse(responseCode = "400", description = "UUID ou montant invalide", content = @Content),
        @ApiResponse(responseCode = "404", description = "Demande inconnue", content = @Content),
        @ApiResponse(responseCode = "409", description = "Allocation inactive, expirée ou montant supérieur à l’allocation", content = @Content)
    })
    @PatchMapping("/{requestId}/spending")
    public ExpenseResponse updateSpending(@Parameter(description = "UUID de la demande", required = true)
                                          @PathVariable UUID requestId, @Valid @RequestBody SpendingRequest request) {
        return service.updateSpending(requestId, request.amount());
    }

    @Operation(summary = "Déclarer le montant final",
        description = "Finalise une demande avec une allocation active avant son échéance. Le montant final doit être "
            + "compris entre zéro et le montant alloué. Après finalisation, les dépenses ne sont plus modifiables. "
            + "Decision Service reçoit SPENDING_FINALIZED via Kafka et reste responsable de la libération du budget.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Demande finalisée"),
        @ApiResponse(responseCode = "400", description = "UUID ou montant invalide", content = @Content),
        @ApiResponse(responseCode = "404", description = "Demande inconnue", content = @Content),
        @ApiResponse(responseCode = "409", description = "État incompatible, échéance dépassée ou montant hors allocation", content = @Content)
    })
    @PostMapping("/{requestId}/finalize")
    public ExpenseResponse finalizeSpending(@Parameter(description = "UUID de la demande", required = true)
                                            @PathVariable UUID requestId, @Valid @RequestBody SpendingRequest request) {
        return service.finalizeSpending(requestId, request.amount());
    }
}
