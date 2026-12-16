# Alerte Grafana « batch catalogue non lancé » (TECH-18) — proposition, non créée

Une application arrêtée ne peut pas se surveiller elle-même : le contrôle de 3 h du backend (« batch catalogue non
lancé ») ne part que si l'application tourne. Cette règle Grafana couvre le cas où le backend est arrêté toute la nuit.
**Elle n'est pas créée** : à faire valider par le PO avant toute modification de Grafana.

## Règle proposée (production, préproduction, qualification)

- Source : Loki, tableau « Logs métier ».
- Requête (compte les chargements réussis du catalogue sur la dernière heure) :

  ```
  sum(count_over_time({env="prod", project="formation-ba-compte-unique", app="backend"} | json | msg="catalogue chargé" [1h]))
  ```

- Condition : résultat absent ou égal à 0 (« No data » traité comme alerte).
- Évaluation : une fois par jour à 3 h 00 (heure de Paris), du lundi au vendredi, en ignorant les jours non ouvrés
  du calendrier (25/12, 1er janvier, Vendredi saint, lundi de Pâques, 1er mai, 26/12) : notification coupée ces
  jours-là (silence Grafana, ou « mute timing » avec les dates du calendrier).
- Fenêtre : de 2 h à 3 h (le batch démarre à 2 h ; un chargement réussi plus tôt dans la nuit compte aussi).
- Message : « Batch catalogue non lancé le {{ date }} : aucune ligne « catalogue chargé » entre 2 h et 3 h. Vérifier
  que le backend tourne (ArgoCD), puis relancer le chargement. »
- Destinataire : la même adresse que les alertes de l'application (`ALERTE_EQUIPE_EMAIL`).

Une seule alerte par jour (évaluation unique à 3 h) ; elle peut doubler l'alerte du backend quand celui-ci tourne mais
n'a rien chargé : c'est voulu (l'une prévient d'un échec, l'autre d'un arrêt).

## Visible en production malgré LOG_LEVEL=warn

Décision PO du 16/12/2026 : en production, `LOG_LEVEL` reste `warn` pour toute l'application, avec une seule
exception : la ligne « catalogue chargé » du batch catalogue reste au niveau info dans tous les environnements (une
ligne par jour, sans donnée personnelle). Elle est écrite par le journal
`com.example.compteunique.logging.LignesToujoursVisibles`, réglé au niveau info dans `application.yaml` quel que soit
`LOG_LEVEL` ; elle garde ses champs (`layer`, `method`, `date`, `nombre`, `rejetes`) et part donc vers « Logs métier ».
Les autres lignes info (rattrapage, reprise, début et fin des services) restent masquées en production. Le test
`LigneCatalogueChargeIT` vérifie qu'avec `LOG_LEVEL=warn` cette ligne sort, et elle seule.

La même règle sert pour chaque environnement en remplaçant `env="prod"` par `preprod` ou `qualif` (en dev, la date
métier peut être déplacée par les testeuses : ne pas y activer la règle).

## Lignes de log de la chaîne de nuit (TECH-18)

| Message | Niveau | `motif` | Quand |
|---|---|---|---|
| catalogue chargé | info, même en production | | chargement réussi du jour (champs `date`, `nombre`, `rejetes`) |
| chargement du catalogue en échec | warn | `FICHIER_ABSENT`, `FICHIER_ILLISIBLE` | échec d'une tentative ; nouvel essai toutes les 15 minutes jusqu'à 11 h |
| catalogue chargé après un échec | info | `REPRISE` | premier succès du jour après un échec |
| catalogue rattrapé | info | `RATTRAPAGE` | un jour manqué chargé plus tard (une ligne par jour) |
| catalogue non rattrapé | warn | `FICHIER_ABSENT`, `FICHIER_ILLISIBLE` | fichier d'un jour manqué absent ou illisible |
| catalogue non chargé à l'heure limite | error | `HEURE_LIMITE` | rien chargé à 11 h |
| batch catalogue non lancé | error | `NON_LANCE` | aucune tentative à 3 h, application démarrée |
| calendrier des jours non ouvrés à compléter | warn | `CALENDRIER_INCOMPLET` | en décembre, aucun jour non ouvré prévu pour l'année suivante |

Chaque ligne porte `date` (la date concernée) et `motif`, jamais de donnée personnelle.

Requête Loki de suivi :

```
{env="qualif", project="formation-ba-compte-unique", app="backend"} | json | motif=~"FICHIER_ABSENT|FICHIER_ILLISIBLE|RATTRAPAGE|HEURE_LIMITE|NON_LANCE|REPRISE"
```
