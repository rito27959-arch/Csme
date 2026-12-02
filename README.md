# CSME ERP

ERP de gestion commerciale multi-entreprises : application de bureau Windows **JavaFX + AtlantaFX (thème Cupertino, inspiré de macOS)**, API centrale **Spring Boot**, base **PostgreSQL** avec isolation des entreprises garantie par la base elle-même.

> Version 1.0.0 — application complète : tous les modules métier du cahier des charges, en mode « tout-en-un » (serveur et base de données intégrés au poste) ou connectée à un serveur partagé.

---

## Architecture

```
┌───────────────────────────────┐   HTTPS · REST · JSON   ┌──────────────────────────────┐
│  csme-desktop  (Windows)      │ ──────────────────────▶ │  csme-server  (cloud)        │
│  JavaFX 21 + AtlantaFX        │   jeton JWT 15 min      │  Spring Boot 3.5 · Java 21   │
│  MVVM · aucun accès à la base │ ◀────────────────────── │  sécurité · règles · audit   │
└───────────────────────────────┘                         └──────────────┬───────────────┘
                 ▲                                                       │ JPA / Flyway
                 │ csme-shared : DTO, permissions, routes                │
                 └───────────────────────────────────────────────────────▼
                                                        ┌──────────────────────────────┐
                                                        │  PostgreSQL 16               │
                                                        │  Row Level Security par      │
                                                        │  entreprise (company_id)     │
                                                        └──────────────────────────────┘
```

| Module | Rôle | Dépendances |
|---|---|---|
| `csme-shared` | Contrats partagés : DTO, permissions `MODULE:ACTION`, rôles prédéfinis, routes | aucune |
| `csme-server` | API : `domain` (entités, règles) · `application` (cas d'usage) · `infrastructure` (persistance, sécurité) · `api` (contrôleurs) · `tenancy` (isolation) | shared |
| `csme-desktop` | Client lourd : connexion, coque, tableau de bord métier, ventes, clients, caisse, marketing et CRM, achats, fournisseurs, produits, stocks, finances, comptabilité, rapports, RH et paie, patrimoine, productivité, organisation, utilisateurs, rôles, audit, paramètres | shared |

Les règles d'architecture (le domaine ne dépend de rien, les contrôleurs ne touchent jamais la persistance) sont vérifiées à chaque build par **ArchUnit**.

### Isolation multi-entreprises — deux verrous indépendants

1. **Application** : l'entreprise courante vient uniquement de la revendication `cid` du jeton signé, jamais d'un paramètre client. Chaque requête filtre par `company_id`, et une entité ne peut pas être écrite pour une autre entreprise (garde `@PrePersist`).
2. **Base de données** : chaque table métier est protégée par une politique **PostgreSQL Row Level Security** (`FORCE ROW LEVEL SECURITY`). L'API se connecte avec un rôle `csme_app` non propriétaire et non superutilisateur ; pour chaque connexion empruntée au pool, elle positionne `app.company_id`. Même un `findAll()` sans filtre ne renvoie que les lignes de l'entreprise.

La portée « système » (contournement RLS) n'est accessible que par `SystemTransactions`, utilisé pour la connexion et les opérations du super administrateur. Le test `TenantIsolationIT` prouve les deux verrous à chaque commit.

### Sécurité

- Mots de passe hachés **BCrypt** (encodeur délégant, migrable vers Argon2).
- Jeton d'accès **JWT HS256 de 15 min** ; jeton de rafraîchissement opaque de 12 h, stocké **haché (SHA-256)**, **rotation** à chaque usage, **réutilisation détectée** → toute la famille est révoquée.
- **Verrouillage** après 5 échecs (15 min), message d'erreur générique, temps de réponse égalisé pour les comptes inconnus.
- Permissions **module × action** vérifiées **côté serveur** sur chaque point d'entrée (refus par défaut ; un test échoue si un point d'entrée n'a pas d'annotation de sécurité).
- **Journal d'audit** immuable : l'API n'a que `SELECT, INSERT` sur `audit_logs`. Valeurs avant/après, acteur, entreprise, IP, résultat. Les refus d'accès sont journalisés.
- **Pas d'élévation de privilèges** : on ne peut accorder (à un rôle ou à un compte) que des permissions que l'on possède ; impossible de se retirer son propre droit de gérer les rôles ; le rôle « Directeur général » est verrouillé.
- Erreurs sans trace technique (référence à rechercher dans les journaux serveur).
- Client : HTTPS obligatoire hors poste local, jetons en mémoire uniquement.

