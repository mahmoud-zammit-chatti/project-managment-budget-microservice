# Expense Service

Gère les demandes et les montants déclarés. Decision Service reste responsable des allocations et des soldes.

## Démarrage local

Depuis le dossier Budget, configure le fichier `.env` à partir de `.env.example`, puis lance

~~~powershell
docker compose up -d expense-service-db
Set-Location expense-service
.\run-local.ps1
~~~

Le script utilise la base `expense_service` sur `localhost:5433`, l’utilisateur `expense_service_user` et le mot de passe `EXPENSE_DB_PASSWORD` du fichier racine. Un fichier `.env` dans ce dossier peut fournir les autres paramètres locaux.

## Tests

~~~powershell
.\mvnw.cmd test
.\run-local.ps1 -PostgresTest
~~~

Le premier test utilise H2. Le second active aussi le test PostgreSQL sur `expense_service_test`. Flyway y applique les migrations et le test annule l’insertion après vérification.

## Base de données

Flyway crée `expenses` avec `V1__create_expenses.sql`. Hibernate valide les correspondances au démarrage. Les champs d’allocation sont des copies locales des données de Decision Service. Les montants utilisent NUMERIC(19,3), les identifiants UUID et la colonne version permet le verrouillage optimiste.

L’adaptateur gRPC Audit est disponible en phase 6. Voir le [guide Docker](../README.md) pour la connexion pgAdmin.

## API REST — phase 3

Démarrer le service avec `.\run-local.ps1`. Les endpoints sont accessibles sur `http://localhost:8081`.

| Méthode | Chemin | Action |
|---|---|---|
| POST | /api/expenses | Créer une demande |
| GET | /api/expenses/{requestId} | Lire une demande |
| GET | /api/expenses?employeeId=emp-001 | Lister les demandes avec pagination |
| PATCH | /api/expenses/{requestId}/spending | Mettre à jour le montant dépensé |
| POST | /api/expenses/{requestId}/finalize | Déclarer le montant final |

Exemple PowerShell

~~~powershell
$body = @{
    projectId = "11111111-1111-1111-1111-111111111111"
    employeeId = "emp-001"
    title = "Formation"
    reason = "Participation à une conférence"
    requestedAmount = 400.125
    currency = "TND"
} | ConvertTo-Json

$expense = Invoke-RestMethod -Method Post -Uri "http://localhost:8081/api/expenses" -ContentType "application/json" -Body $body
$expense.requestId
Invoke-RestMethod -Uri "http://localhost:8081/api/expenses/$($expense.requestId)"
Invoke-RestMethod -Uri "http://localhost:8081/api/expenses?employeeId=emp-001&page=0&size=20"
~~~

Après réception d’une allocation active, envoyer `{"amount":75}` aux endpoints spending ou finalize. Les appels avant allocation ou après échéance retournent 409. Les données invalides retournent 400 et une demande inconnue retourne 404.

La phase 5 ajoutera la réception des allocations via Kafka. La phase 4 ajoutera la publication fiable via l’outbox. L’identité employeeId est fournie dans la requête pour le développement local. La propagation de l’identité depuis la Gateway reste à intégrer.


## Projet et liste des demandes

`projectId` est obligatoire à la création et contient un UUID de projet. La migration V2 conserve les anciennes lignes sans projet. Avant de modifier ces lignes, renseigner leur véritable identifiant de projet. La contrainte PostgreSQL s’applique aux nouvelles lignes et aux lignes modifiées.

La liste exige `employeeId` et retourne uniquement les demandes correspondant à cette valeur. Cette valeur fournie par le client ne prouve pas son identité. La restriction aux demandes de l’utilisateur connecté devra être reliée à l’identité authentifiée de la Gateway. Les endpoints individuels ne sont pas encore liés à cette identité.

## Outbox — phase 4

V3 crée `outbox_events`. Les créations et déclarations de dépenses écrivent leur événement dans la même transaction que la demande. Les états, tentatives et dates de reprise Kafka et Audit sont indépendants. Le publisher appelle les adaptateurs disponibles après validation de la transaction. L’adaptateur Kafka est branché. L’adaptateur Audit est branché au contrat gRPC local.

Après dix échecs, une destination passe à FAILED. Une reprise interne peut utiliser `OutboxDeliveryWorker.replayFailed` après résolution de la cause. Les événements sont conservés. La livraison peut être répétée après un arrêt entre l’accusé de réception et l’enregistrement local. Les destinataires doivent dédupliquer par eventId.

## Kafka — phase 5

Depuis Budget, démarrer PostgreSQL et Kafka avec docker compose up -d expense-service-db kafka. Depuis expense-service, lancer .\run-local.ps1 -KafkaTest pour les tests réels Kafka et PostgreSQL. Le test Kafka envoie des événements de décision simulés et vérifie la déduplication.

Les contrats et exemples figurent dans [docs/kafka-events.md](docs/kafka-events.md). Decision Service devra utiliser ces contrats pour participer aux échanges.

## Audit gRPC — phase 6

Le contrat, les paramètres et les règles de déduplication sont décrits dans [docs/audit-grpc.md](docs/audit-grpc.md). Le serveur Audit réel reste à implémenter dans son propre service. Les tests utilisent un serveur gRPC temporaire.

## Résilience Audit — phase 7

Le client applique un délai gRPC et un TimeLimiter de 3 secondes par tentative. Par défaut, une opération effectue au maximum 2 tentatives courtes, avec 200 ms entre les tentatives. Seules les erreurs transitoires sont réessayées immédiatement.

Le circuit breaker compte les opérations terminées après leurs reprises. Il ouvre le circuit à 50 % d’échecs après au moins 5 appels, sur une fenêtre de 10. Il autorise ensuite deux appels d’essai après 30 secondes. Le bulkhead limite à 4 les opérations Audit simultanées.

Un refus local du circuit breaker ou du bulkhead reporte la livraison de 5 secondes sans consommer une tentative durable. Les autres échecs sont enregistrés dans l’Outbox. Kafka conserve son propre état de livraison.

Les paramètres sont configurables dans application.yml sous audit.resilience et audit.grpc.deadline-ms. Les variables d’environnement correspondantes commencent par AUDIT_.

Les tests AuditResilienceTests couvrent les reprises, le délai, l’ouverture et la récupération du circuit, ainsi que la limite de concurrence.

## Essais Swagger et scénarios

Swagger UI est disponible à http://localhost:8081/swagger-ui.html après démarrage du service. Le [guide de parcours](docs/flow-scenarios.md) décrit les deux demandes, les événements simulés et les commandes pour les essais locaux.
