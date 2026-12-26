# Contrats Kafka — version 1

La référence partagée est dans [`integration-contracts/v1`](../../integration-contracts/v1/README.md). Les événements sont des objets JSON UTF-8, les identifiants sont des UUID et `occurredAt` est en ISO-8601 UTC. Expense et Decision conservent leurs propres bases, inbox et outbox.

## Événements publiés par Expense

| Topic | `eventType` |
|---|---|
| `expense.request.submitted.v1` | `expense.request.submitted.v1` |
| `expense.allocation-events.v1` | `expense.allocation.spending-updated.v1`, `expense.allocation.final-amount-submitted.v1` |
| `expense.lifecycle.v1` | Notifications de cycle de vie après application d’un résultat Decision. |

Les champs communs sont `eventId`, `requestId`, `projectId`, `allocationId`, `eventType`, `eventVersion`, `occurredAt`, `actorId`, `employeeId`, `correlationId`, `amount`, `currency`, `title`, `reason` et `requestedAmount` selon le type. Une soumission du montant final contient aussi un `submissionId` unique; Decision doit le renvoyer dans son résultat. Les exemples sérialisés canoniques sont [`expense-submitted-v1.json`](../../integration-contracts/v1/expense-submitted-v1.json), [`expense-spending-updated-v1.json`](../../integration-contracts/v1/expense-spending-updated-v1.json) et [`expense-final-submitted-v1.json`](../../integration-contracts/v1/expense-final-submitted-v1.json).

## Résultats consommés depuis Decision

Le topic canonique est `expense.decisions.v1`. `eventType` identifie l’approbation/rejet de demande, la création/expiration/libération d’allocation ou l’approbation/rejet du montant final. Les événements incluent les identifiants requis par leur transition; une approbation initiale inclut `allocationId`, et un résultat de montant final inclut `submissionId`, `allocationId`, `employeeId`, `correlationId`, `outcome`, `finalAmount` et `currency`.

Les anciens topics `expense.request.approved.v1`, `expense.request.rejected.v1`, `allocation.created.v1`, `allocation.expired.v1` et `allocation.unused-released.v1` restent acceptés par Expense pour compatibilité. Les nouveaux producteurs doivent utiliser le topic canonique. Le fixture d’approbation avec `allocationId` est [`decision-approved-v1.json`](../../integration-contracts/v1/decision-approved-v1.json); celui du résultat final se trouve dans [`decision-final-approved-v1.json`](../../integration-contracts/v1/decision-final-approved-v1.json).

## Livraison, ordre et reprise

- Les événements métier sont partitionnés par `requestId`. Le producteur réutilise le même `eventId` lors des reprises; Expense enregistre la déduplication et la mise à jour d’état dans une transaction avec tout nouvel événement outbox.
- La livraison est au moins une fois. Les consommateurs sont idempotents par `eventId` et vérifient les transitions d’état et les identifiants de corrélation.
- Un résultat reçu avant la création locale de la demande, ou un événement d’allocation reçu avant son allocation, est stocké durablement pour réconciliation; un DLT n’est pas le mécanisme de reprise des prérequis retardés.
- Les erreurs permanentes ou les tentatives Kafka épuisées sont envoyées vers le DLT configuré. L’opérateur inspecte la cause, corrige puis rejoue/réconcilie le message; les reprises ne doivent pas changer l’`eventId`.
- L’ordre est garanti par agrégat seulement si les événements partagent le même topic/partition et que la publication du précédent n’est pas dépassée. Les consommateurs doivent aussi valider l’état, car des topics distincts peuvent être livrés dans un ordre différent.
