# Guide de test du flux Expense Service

## 1. Démarrer

Depuis Budget :

~~~powershell
docker compose up -d --wait expense-service-db kafka
Set-Location expense-service
.\run-local.ps1
~~~

Ouvrir http://localhost:8081/swagger-ui.html . Le JSON OpenAPI est disponible à http://localhost:8081/v3/api-docs .

Dans Swagger, ouvrir une opération, choisir **Try it out**, remplir les champs et cliquer sur **Execute**. Garder un second PowerShell dans expense-service pour les événements simulés.

Sans Decision Service, le script scripts/simulate-decision.ps1 publie les événements sur Kafka. Sans Audit Service, les livraisons Audit restent dans l’Outbox et sont réessayées. L’enregistrement de la demande et la réponse REST restent possibles. Le script est réservé aux essais locaux.

## 2. Deux demandes

Créer deux demandes avec POST /api/expenses. Pour A :

~~~json
{
  "projectId": "33333333-3333-3333-3333-333333333333",
  "employeeId": "emp-a",
  "title": "Formation",
  "reason": "Conférence",
  "requestedAmount": 1000,
  "currency": "TND"
}
~~~

Pour B :

~~~json
{
  "projectId": "33333333-3333-3333-3333-333333333333",
  "employeeId": "emp-b",
  "title": "Déplacement",
  "reason": "Visite client",
  "requestedAmount": 500,
  "currency": "TND"
}
~~~

Chaque réponse HTTP 201 contient un requestId différent et le statut PENDING_DECISION. Chaque création écrit expenses et outbox_events dans la même transaction. Le publisher envoie EXPENSE_CREATED sur expense.request.submitted.v1 et tente RecordEvent vers Audit de façon asynchrone.

Copier les requestId des réponses dans le second PowerShell :

~~~powershell
$project = [guid]"33333333-3333-3333-3333-333333333333"
$a = [guid](Read-Host "requestId de A")
$b = [guid](Read-Host "requestId de B")
$allocation = [guid]::NewGuid()
~~~

## 3. A est accepté

Decision Service publie expense.request.approved.v1 avec EXPENSE_APPROVED. Simuler :

~~~powershell
.\scripts\simulate-decision.ps1 -Action Approve -RequestId $a -ProjectId $project
~~~

Dans Swagger, GET /api/expenses/{requestId} doit afficher APPROVED après traitement.

Decision Service crée l’allocation puis publie allocation.created.v1 :

~~~powershell
$deadline = [DateTimeOffset]::UtcNow.AddHours(1).ToString("o")
.\scripts\simulate-decision.ps1 -Action Allocate -RequestId $a -ProjectId $project -AllocationId $allocation -Amount 1000 -Currency TND -Deadline $deadline
~~~

Le GET doit afficher ALLOCATED et allocatedAmount = 1000. Dans Swagger, appeler PATCH /api/expenses/{requestId}/spending avec le requestId de A et :

~~~json
{"amount": 600}
~~~

Réponse 200, statut IN_PROGRESS. Expense publie SPENDING_UPDATED sur expense.spending.updated.v1 et tente l’audit. Puis appeler POST /api/expenses/{requestId}/finalize avec :

~~~json
{"amount": 750}
~~~

Réponse 200, statut FINALIZED. Expense publie SPENDING_FINALIZED sur expense.spending.finalized.v1. Decision Service peut réconcilier les 750 TND et libérer 250 TND. Pour simuler sa notification après libération :

~~~powershell
.\scripts\simulate-decision.ps1 -Action Release -RequestId $a -ProjectId $project -AllocationId $allocation -Amount 250 -Currency TND
~~~

Cette commande simule la notification. Elle ne modifie aucun budget.

## 4. B est rejeté

Decision Service publie expense.request.rejected.v1 avec EXPENSE_REJECTED :

~~~powershell
.\scripts\simulate-decision.ps1 -Action Reject -RequestId $b -ProjectId $project
~~~

GET /api/expenses/{requestId} affiche REJECTED après traitement. Aucune allocation n’est créée pour B. Une tentative de spending ou finalize retourne 409.

GET /api/expenses?employeeId=emp-a et employeeId=emp-b permettent de consulter les listes filtrées. Le filtre local ne garantit pas l’identité de l’appelant.

## 5. Messages et responsabilités

Le REST retourne une réponse HTTP au client. Les échanges Decision passent par Kafka et peuvent arriver après la réponse HTTP. La clé Kafka est requestId. Le même eventId doit être conservé lors d’une nouvelle livraison. processed_events déduplique les événements reçus.

Audit reçoit RecordEventRequest par gRPC. Il persiste l’événement puis retourne RECORDED ou ALREADY_RECORDED avec le même event_id. Les événements de réception de décision sont également enregistrés dans l’Outbox locale. Les deux destinations ont des états indépendants.

Les événements de différents topics peuvent arriver dans un ordre différent. Attendre le statut attendu avant de passer à l’étape suivante dans cet exercice. La politique complète des déclarations manquantes ou tardives reste à convenir avec Decision Service en phase 8.

Voir [contrats Kafka](kafka-events.md) et [contrat Audit](audit-grpc.md).
