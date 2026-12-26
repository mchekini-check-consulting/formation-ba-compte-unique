# Comprendre l'activité et voir les erreurs (US-LOG-04, CU-543)

## Où regarder

Grafana, tableau « Logs métier », en qualification :
`https://grafana.dev.check-consulting.net/d/logs-business?var-env=qualif&var-project=formation-ba-compte-unique&var-app=backend`

Filtres : environnement, projet `formation-ba-compte-unique`, application `backend`. Pour suivre une cliente, chercher
son identifiant interne (champ `cliente`) ; pour une demande précise, son identifiant de demande (`requestId`).

## Niveaux

| Niveau | Contenu | Visible en |
|---|---|---|
| debug | détail technique : « début / fin » des services, ligne de chaque requête HTTP réussie ou refusée (4xx), ligne « … : echec » d'un refus métier (déjà porté par la ligne de l'action) ou de l'outil de panne | dev |
| info | une ligne par action réussie (tableau ci-dessous) | dev, qualif, preprod |
| warn | refus métier (ex. « connexion refusée », « versement refusé »), avec son `motif` ; échec technique d'une action (exception imprévue, service indisponible, erreur de base) : « <action> en échec » (ex. « versement en échec ») et « … : echec », avec son type d'erreur (`err`) ; appel lent à la base | partout, prod comprise |
| error | panne ou bug inattendu : « erreur inattendue », code 500 réel, route (modèle, sans valeurs), `err`, `requestId` | partout |

Niveau par environnement inchangé (`LOG_LEVEL` dans `helm.yaml`) : dev debug, qualif et preprod info, prod warn. Seule
exception (TECH-18, PO 16/12/2026) : « catalogue chargé » reste en info partout, production comprise (voir
`alerte-batch-catalogue.md`).

## Une ligne par action (couche `service`, niveau info)

`cliente` = identifiant interne de la cliente (clé en base), jamais son identifiant de connexion, son nom, son e-mail,
son téléphone, son adresse, son IBAN, un mot de passe, un code SMS, un jeton ni une adresse IP.

| Action | Message (info) | Refus (warn) | Champs |
|---|---|---|---|
| Connexion | connexion réussie / déconnexion volontaire / inactivité 10 minutes | connexion refusée / blocage | `cliente` (quand elle est connue), `motif` ; `evenementConnexion` et niveaux de US-LOG-03 inchangés |
| Ouverture de compte | compte ouvert | ouverture de compte en échec | `cliente` |
| Bénéficiaire | bénéficiaire ajouté / bénéficiaire supprimé | ajout de bénéficiaire refusé / suppression de bénéficiaire refusée | `cliente` |
| Virement | virement émis / virement reçu | virement refusé / virement renvoyé | `cliente`, `montant` ; `motif` sur un refus |
| Gros virement (CU-707) | virement bloqué en attente du conseiller / virement autorisé par le conseiller / virement refusé par le conseiller / demande de virement annulée / demande de virement confiée à un autre conseiller | demande au conseiller refusée / décision du conseiller impossible / annulation de la demande de virement refusée | `cliente` ; jamais le montant, le bénéficiaire, le motif saisi ni le nom du fichier. Le virement signé garde sa ligne « virement émis » avec `montant` |
| Livret A | Livret A ouvert | ouverture du Livret A refusée | `cliente` |
| Souscription PER / assurance vie | contrat souscrit / souscription en attente / souscription abandonnée | souscription refusée / abandon de souscription refusé | `cliente`, `contrat`, `produit`, `montant` ; `motif` pour l'attente (`ATTENTE_RESPONSABLE` = PPE) et sur un refus |
| Versement libre | versement signé / versement remboursé | versement refusé / remboursement impossible | `cliente`, `contrat`, `produit`, `montant` ; `motif` sur un refus |
| Rachat partiel | rachat signé / rachat versé / paiements de rachats calculés | rachat refusé / virement de rachat suspendu | `cliente`, `contrat`, `produit`, `montant` (net pour le virement) ; `date`, `nombre` pour le calcul de nuit ; `motif` : `CONFORMITE_BLOQUE`, `CONFORMITE_SANS_REPONSE`, `COMPTE_INACTIF`, `RECAPITULATIF_CHANGE`… |
| Mode de gestion | mode de gestion changé | changement de mode de gestion refusé | `cliente`, `contrat`, `produit`, `ancienMode`, `nouveauMode`, `profil` |
| Profil investisseur | profil validé / profil à revalider | profil refusé | `cliente`, `profil` |
| Situation fiscale | situation fiscale mise à jour | situation fiscale refusée | `cliente` |
| Chaîne de nuit | catalogue chargé | chargement du catalogue en échec | `date`, `nombre` (supports chargés), `rejetes` |
| | ordres exécutés | exécution des ordres en échec | `date`, `nombre`, `rejetes`, `montantTotal` |
| | positions calculées | | `date`, `nombre` (contrats) |
| | catalogue chargé après un échec / catalogue rattrapé | catalogue non rattrapé (warn) ; catalogue non chargé à l'heure limite, batch catalogue non lancé (error) | `date`, `motif` (TECH-18, voir `alerte-batch-catalogue.md`) |