---

## Installation sur un poste Windows (mode local « tout-en-un »)

1. Téléchargez l'installateur `CSME-ERP-installateur.msi` (ou la version portable `.zip`) depuis la page *Releases* du dépôt.
2. Lancez **CSME ERP**. Au premier démarrage, l'application crée sa base de données sur cet ordinateur (quelques secondes).
3. L'**assistant de bienvenue** demande le nom de votre entreprise, sa devise et son pays, puis votre nom, votre adresse électronique et votre mot de passe : vous devenez le directeur général, avec tous les droits, et la session s'ouvre.
4. Aux lancements suivants, connectez-vous avec cette adresse et ce mot de passe.

Rien d'autre à installer : Java, le serveur et PostgreSQL sont inclus. Les données sont dans `%LOCALAPPDATA%\CSME ERP` :

| Élément | Emplacement |
|---|---|
| Base de données | `database\` |
| Journaux | `logs\csme-server.log` |
| Secrets de l'installation (mots de passe de la base, clé des sessions) | `secrets.properties` — ne pas supprimer ni partager |

La base n'écoute que sur cet ordinateur et exige un mot de passe ; le serveur applique la même isolation par entreprise (Row Level Security) qu'en hébergement. Pour **sauvegarder**, fermez l'application et copiez le dossier `CSME ERP` entier.

Pour utiliser plutôt un serveur partagé, indiquez son adresse dans `%APPDATA%\CSME ERP\config.properties` (`server.url=https://…`) : l'application s'y connecte alors au lieu de démarrer son serveur local.

## Modules métier

| Domaine | Ce que fait l'application |
|---|---|
| **Ventes** | Devis → commande → facture (numérotation continue à la validation : `FAC-2026-0001`), remises par ligne et globale, taxes par ligne, échéances, encaissements totaux ou partiels, vente comptoir avec rendu de monnaie, avoirs de retour (remise en stock facultative, remboursement du trop-perçu), annulation motivée (le stock et la comptabilité sont contre-passés, le numéro est conservé), plafond de crédit client, impression des documents, commerciaux avec objectifs mensuels et commissions |
| **Clients / CRM** | Fiches clients (particuliers, entreprises), encours, chiffre d'affaires, plafond de crédit ; pipeline des opportunités en colonnes (glisser-déposer), un prospect gagné devient client automatiquement |
| **Caisse** | Caisses par agence, ouverture avec fond de caisse, encaissements, décaissements, retraits, apports, clôture avec comparaison théorique / compté et justification de l'écart, totaux par moyen de paiement, historique |
| **Achats** | Demande d'achat → approbation → bon de commande → réceptions partielles (entrée en stock, coût moyen pondéré) → facture fournisseur → règlements → retours fournisseurs |
| **Produits** | Référence automatique ou saisie, code-barres unique, catégories, marque, unité, prix d'achat et de vente, marge, taxe, seuil d'alerte, services non stockés, archivage, duplication |
| **Stocks** | Entrepôts rattachés aux agences, niveaux par entrepôt, entrées, sorties, produits abîmés ou périmés (motif obligatoire), transferts atomiques, inventaires (les écarts deviennent des ajustements), historique immuable (produit, quantité, entrepôt, type, date, utilisateur, document, motif), valorisation, stock négatif bloqué sauf politique contraire |
| **Finances** | Trésorerie (caisse, banque, mobile money), flux sur 6 mois, dépenses par catégorie payées et comptabilisées immédiatement, budgets annuels avec consommation, comptes bancaires, mouvements du relevé, rapprochement, balances âgées clients et fournisseurs |
| **Comptabilité** | Plan comptable inspiré du SYSCOHADA (modifiable), écritures automatiques (ventes, achats, caisse, banque, paie), écritures manuelles équilibrées, grand livre, balance, compte de résultat, bilan, clôture mensuelle des périodes (aucune écriture possible ensuite), écritures jamais modifiées ni supprimées : contre-passation |
| **Rapports** | Chiffre d'affaires par mois, marge brute, panier moyen, meilleurs produits et clients, ventes par commercial, par catégorie, encaissements par moyen de paiement, export CSV pour Excel |
| **Ressources humaines** | Dossiers du personnel, contrats (CDI, CDD, stage…), demandes de congé en jours ouvrés avec solde, décision motivée, paie mensuelle : bulletins calculés avec vos taux, primes et retenues, validation comptabilisée, acquisition des congés |
| **Patrimoine** | Véhicules, matériel, informatique, bâtiments, terrains : valeur nette (amortissement linéaire), affectation à une agence ou un employé, entretiens et incidents avec leur coût, sortie du patrimoine |
| **Marketing** | Campagnes (SMS, réseaux sociaux, radio, salons…) avec budget, dépense, audience, opportunités générées et chiffre d'affaires gagné |
| **Productivité** | Tâches de l'équipe en colonnes « À faire / En cours / Terminé », priorités, échéances, responsables |

