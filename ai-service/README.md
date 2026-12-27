# Budget AI Service

Application Spring Boot Java 21. La classe principale est `mahmoudrihem.budget.aiservice.AiServiceApplication`.

## Fonctionnement

Decision appelle `budget.ai.v1.AiService/RecommendCategory` en gRPC. Le contrat `src/main/proto/ai_service.proto` correspond à celui de Decision Service. La requête contient les identifiants de demande, projet et budget, le titre, la justification, les catégories candidates et la clé d’idempotence.

Le modèle recommande une catégorie de la liste. Le service vérifie l’identifiant et la confiance avant de renvoyer `category_id`, `confidence`, `model_version` et `explanation`. Le manager conserve la décision finale. Les recommandations réussies sont mises en cache en mémoire pendant au maximum une heure, avec une limite de 1 024 entrées. Le cache est perdu au redémarrage.

## Configuration

Les paramètres viennent de `Budget/.env`. Renseigne `AI_API_KEY` avec une clé du fournisseur choisi. Par défaut, `AI_API_BASE_URL` pointe vers Groq et `AI_MODEL` vaut `openai/gpt-oss-120b`. Pour une clé OpenRouter, utilise `https://openrouter.ai/api/v1` comme URL. Le fournisseur doit accepter les sorties JSON Schema strictes.

Les paramètres gRPC, le port HTTP de test et les délais sont également définis dans le fichier global. Le délai gRPC de Decision doit dépasser le délai du fournisseur. La configuration globale propose 15 secondes et un bail de travail de 180 secondes pour les lots de classification.

## Démarrer

Dans IntelliJ, ajoute `ai-service/pom.xml` comme projet Maven et sélectionne Java 21. Ouvre `AiServiceApplication.java`, puis lance `main()`. Dans **Run → Edit Configurations**, utilise le répertoire de travail `Budget/ai-service` pour charger `Budget/.env`.

Depuis PowerShell, depuis `Budget`

```powershell
cd ai-service
.\mvnw.cmd spring-boot:run
```

Maven génère les classes Java Protobuf et gRPC à partir du contrat. Si IntelliJ ne les reconnaît pas encore, recharge Maven ou lance `.\mvnw.cmd generate-sources` dans le dossier du service.

gRPC écoute par défaut sur `127.0.0.1:6566`. L’API HTTP locale de test écoute sur `127.0.0.1:8084`. La propriété `AI_MANUAL_HTTP_ENABLED=false` retire la route de test. Decision utilise exclusivement gRPC.

## Test manuel

Ouvre http://localhost:8084/swagger-ui/index.html ou envoie un POST JSON à `http://localhost:8084/test/recommend-category`.

```json
{
  "request_id": "11111111-1111-4111-8111-111111111111",
  "project_id": "22222222-2222-4222-8222-222222222222",
  "budget_id": "33333333-3333-4333-8333-333333333333",
  "title": "Formation Python",
  "reason": "Participation à une conférence de développement",
  "categories": [
    {"category_id": "44444444-4444-4444-8444-444444444444", "name": "Formation"},
    {"category_id": "55555555-5555-4555-8555-555555555555", "name": "Matériel"}
  ],
  "idempotency_key": "11111111-1111-4111-8111-111111111111"
}
```

Utilise une nouvelle clé si tu modifies une requête déjà traitée. Un appel réel utilise la clé API et peut être facturé.

## Tests

```powershell
.\mvnw.cmd clean test
```

Les tests utilisent un fournisseur simulé et vérifient le contrat gRPC, la validation et l’adaptateur HTTP.
