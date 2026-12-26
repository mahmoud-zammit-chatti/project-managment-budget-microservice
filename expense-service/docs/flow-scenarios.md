# Guide de validation du flux Expense–Decision

## Préparer l’environnement

Depuis la racine du dépôt, copier `.env.example` vers `.env`, définir des mots de passe locaux pour les deux bases, puis démarrer l’infrastructure avec `docker compose up -d`. Les applications restent indépendantes : Expense écoute sur le port `8081`, Decision sur `8082`; le service d’IA gRPC est externe à ce dépôt.

Pour un essai sans fournisseur d’IA, désactiver le dispatch avec `AI_CLASSIFICATION_DISPATCH_ENABLED=false`. Les identités locales sont des aides de développement et ne remplacent pas une authentification de production. Expense utilise l’identité authentifiée pour ses opérations employé; les managers appellent Decision Service directement.

## Parcours métier

1. L’employé soumet une demande à Expense Service (`POST /api/expenses`). La demande et son événement outbox sont enregistrés dans la même transaction et le statut reste `PENDING_DECISION` jusqu’au résultat de Decision.
2. Expense publie `expense.request.submitted.v1`; Decision consomme l’événement, prépare la revue et expose celle-ci au manager dans son API. L’approbation publie un événement sur `expense.decisions.v1` avec l’`allocationId` créé par Decision; Expense met à jour son état à la réception.
3. Après allocation, l’employé met à jour son montant dépensé avec `PATCH /api/expenses/{requestId}/spending`. Expense envoie les mises à jour à Decision sur `expense.allocation-events.v1`.
4. L’employé envoie le montant final avec `POST /api/expenses/{requestId}/finalize`. Expense publie une soumission portant un `submissionId` unique et reste en attente de revue. Decision publie l’approbation ou le rejet sur `expense.decisions.v1`; Expense clôture seulement après approbation et autorise une correction après rejet.
5. Decision reste l’autorité pour l’allocation, l’expiration et la libération du solde inutilisé. Les deux services publient l’audit de manière asynchrone sur `audit.events.v1`.

## Validation technique

- Exécuter `mvn test` dans chaque module avec sa base de données disponible. Les tests PostgreSQL et Kafka d’Expense sont opt-in avec `RUN_POSTGRES_TESTS=true` et `RUN_KAFKA_TESTS=true`.
- Comparer les messages sérialisés aux fixtures versionnés dans [`integration-contracts/v1`](../../integration-contracts/v1/README.md); ils vérifient les noms de topics, versions, identifiants, clés et champs requis.
- Vérifier les doublons, les événements reçus avant leurs prérequis, les DLT, le rejeu opérateur, les erreurs de devise et les corrections après rejet final.

Ce guide décrit le parcours attendu; le fournisseur d’IA et Audit Service sont externes et doivent être disponibles pour valider ces intégrations en exécution.