Chaque module applique les permissions `module × action` du rôle de l'utilisateur, côté serveur comme dans l'interface ; chaque opération sensible est inscrite au journal d'audit.

## Interface

Conçue selon les codes des applications Apple :

- **Typographie Inter** (licence SIL OFL, incluse dans `csme-desktop/src/main/resources/com/csme/desktop/fonts`), grands titres de page.
- **Barre latérale à tuiles colorées**, comme Réglages sur iOS ; les modules pas encore livrés sont repliés.
- **Tableau de bord** : liste « Prise en main » tant que l'entreprise n'est pas configurée, alertes cliquables, actions rapides.
- **États vides explicatifs**, bannières de confirmation, avatars, double-clic pour modifier, menu « … » sur chaque ligne.
- **Mode clair / sombre** mémorisé ; la dernière adresse de connexion est proposée.

### Raccourcis clavier

| Raccourci | Action |
|---|---|
| `Ctrl` + `K` | Recherche universelle : aller à une page ou lancer une action |
| `Ctrl` + `N` | Créer (nouvel utilisateur, nouvelle agence…) sur la page courante |
| `Ctrl` + `F` | Rechercher dans la page |
| `Ctrl` + `R` ou `F5` | Actualiser |
| `Ctrl` + `1` … `9` | Aller directement à une rubrique |
| `Entrée` / `Échap` | Valider / fermer la fenêtre ouverte |

## Démarrer en développement

Prérequis : **JDK 21**, **Maven 3.9+**, **Docker** (ou un PostgreSQL 16 local).

```bash
# 1. Base de données (crée csme, csme_test et les rôles csme_owner / csme_app)
docker compose up -d

# 2. API — les migrations Flyway s'appliquent au démarrage
export CSME_DB_APP_PASSWORD=csme_app_dev
export CSME_DB_OWNER_PASSWORD=csme_owner_dev
export CSME_JWT_SECRET="$(openssl rand -base64 48)"
export CSME_BOOTSTRAP_ADMIN_EMAIL=admin@votre-domaine.com
export CSME_BOOTSTRAP_ADMIN_PASSWORD='ChoisissezUnMotDePasse1'
mvn -pl csme-server -am spring-boot:run

# 3. Application de bureau (autre terminal)
mvn -pl csme-desktop -am javafx:run
```

Connectez-vous avec le super administrateur, créez une entreprise (« Entreprises » → « Nouvelle entreprise ») : ses 12 rôles prédéfinis et son directeur général sont créés automatiquement. Connectez-vous ensuite avec ce directeur général.

### Tests

```bash
mvn verify          # unitaires + intégration (PostgreSQL requis, base csme_test)
mvn test            # unitaires seulement
```

## Configuration

### API (variables d'environnement)

| Variable | Rôle | Défaut |
|---|---|---|
| `CSME_DB_URL` | URL JDBC | `jdbc:postgresql://localhost:5432/csme` |
| `CSME_DB_APP_USER` / `CSME_DB_APP_PASSWORD` | rôle d'exécution (RLS appliquée) | `csme_app` / — |
| `CSME_DB_OWNER_USER` / `CSME_DB_OWNER_PASSWORD` | rôle des migrations | `csme_owner` / — |
| `CSME_JWT_SECRET` | secret de signature, **≥ 32 octets** (le serveur refuse de démarrer sinon) | — |
| `CSME_BOOTSTRAP_ADMIN_EMAIL` / `_PASSWORD` | création du premier super administrateur | — |
| `CSME_REPORTING_TIME_ZONE` | fuseau des statistiques journalières | `UTC` |
| `PORT` | port HTTP | `8080` |

