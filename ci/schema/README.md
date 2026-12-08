# Schéma de test versionné

Ces fichiers reconstituent, dans un SQL Server vierge, le schéma dont la suite de tests a
besoin. Ils sont consommés par `.github/workflows/ci.yml`, qui monte une base éphémère à
chaque *pull request*.

Le socle ne bouge pas au fil des lots : `010_tables.sql`, `020_foreign_keys.sql` (passe séparée, pour
s'affranchir de l'ordre de création) et `030_triggers.sql` sont générés (voir « Régénérer ») ;
`040_seed_reference.sql` et `050_views.sql` sont écrits à la main.

Le CI applique **tous** les `ci/schema/*.sql` triés par nom (ordre `C`) : un nouveau fichier n'a pas à être
ajouté à `ci.yml`, ni à ce README.

### Nommage des fichiers d'un lot

Un lot qui crée ou complète des tables livre deux fichiers, le second même vide :

- `NNN_<lot>_tables.sql` — tables et colonnes, idempotent (`IF OBJECT_ID(…) IS NULL`), applicable aussi à `yesRemsTest` ;
- `NNN+1_<lot>_fk.sql` — leurs clés étrangères, avec les noms et actions de suppression de production ; idempotent.

`NNN` est pair et pris au-dessus du plus grand numéro présent quand le lot est coupé. Deux lots parallèles sur le même
numéro ne se gênent pas : `<lot>` distingue les fichiers, et des lots indépendants n'ont pas d'ordre entre eux. Ce que
crée un fichier et la spec qui le justifie se lisent dans son en-tête et dans `FEATURE-<lot>.md`, pas ici.

## Pourquoi le schéma de production plutôt que `yesRemsTest`

`yesRemsTest`, la base locale contre laquelle la suite tourne historiquement, **n'est pas une
copie de production** : elle a été bâtie à la main et ne contient que les tables mappées. Sur
ce même sous-ensemble de tables, l'écart mesuré était le suivant :

| | `yesRemsTest` | production |
|---|---|---|
| Tables | 79 | 462 (165 dans le périmètre ci-dessous) |
| Clés étrangères | 116 | 295, dont 97 sortent des 79 tables |
| Triggers | 0 | 2 sur `ComFolder` |

Cette dérive est un mode de panne récurrent du projet : un test passe en local et le
comportement diffère en production. Reconstituer le schéma de production en CI la supprime,
au prix d'un CI plus strict que la base locale — c'est l'objectif, pas un effet de bord.

## Périmètre : pourquoi 165 tables et pas 462

