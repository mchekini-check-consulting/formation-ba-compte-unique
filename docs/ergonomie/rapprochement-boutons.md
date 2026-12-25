# Rapprochement des boutons et des fonctionnalités

Tableau produit à l'étape 0 du chantier « Amélioration de l'expérience client » (27/11/2026) et mis à jour à chaque lot.
Dernière mise à jour : 25/12/2026 (« Mon plan de financement » du dossier de prêt immobilier, CU-605).

Un bouton est « Bientôt » tant que son interrupteur est désactivé. Interrupteur : propriété `app.fonctionnalites.<nom>`,
variable `FONCTIONNALITE_<NOM>` de `helm.yaml` (la colonne donne le nom).

## Boutons « Bientôt »

| Bouton ou emplacement | Écran | Interrupteur | Story |
|---|---|---|---|
| **Verser (mode de gestion)** | `/gestion` | `fonctionnalites.versement-libre.active` (`versement-libre`) | PER-05 (CU-350), AV-03 (CU-332) |
| Verser (contrat, action rapide) | Espace | `versement-libre` | PER-05 (CU-350), AV-03 (CU-332) |
| « Nouvelle répartition » | `/versement-libre` ; tunnel, étape « Mes supports » (gestion libre) | `repartition-gestion-libre` (fermé : fonds en euros seulement) | GL-01 (CU-525), SOU-02 (CU-528) |
| Changer mon mot de passe | Espace, sécurité | `changer-mot-de-passe` | SEC-01 (CU-526) |
| Arbitrer | Lignes de contrat | `arbitrage` (actif en dev seulement : en qualif, l'exécution des ordres est suspendue) | PER-12 (CU-319), AV-08 (CU-339) |
| Racheter | Lignes de contrat, assurance vie seulement | `rachat` (actif en dev seulement ; sans rapport avec `demande-rachat-credits`) | AV-11 (CU-340) |
| Racheter la totalité | `/rachat`, quand il resterait moins de 60 € | `cloture-assurance-vie` | AV-12 (CU-341) |
| Bénéficiaires en cas de décès | Lignes de contrat | `beneficiaires-deces` (actif en dev seulement ; couvre aussi les trois choix de clause à la souscription ; sans rapport avec « Mes bénéficiaires », virements) | AV-14 (CU-343), PER-33 (CU-620) |
| Mes opérations | Lignes de contrat | `operations-contrat` | PER-10 (CU-317) |
| Suivre mon contrat | Lignes de contrat | `suivi-contrat` | PER-09 (CU-316), AV-09 (CU-334) |
| Programmer des versements | Tunnel, « Mon versement » | `versements-programmes` | PER-13 (CU-320), AV-04 (CU-333) |
| Document d'informations du support | Fiche d'un support | `document-support` | Sans story (D7) |
| Contacter mon conseiller | Tunnel, chaque étape ; espace | `contact-conseiller` | Sans story (D3) |
| Messages | En-tête | `messagerie` | Sans story (D3) |
| Ajouter un compte | Menu, espace | `ajout-compte-externe` | Sans story (D3) |
| Programmer un virement sur le compte courant | Espace | `virement-programme` | Sans story (D3) |
| LDDS, CEL | Espace, produits | `ldds`, `cel` | Sans story (D3) |
| Rachat de crédits, crédit à la consommation, simulateur de crédit | Espace, crédits | `demande-rachat-credits`, `demande-credit-conso`, `simulateur-credit` | Autre projet (D3, CU-55) |
| Simulateur de prêt immobilier | Accueil et espace, simulateurs | `simulateur-credit-immo` (actif en dev et qualif) ; le dossier de prêt suit `demande-credit-immo` (actif en dev), « Bientôt » ailleurs | CRE-16 (CU-589), CU-600 |
| Envoyer mon dossier (prêt immobilier) | `/dossier-pret-immobilier`, étape « Mon plan de financement » (la dernière) | `envoi-dossier-immo` (sans interrupteur : toujours « Bientôt ») | Story à venir |
| Simulateurs PER et assurance vie | Espace, simulateurs | `simulateur-per`, `simulateur-av` | Autre projet (D3, CU-55) |
| Consulter : convention, relevés, attestation Livret A | Espace, documents | `document-convention`, `document-releve`, `document-attestation-livret-a` | Sans story (D3) |
| Clôturer mon compte | Espace | `cloture-compte` | CU-21 (étape 0) |

## Sans bouton aujourd'hui

| Sujet | Story | État |
|---|---|---|
| Reprendre ma souscription plus tard | SOU-01 (CU-527) | Aucun bouton (D6) |
| Frais enregistrés avec le contrat | CTR-01 (CU-529) | Aucun écran |
| Taux net du fonds en euros de l'assurance vie | AV-17 (CU-530) | Affiché seulement si le paramètre `fonds-euros-av.frais-gestion` est renseigné |

## Fonctionnalités développées et leurs accès

| Fonctionnalité | Page | Story | Accès |
|---|---|---|---|
| Mes comptes | `/comptes`, `/comptes/:id` | CU-19, CU-20 | Menu |
| Virement | `/versement` | CU-11, CU-147, CU-250 | Menu, espace |
| Mes bénéficiaires | `/beneficiaires` | CU-146 | Menu, « Virements et bénéficiaires » |
| Supports disponibles | `/supports` | CU-412 | Menu, « Épargne et placements » |
| Mode de gestion | `/gestion` | CU-314, CU-338 | Menu, lignes de contrat |
| Ma gestion et mes supports avant de signer | `/souscrire`, étapes « Ma gestion » et « Mes supports » | SOU-02 (CU-528) | Tunnel PER et assurance vie, après « Mon versement » ; « Modifier » du récapitulatif |
| Profil investisseur | `/profil` | CU-10 | Menu, « Mon profil et sécurité » ; tunnel |
| Reprendre l’avis d’imposition dans mon profil | `/situation-fiscale?import=avis` | CU-545, CU-570 | « Importer mon avis d’imposition (PDF) » du profil ; « Revenir à mon profil » après l’enregistrement (garde le produit d’une souscription) |
| Choisir l’année de mes versements PER | `/situation-fiscale` | PER-08 (CU-572) | Liste « Année » de la carte « Mes versements PER » (année en cours par défaut) |
| Livret A | `/livret-a` | CU-27 à CU-33 | Menu, espace, page publique |
| Découvrir, puis souscrire | `/decouvrir`, `/souscrire` | CU-311, CU-331, CU-312, CU-330 | Cartes PER et assurance vie |
| Arbitrer | `/arbitrage?contrat=<numéro>` | PER-12 (CU-319), AV-08 (CU-339) | Bouton « Arbitrer » des lignes de contrat (gestion libre) ; « Mes arbitrages » dans « Suivre mon contrat » |
| Racheter | `/rachat?contrat=<numéro>` | AV-11 (CU-340) | Bouton « Racheter » des lignes d'assurance vie (trois modes de gestion) ; « Mes rachats » dans « Suivre mon contrat » |
| Bénéficiaires en cas de décès | `/beneficiaires-deces?contrat=<numéro>` | AV-14 (CU-343), PER-33 (CU-620) | Bouton des lignes de contrat ; clause signée dans « Mes documents » |
| Simuler un prêt immobilier (frais de notaire estimés, choix de la garantie) | `/simulateur-credit-immobilier` | CRE-16 (CU-589), CRE-17 (CU-590) | Rubrique Simulateurs de l'accueil (sans connexion) et de l'espace, carte « Crédit immobilier » de l'espace (« Simuler mon projet »), si `simulateur-credit-immo` est activé |
| Découvrir le prêt immobilier (« Simuler mon projet », « Commencer mon dossier » ou « Reprendre mon dossier », informations générales en PDF) | `/decouvrir-pret-immobilier` | IMMO-01 (CU-599) | Carte « Crédit immobilier » de l'accueil (sans connexion) et de l'espace (« Découvrir »), si `simulateur-credit-immo` est activé |
| Mon dossier de prêt immobilier (projet, coût, apport, revenus, crédits et logement, épargne et foyer, récapitulatif à confirmer, documents, plan de financement, assurance ; reprise, liste des dossiers, suppression) | `/dossier-pret-immobilier` | CU-600, CU-602, CU-604, CU-605, CU-606 | « Faire une demande » de la carte « Crédit immobilier » de l'espace ; « Commencer mon dossier » ou « Reprendre mon dossier » de la page Découvrir (connexion demandée à une visiteuse), si `demande-credit-immo` est activé (local et dev) |
| Mes documents (justificatifs du prêt : déposer, télécharger, supprimer, remplacer) | `/dossier-pret-immobilier`, étape 8 | CU-604 | « Déposer mes documents » après la confirmation, ou « Mes documents » dans les étapes ; dépôt possible seulement avec une clé, un antivirus et une limite de place |
| Mon plan de financement (« Mettre à jour mon plan », « Valider mon plan », « Modifier mon apport », « Refaire ma confirmation ») | `/dossier-pret-immobilier`, étape 9 | CU-605 | « Mon plan de financement » à la fin de « Mes documents » ou dans les étapes, après la première confirmation ; lecture seulement si la confirmation est à refaire ou si le compte est clôturé |
| Mon assurance (« Choisir l'assurance de la banque », « Envoyer mon contrat », « Confirmer cette assurance », fiche d'information en PDF) | `/dossier-pret-immobilier`, étape 10 ; la fiche seule dans `/simulateur-credit-immobilier` | CU-606 | « Mon assurance » à la fin du plan validé ou dans les étapes ; lecture seulement si la confirmation est à refaire, le plan à valider de nouveau ou le compte clôturé |
| Outils de test des documents (accepter, à remplacer ; prochain contrôle antivirus) | `/test/documents-pret-immobilier`, `/test/scenarios#antivirus-documents` | CU-619 (partie 1) | Page `/test`, « Prêt immobilier », si `outils-test` est activé (local, dev, qualif) |
| Outils de test de l'assurance (prochaine réponse de l'assureur ; répondre à une demande, étudier un contrat) | `/test/scenarios#assureur-simule`, `/test/assurances-pret-immobilier` | CU-619 (partie 2) | Page `/test`, « Prêt immobilier », si `outils-test` est activé (local, dev, qualif) |
| Outils de recette | `/test` | outils | Page publique (lien en bas) et espace, si `outils-test` est activé (local, dev, qualif) |