En production, l'API est placée derrière un proxy TLS (HTTPS) ; `server.forward-headers-strategy=framework` conserve l'IP réelle du client dans l'audit.

### Client Windows

Adresse du serveur, par ordre de priorité : `-Dcsme.server.url=…`, variable `CSME_SERVER_URL`, fichier `%APPDATA%\CSME ERP\config.properties` (`server.url=https://erp.exemple.com`), sinon `http://localhost:8080`.

## Intégration continue

`.github/workflows/ci.yml` :

1. **Tests serveur** sur Ubuntu avec un vrai PostgreSQL 16 (unitaires, intégration, isolation, architecture).
2. **Build Windows** sur `windows-latest` : compilation du client, puis `jpackage` produit un **installateur `.msi`** et une **version portable `.zip`** (artefact `csme-erp-windows`).
3. **Publication** : pousser un tag `vX.Y.Z` crée une Release GitHub avec l'installateur et le jar serveur.

## Avancement

| Phase | Contenu | État |
|---|---|---|
| 1 | Solution, modules, dépendances, modèle initial, migrations | ✅ |
| 2 | Interface principale : coque, navigation, tableaux de bord, thème clair/sombre | ✅ |
| 3 | Authentification : connexion, rafraîchissement, déconnexion, changement de mot de passe, verrouillage | ✅ |
| 4 | Entreprises et agences | ✅ entreprises (plateforme), informations générales, agences, départements rattachés aux agences |
| 5 | Utilisateurs et permissions | ✅ utilisateurs (rôles, agences, département, historique de connexion), rôles personnalisables, matrice module × action |
| 6 | Ressources humaines : personnel, contrats, congés, paie | ✅ |
| 7 | Clients et fournisseurs, CRM (opportunités, conversion des prospects) | ✅ |
| 8 | Produits, catégories, codes-barres, prix, seuils | ✅ |
| 9 | Stocks : entrepôts, mouvements, transferts, inventaires, alertes, valorisation | ✅ |
| 10 | Achats : demandes, commandes, réceptions, factures, règlements, retours | ✅ |
| 11 | Ventes : devis, commandes, factures, encaissements, avoirs, commerciaux | ✅ |
| 12 | Caisse et moyens de paiement | ✅ |
| 13 | Finances et comptabilité | ✅ |
| 14 | Patrimoine | ✅ |
| 15 | Marketing et productivité | ✅ |
| 16 | Rapports et tableau de bord métier | ✅ |

### Hypothèses à confirmer par CSME

- **Rôles prédéfinis** : leurs permissions par défaut (voir `DefaultRoles`) sont une proposition raisonnable, modifiable par entreprise.
- **Politique de mot de passe** : 10 caractères minimum, lettres et chiffres.
- **Durées** : session 15 min renouvelée automatiquement, reconnexion après 12 h, verrouillage 15 min après 5 échecs.
- **Changement de permissions** : appliqué aux utilisateurs concernés à leur prochain renouvellement de session (15 min au plus).
- **Paramètres** : le code, la devise et le pays de l'entreprise ne sont pas modifiables après création ; les postes restent un champ texte jusqu'au module RH (phase 6).
- **Tableau de bord** : tous les chiffres viennent des documents validés et des écritures — aucun chiffre fictif n'est affiché.
- **Taxes et paie** : aucun taux légal n'est imposé ; la taxe se règle par produit (modifiable sur chaque ligne), les taux de cotisation et d'impôt dans « Paramètres de paie ».
- **Plan comptable** : proposé à partir du SYSCOHADA révisé, complétable par l'entreprise ; les comptes utilisés par les écritures automatiques sont 411, 401, 701/706, 601, 4431, 4452, 571, 521, 551, 661, 664, 422, 431, 447.
- **Valorisation des stocks** : au coût moyen pondéré, recalculé à chaque réception fournisseur.
- Aucune devise, taux fiscal ou plan comptable n'est imposé : la devise et le pays sont saisis à la création de l'entreprise.
