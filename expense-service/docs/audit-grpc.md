# Contrat gRPC Audit — v1

Le contrat source est [audit.proto](../src/main/proto/audit.proto). Maven génère les classes Java et le stub gRPC. Audit Service doit implémenter le service budget.audit.v1.AuditService et la méthode RecordEvent.

## Accusés

Audit Service enregistre durablement l’événement avant de répondre RECORDED. Une nouvelle livraison du même event_id doit retourner ALREADY_RECORDED avec cet identifiant. Le stockage côté Audit doit garantir l’unicité de event_id. Un identifiant réutilisé pour un contenu différent doit être signalé comme erreur.

Expense Service valide l’identifiant et le statut de la réponse. Un échec gRPC, un accusé invalide ou un délai dépassé laisse la livraison Audit en attente de reprise. Les accusés Kafka et Audit restent indépendants.

Le montant est une chaîne décimale afin de préserver sa précision. Les champs project_id, allocation_id et amount sont facultatifs. timestamp est un google.protobuf.Timestamp. Les valeurs event_type correspondent aux noms de EventType de l’Outbox.

## Configuration locale

Les variables AUDIT_GRPC_HOST et AUDIT_GRPC_PORT définissent l’adresse du service. Les valeurs par défaut sont localhost et 9090. AUDIT_GRPC_DEADLINE_MS vaut 3000 par défaut.

La connexion actuelle utilise un transport en clair pour le développement local. La configuration de transport pour un déploiement partagé reste à définir avec Audit Service.

## Vérification

Les tests Maven démarrent un serveur gRPC local temporaire. Ils vérifient les accusés, la déduplication simulée, les délais et le suivi indépendant des deux destinations. Le véritable Audit Service devra appliquer le contrat et conserver son historique dans sa propre base.

## Résilience gRPC

La phase 7 ajoute Resilience4j autour des appels Audit. Le délai s’applique par tentative. Une fois les reprises courtes épuisées, l’Outbox planifie la prochaine livraison. Voir le README de Expense Service pour les valeurs et paramètres.
