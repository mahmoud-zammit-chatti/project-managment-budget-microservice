# Budget

## Démarrer PostgreSQL avec Docker

Depuis le dossier Budget, ouvre PowerShell et vérifie Docker Desktop.

~~~powershell
docker --version
docker compose version
~~~

Copie le modèle de configuration une seule fois.

~~~powershell
Copy-Item .env.example .env
~~~

Ouvre `.env` et remplace `replace_with_local_password` par un mot de passe local composé de lettres et de chiffres. Ce fichier est ignoré par Git et reste en texte clair.

Démarre la base.

~~~powershell
docker compose up -d expense-service-db
docker compose ps
~~~

Le premier démarrage télécharge l’image PostgreSQL et crée `expense_service` et `expense_service_test`. Le volume conserve les données après l’arrêt.

## Connexion pgAdmin

Dans pgAdmin, clic droit sur **Servers** → **Register** → **Server**.

Dans **General**, choisis un nom comme `Budget Expense DB`.

Dans **Connection**, renseigne

| Champ | Valeur |
|---|---|
| Host name/address | localhost |
| Port | 5433 |
| Maintenance database | expense_service |
| Username | expense_service_user |
| Password | Valeur de EXPENSE_DB_PASSWORD dans .env |

Clique sur **Save**. Ouvre **Databases → expense_service → Schemas → public → Tables**. Les tables apparaîtront après le démarrage de Spring Boot ou des tests sur la base concernée.

Si pgAdmin tourne lui-même dans un conteneur du même réseau Compose, utilise `expense-service-db` comme hôte et `5432` comme port.

## Expense Service

Depuis Budget

~~~powershell
Set-Location expense-service
.\run-local.ps1 -PostgresTest
.\run-local.ps1
~~~

La première commande exécute les tests sur `expense_service_test`. La seconde démarre l’application sur le port 8081.

## Commandes utiles

Depuis Budget

~~~powershell
docker compose logs -f expense-service-db
docker compose stop expense-service-db
docker compose up -d expense-service-db
~~~

`docker compose down` retire les conteneurs et conserve les volumes. Évite `down -v` si tu veux conserver les données.

## Autres services

Ajoute un service Compose et un volume distincts par base, avec un nom et un mot de passe propres. Attribue un port hôte libre à chaque base, par exemple 5434 pour Decision Service. Les conteneurs peuvent utiliser leur port interne 5432.

Les scripts d’initialisation PostgreSQL s’exécutent uniquement sur un volume vide. Modifier le mot de passe dans `.env` après initialisation ne modifie pas celui de la base existante.

## Kafka

Depuis Budget

~~~powershell
docker compose up -d expense-service-db kafka
docker compose ps
Set-Location expense-service
.\run-local.ps1 -KafkaTest
~~~

Kafka écoute sur localhost:9092 depuis Windows et kafka:19092 depuis les conteneurs du même réseau Compose. Les données sont conservées dans un volume Docker. Les contrats sont décrits dans [Kafka](expense-service/docs/kafka-events.md).