Montants en euros, deux décimales (`100.00`). Un refus porte aussi `err` (type d'erreur) et `motif`, un code lisible, jamais une donnée de la cliente : `CODE_SMS_FAUX`, `CODE_EXPIRE`, `SIGNATURE_BLOQUEE`, `MONTANT_SOUS_MINIMUM`, `SOLDE_INSUFFISANT`, `PROFIL_NON_VALIDE`, `SEUIL_JOUR`, `SEUIL_SEMAINE`, `SEUIL_MOIS`, `SOUSCRIPTION_ABANDONNEE`, `ESTIMATION_CHANGEE`… (`AUTRE` pour un refus sans code dédié). Le refus d'une saisie (montant, solde, profil) a aussi sa ligne « versement refusé », « souscription refusée » ou « virement refusé ». « … refusé » est réservé aux refus métier : un échec technique de la même action s'écrit « … en échec » (« versement en échec », « souscription en échec », « virement en échec »…), sans motif.

Exemple :

```json
{"time":"2026-12-09T15:25:00Z","level":"INFO","msg":"versement signé","layer":"service","method":"VersementsLibres.signer","durationMs":"84","cliente":"6f1c…","contrat":"PER-1A2B3C4D","produit":"PER","montant":"100.00","requestId":"f0382a89"}
```

## Requêtes utiles (Explore, source Loki)

```
# Activité d'une cliente, dans l'ordre (scénario 1)
{env="qualif", project="formation-ba-compte-unique", app="backend"} | json | cliente="<identifiant interne>"

# Erreurs inattendues (scénario 3)
{env="qualif", project="formation-ba-compte-unique", app="backend"} | json | level="ERROR"

# Chaîne de nuit (scénario 5)
{env="qualif", project="formation-ba-compte-unique", app="backend"} | json | msg=~"catalogue chargé|ordres exécutés|positions calculées"
```

## Recette du scénario 3 (bug inattendu)

Page `/test/scenarios#panne-versement` (local, dev et qualif seulement, `PANNES_SIMULEES` dans `helm.yaml`) : saisir
l'identifiant de la cliente de test, « Armer la panne ». Son prochain versement libre échoue avant le débit (rien
n'est débité ni enregistré), puis la panne s'arrête toute seule. La cliente voit « Une erreur est survenue, réessayez
plus tard. » ; Grafana montre « versement en échec » (warn, `err` = `PanneSimulee`) et la ligne error ; la ligne « … : echec » de l'outil reste en debug. La panne est gardée en mémoire du serveur : un redémarrage l'annule.

## Lignes des bibliothèques (PO 10/12/2026, scénario 6)

Seules les lignes de l'application (actions, « début / fin », requêtes lentes) portent le champ `layer` et partent
vers Grafana « Logs métier ». Les lignes des bibliothèques (Hibernate, Spring, Kafka…) restent dans les journaux du
serveur, sans `layer`, même écrites pendant une action et quel que soit `LOG_LEVEL`. Hibernate est plafonné au niveau
info : il n'écrit jamais le contenu des fiches (IBAN, solde, nom, date de naissance…) ni les requêtes. Le test
`LignesVersGrafanaTest` échoue si une ligne envoyée vers Grafana contient un IBAN, un nom, des prénoms, une date de
naissance ou un solde.