La graine est l'ensemble des tables mappées par une entité JPA (78), plus
`AppFileMigrationFailure` (table d'outillage de migration, sans entité). On y ajoute la
**fermeture transitive des clés étrangères** : toute table pointée par une table déjà retenue,
sinon les contraintes ne peuvent pas être créées.

Sont volontairement exclus :

- **215 des 216 vues.** L'exception est `ComSaleProspectionView`, mappée depuis la feature
  « vues legacy — fiche prospection » par une entité JPA `@Immutable` en lecture seule ; elle
  vit dans `050_views.sql` avec les deux tables qu'elle lit et qui n'entrent dans aucune
  fermeture de clés étrangères (`AdmAlertData`, `AdmParamsInteger`). Toutes les autres restent
  hors périmètre — et `ComActionMessageView` a été explicitement écartée après mesure : 30 s
  pour une seule ligne. Voir `instructions/FEATURE-vues-legacy-prospection.md` ;
- **les procédures stockées, fonctions et le type table `WorkingOutType`** — jamais appelés ;
- **les données**, hormis le semis documenté ci-dessous ;
- **les utilisateurs, rôles et filegroups** — propres à l'installation.

## Le semis, et sa limite

`040_seed_reference.sql` ne contient qu'**une ligne** : la `StrEntity` « ComFolder », la
définition de workflow des dossiers de vente. Les fixtures créent des `StrStatus` en
renseignant `StrConfigEntityId` avec la constante `StatutDossier.CONFIG_ENTITY_ID` ; sans sa
ligne parente, la contrainte `StrStatus__StrConfigEntity_FK1` rejette chacun de ces `INSERT`.

Tout le reste du référentiel est construit par les tests eux-mêmes. En particulier la nature
physique exigée par `StkItemType`/`StkItemCategory` est fournie par
`FixtureReferentielStk.natureParDefaut()`, qui **crée la ligne si elle est absente** au lieu de
la supposer semée — c'est ce qui permet à la suite de tourner indifféremment contre cette base
reconstituée et contre `yesRemsTest`.

## Régénérer

Depuis une base au schéma de référence (ici `yesRemsProd`), sur un poste où le module
PowerShell `SqlServer` est installé. Le script calcule la fermeture, puis produit les trois
fichiers générés en trois passes SMO ; `040_seed_reference.sql` n'est jamais régénéré.

```powershell
Import-Module SqlServer
$conn = New-Object Microsoft.SqlServer.Management.Common.ServerConnection
$conn.ServerInstance = "localhost,49687"
$conn.LoginSecure = $false; $conn.Login = "<user>"; $conn.Password = "<pwd>"
$conn.TrustServerCertificate = $true
$db = (New-Object Microsoft.SqlServer.Management.Smo.Server($conn)).Databases["yesRemsProd"]
# … voir l'historique Git de ce fichier pour le script complet (calcul de fermeture + 3 passes)
```

Points à ne pas perdre en régénérant :

- `NoFileGroup`, `Permissions = $false`, `ExtendedProperties = $false` ;
- **les clés étrangères dans un fichier séparé** — sinon l'ordre de création des tables
  devient contraignant et le script casse au premier cycle (`StkItem` s'auto-référence) ;
- un `GO` après chaque objet : `CREATE TRIGGER` doit ouvrir son propre lot.

Après régénération, valider **avant de committer** : appliquer les quatre fichiers sur une base
neuve, puis lancer `./mvnw test` avec `SPRING_DATASOURCE_URL` pointant dessus.

## Base locale `yesRemsTest`

Tables lues en SQL natif par la vente et absentes de `yesRemsTest` (une commande par table, idempotentes) :

```powershell
sqlcmd -S localhost,49687 -U <user> -P <pwd> -d yesRemsTest -C -I -b -Q "IF OBJECT_ID('dbo.SynFolder', 'U') IS NULL CREATE TABLE dbo.SynFolder (PKey uniqueidentifier NOT NULL PRIMARY KEY, Code nvarchar(255) NULL, Description nvarchar(255) NULL, ComFolderId uniqueidentifier NULL, StrStatusId uniqueidentifier NULL)"
sqlcmd -S localhost,49687 -U <user> -P <pwd> -d yesRemsTest -C -I -b -Q "IF OBJECT_ID('dbo.StlDocument', 'U') IS NULL CREATE TABLE dbo.StlDocument (PKey uniqueidentifier NOT NULL PRIMARY KEY, Code nvarchar(255) NULL, Description nvarchar(255) NULL, DocType nvarchar(255) NULL, DocDate datetime NULL)"
sqlcmd -S localhost,49687 -U <user> -P <pwd> -d yesRemsTest -C -I -b -i "ci/schema/060_interop_vente.sql"
sqlcmd -S localhost,49687 -U <user> -P <pwd> -d yesRemsTest -C -I -b -i "ci/schema/120_terrains_tables.sql"
sqlcmd -S localhost,49687 -U <user> -P <pwd> -d yesRemsTest -C -I -b -i "ci/schema/138_prospections-terrain_tables.sql"
sqlcmd -S localhost,49687 -U <user> -P <pwd> -d yesRemsTest -C -I -b -i "ci/schema/144_champs-specifiques_tables.sql"
sqlcmd -S localhost,49687 -U <user> -P <pwd> -d yesRemsTest -C -I -b -i "ci/schema/145_champs-specifiques_fk.sql"
sqlcmd -S localhost,49687 -U <user> -P <pwd> -d yesRemsTest -C -I -b -i "ci/schema/146_commissions_tables.sql"
sqlcmd -S localhost,49687 -U <user> -P <pwd> -d yesRemsTest -C -I -b -i "ci/schema/148_taches-referentiels_tables.sql"
sqlcmd -S localhost,49687 -U <user> -P <pwd> -d yesRemsTest -C -I -b -i "ci/schema/155_email-historique_tables.sql"
sqlcmd -S localhost,49687 -U <user> -P <pwd> -d yesRemsTest -C -I -b -i "ci/schema/156_roles_tables.sql"
sqlcmd -S localhost,49687 -U <user> -P <pwd> -d yesRemsTest -C -I -b -i "ci/schema/159_sessions_tables.sql"
sqlcmd -S localhost,49687 -U <user> -P <pwd> -d yesRemsTest -C -I -b -i "ci/schema/160_fiches-verrouillees_tables.sql"
sqlcmd -S localhost,49687 -U <user> -P <pwd> -d yesRemsTest -C -I -b -i "ci/schema/161_actions_view.sql"
sqlcmd -S localhost,49687 -U <user> -P <pwd> -d yesRemsTest -C -I -b -i "ci/schema/170_projets-config-parite_tables.sql"
sqlcmd -S localhost,49687 -U <user> -P <pwd> -d yesRemsTest -C -I -b -i "ci/schema/182_lot-ecritures_tables.sql"
sqlcmd -S localhost,49687 -U <user> -P <pwd> -d yesRemsTest -C -I -b -i "ci/schema/191_lot-avenants_tables.sql"
sqlcmd -S localhost,49687 -U <user> -P <pwd> -d yesRemsTest -C -I -b -i "ci/schema/194_n8-nomenclature_tables.sql"
```

`199_n9_planification.sql` : en local, déjà appliqué par `FixtureReferentielsPlanification.tables()` (sauf la FK
`CfgGanttTask` → `CfgGanttTaskType`, CI seulement) ; tel quel (`-i`) sinon. N9b y ajoute `CfgGanttProject` et
`CfgGanttOwner` (créées en local par `FixturePlanification.tables()`, **sans FK**) et, en CI seulement, les FK
Task → Project et Owner → Project `ON DELETE CASCADE`, Project → version principale : le code supprime lui-même les enfants.

`170_decomptes-parite_tables.sql` : en local, appliqué tel quel (`-i`), sans `171_decomptes-parite_fk.sql`.

`172_statuts-achat-parite_tables.sql` : déjà présente en local (créée par `FixtureStatutsAchat.tables()`), sans `173_statuts-achat-parite_fk.sql`.

`195_reunions-chantier_tables.sql` : en local, les tables `Bul*` sont créées par `FixtureReunionsChantier.tables()` ;
appliquer le script tel quel (`-i`) pour les colonnes `Code` / `Sorting` de `CfgTrancheLevelingDefinition` et les lignes de référence.

`200_travaux-chantier.sql` : en local, les colonnes de `GrhWorkedDay` sont ajoutées par `FixtureTravauxChantier` ; le script tel quel (`-i`) est sans effet de plus.

`202_saisie-reglements_tables.sql` : en local, la table est créée par `FixtureDecaissements.saisie()` ; tel quel (`-i`)
sinon, sans `203_saisie-reglements_fk.sql` (CI seulement : le code supprime lui-même l'historique avant le règlement).

`204_n3bis-b2a_tables.sql` : crée `StlDeduction` (retenues à la source) ; tel quel (`-i`) en local, sans
`205_n3bis-b2a_fk.sql` (CI seulement : le code supprime lui-même les retenues avant le règlement).

`208_imp2-impression-reglements_tables.sql` : crée `StlSettlementDocumentToAttach` (lue par l'impression FICHE d'un
décaissement) ; tel quel (`-i`) en local.

`165_projet-config.sql` : en local, seulement ses `CREATE TABLE` (une commande `-Q` par table), sans ses clés étrangères.

Les clés de `121_terrains_fk.sql` restent CI : `yesRemsTest` n'a aucune FK, les contrôles qui en dépendent (suppression
d'un terrain portant un frais facturé) sont codés explicitement.

`164_projet_lots_decomptes.sql` (lignes de lot et de décompte du module Projet) ne sert qu'au CI : ses six tables existent déjà
dans `yesRemsTest`, et ses FK n'y sont pas posées.

## Reproduire l'environnement du CI en local

```powershell
sqlcmd -S localhost,49687 -U <user> -P <pwd> -C -Q "CREATE DATABASE yesRemsCiCheck"
Get-ChildItem ci/schema/*.sql | Sort-Object Name | ForEach-Object {
  sqlcmd -S localhost,49687 -U <user> -P <pwd> -d yesRemsCiCheck -C -I -b -i $_.FullName
}
$env:SPRING_DATASOURCE_URL = "jdbc:sqlserver://localhost:49687;databaseName=yesRemsCiCheck;encrypt=true;trustServerCertificate=true"
.\mvnw.cmd test
```

Les variables d'environnement priment sur `src/test/resources/application.properties` dans
Spring Boot : rediriger la suite ne demande **aucune modification de fichier**.
