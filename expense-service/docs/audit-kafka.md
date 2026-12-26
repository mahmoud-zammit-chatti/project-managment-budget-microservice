# Contrat Audit Kafka — version 1

Expense Service et Decision Service publient leurs événements d’audit sur `audit.events.v1` après l’écriture de l’outbox dans leur propre transaction métier. Les deux services utilisent l’enveloppe `audit.entity-action.v1` décrite par le fixture partagé [`audit-event-v1.json`](../../integration-contracts/v1/audit-event-v1.json). Audit Service est un consommateur Kafka indépendant; son implémentation et sa base ne sont pas incluses dans ce dépôt.

L’enveloppe contient `eventId`, `eventType`, `eventVersion`, `entityType`, `entityId`, `action`, `projectId`, `actorId`, `actorRole`, `occurredAt`, `correlationId` et `details`. Les valeurs de `details` sont des chaînes afin de préserver une représentation stable des montants et identifiants.

## Livraison et reprise

- Chaque service conserve son outbox et publie de façon asynchrone; l’indisponibilité d’Audit Service ne bloque pas une transaction métier.
- La livraison est au moins une fois. Le consommateur Audit doit dédupliquer avec `eventId` et valider son offset après la persistance durable.
- Expense utilise `requestId` comme clé de ses messages d’audit. Decision utilise l’identifiant d’entité/agrégat (ou l’identifiant d’acteur si aucun identifiant d’entité n’est présent). Audit Service ne doit pas interpréter la clé comme un identifiant métier global.
- L’accusé du broker confirme uniquement l’acceptation par Kafka, pas la persistance par Audit Service. Le consommateur doit gérer les erreurs, les reprises et les dead-letter queues de son côté.
- Expense suit séparément l’état de livraison audit et permet à l’opérateur de remettre un événement en échec en file après correction. Decision conserve les événements non publiés dans son outbox pour une nouvelle tentative.

## Configuration

Expense utilise `AUDIT_KAFKA_TOPIC` (par défaut `audit.events.v1`) et `AUDIT_KAFKA_TIMEOUT_MS`. Decision utilise `AUDIT_KAFKA_TOPIC`, `AUDIT_KAFKA_PUBLISHER_ENABLED` et ses paramètres de polling/reprise décrits dans [`decision-service/.env.example`](../../decision-service/.env.example). Les clients hôte utilisent `localhost:9092`; les clients du réseau Compose utilisent `kafka:19092`.
