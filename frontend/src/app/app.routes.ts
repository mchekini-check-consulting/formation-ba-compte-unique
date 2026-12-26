import { Route, Routes } from '@angular/router';
import { ActivationPage } from './activation/activation-page';
import { MesBeneficiaires } from './beneficiaires/mes-beneficiaires';
import { DetailCompte } from './comptes/detail-compte';
import { MesComptes } from './comptes/mes-comptes';
import { ConnexionPage } from './connexion-page/connexion-page';
import type { DossierImmoPage } from './dossier-immo/dossier-immo-page';
import { DateMetierTest } from './date-metier-test/date-metier-test';
import { Espace } from './espace/espace';
import { outilsDeTest } from './fonctionnalites/outils-test';
import { Ariane, GabaritEspace } from './espace/gabarit-espace';
import { JournalTest } from './journal-test/journal-test';
import { Landing } from './landing/landing';
import { MessagesTest } from './messages-test/messages-test';
import { PageInfo } from './page-info/page-info';
import { PageIntrouvable } from './page-introuvable/page-introuvable';
import { MotDePasseOublie } from './reinitialisation/mot-de-passe-oublie';
import { ReinitialisationPage } from './reinitialisation/reinitialisation-page';
import { connectee, connexionPublique, espaceProtege, visiteur } from './session/garde-session';
import { VerificationTest } from './verification-test/verification-test';
import { VersementPage } from './versement/versement-page';

// CU-170 : refus par défaut. Seules les pages de PAGES_PUBLIQUES s'ouvrent sans session ; toutes
// les autres, y compris une page ajoutée plus tard, exigent une session (CU-18 : sans session valide,
// retour à la connexion). Rendre une page publique est un choix explicite, ici.
// CU-711 : seule une adresse qui n'existe pas affiche « Cette page n'existe pas », sans demander la connexion.
// Lot 3 (D4) : les pages /test/... ne s'ouvrent que si l'interrupteur « Outils de test » est activé (dev et qualif).
const outils = (route: Route): Route => (route.path === 'test' || route.path?.startsWith('test/') ? { ...route, canActivate: [outilsDeTest] } : route);

export const PAGES_PUBLIQUES: Routes = ([
  { path: '', component: Landing, pathMatch: 'full' },
  { path: 'connexion', component: ConnexionPage, canActivate: [connexionPublique] },
  { path: 'activation', component: ActivationPage },
  { path: 'mot-de-passe-oublie', component: MotDePasseOublie },
  { path: 'reinitialisation', component: ReinitialisationPage },
  // Pages de test : vides hors environnement de test (le backend répond 404).
  // Outils de recette (PO, 30/11/2026) : ouverts sans connexion, sommaire /test.
  { path: 'test', pathMatch: 'full', loadComponent: () => import('./outils-test/sommaire-test').then((m) => m.SommaireTest) },
  { path: 'test/parametres', loadComponent: () => import('./outils-test/parametres-test').then((m) => m.ParametresTestPage) },
  // CU-545 (PER-26) : avis d'imposition fictifs de la recette.
  { path: 'test/avis-fictifs', loadComponent: () => import('./outils-test/fiscalite-test').then((m) => m.AvisFictifsTest) },
  { path: 'test/frais-mandat', loadComponent: () => import('./outils-test/frais-mandat-test').then((m) => m.FraisMandatTestPage) },
  { path: 'test/back-office', loadComponent: () => import('./outils-test/back-office-test').then((m) => m.BackOfficeTest) },
  { path: 'test/adequation', loadComponent: () => import('./outils-test/adequation-test').then((m) => m.AdequationTest) },
  { path: 'test/clientes', loadComponent: () => import('./outils-test/clientes-test').then((m) => m.ClientesTest) },
  { path: 'test/ppe', loadComponent: () => import('./outils-test/ppe-test').then((m) => m.PpeTest) },
  // CU-619 : décision simulée sur les justificatifs du prêt immobilier.
  { path: 'test/documents-pret-immobilier', loadComponent: () => import('./outils-test/documents-immobilier-test').then((m) => m.DocumentsImmobilierTest) },
  // CU-619 partie 2 : réponses simulées sur l'assurance du prêt immobilier.
  { path: 'test/assurances-pret-immobilier', loadComponent: () => import('./outils-test/assurances-immobilier-test').then((m) => m.AssurancesImmobilierTest) },
  { path: 'test/journal', loadComponent: () => import('./outils-test/journal-recette').then((m) => m.JournalRecettePage) },
  // PO, 13/12/2026 : « Passer la vérification de présence » (ouverture de compte, poste sans caméra).
  { path: 'test/presence', loadComponent: () => import('./outils-test/presence-test').then((m) => m.PresenceTest) },
  { path: 'test/emails', component: MessagesTest, data: { canal: 'emails' } },
  { path: 'test/sms', component: MessagesTest, data: { canal: 'sms' } },
  { path: 'test/journal-securite', component: JournalTest },
  { path: 'test/verification-beneficiaire', component: VerificationTest },
  // CU-380 : date métier ; modifiable en test seulement (le backend refuse en preprod et prod).
  { path: 'test/date-metier', component: DateMetierTest },
  // CU-381 : dépôt du fichier catalogue et lancement du batch ; absent en preprod et prod (le backend répond 404).
  { path: 'test/catalogue', loadComponent: () => import('./catalogue-test/catalogue-test').then((m) => m.CatalogueTest) },
  // CU-382 : boîte d'envoi Kafka, événements reçus et messages en erreur ; absent en preprod et prod (404 du backend).
  { path: 'test/evenements', loadComponent: () => import('./evenements-test/evenements-test').then((m) => m.EvenementsTest) },
  // CU-376 : passer des ordres sur des contrats de test et enregistrer des positions de test ; absent en preprod et prod (404 du backend).
  { path: 'test/ordres', loadComponent: () => import('./ordres-test/ordres-test').then((m) => m.OrdresTest) },
  // CU-377 : lancer la chaîne de nuit et voir les ordres exécutés ; absent en preprod et prod (404 du backend).
  { path: 'test/execution', loadComponent: () => import('./execution-test/execution-test').then((m) => m.ExecutionTest) },
  // CU-378 : mouvements, positions, primes nettes et instantané d'un contrat ; absent en preprod et prod (404 du backend).
  { path: 'test/positions', loadComponent: () => import('./positions-test/positions-test').then((m) => m.PositionsTest) },
  // CU-314 / CU-338 : contrat de test PER ou assurance vie de la cliente connectée, sorti du parcours « Mon mode de gestion ».
  { path: 'test/contrats', loadComponent: () => import('./outils-test/contrats-test').then((m) => m.ContratsTest) },
  // D4 : choix des bouchons et simulations sortis des parcours de la cliente (ouverture de compte, Livret A, virements).
  { path: 'test/scenarios', loadComponent: () => import('./outils-test/scenarios-test').then((m) => m.ScenariosTest) },
  // CU-707 : réponse du conseiller aux gros virements ; absente en preprod et prod (404 du backend).
  { path: 'test/virements-a-valider', loadComponent: () => import('./outils-test/virements-a-valider-test').then((m) => m.VirementsAValiderTest) },
  { path: 'test/livret-a', loadComponent: () => import('./outils-test/livret-a-test').then((m) => m.LivretATest) },
  { path: 'test/virements', loadComponent: () => import('./outils-test/virements-test-page').then((m) => m.VirementsTestPage) },
  // Lot 3 : état des interrupteurs de fonctionnalités et accès aux outils de test.
  { path: 'test/fonctionnalites', loadComponent: () => import('./fonctionnalites/fonctionnalites-test').then((m) => m.FonctionnalitesTest) },
  // CU-27 : présentation du Livret A, ouverte à toutes ; son bouton d'ouverture mène à /livret-a (protégée).
  // Menu Livret A : version publique pour les visiteurs sans session ; connectée, version de l'espace (plus bas).
  { path: 'epargne/livret-a', canMatch: [visiteur], loadComponent: () => import('./livret-a/presentation-livret-a').then((m) => m.PresentationLivretA) },
  // CU-548 (AV-18) : simulateur d'assurance vie de la landing page, sans connexion ; connectée, version de l'espace.
  { path: 'simulateur-assurance-vie', canMatch: [visiteur], loadComponent: () => import('./simulateur-av/simulateur-av-page').then((m) => m.SimulateurAvPage) },
  // CU-555 (PER-27) : simulateur PER de la landing page, sans connexion ; connectée, version de l'espace.
  { path: 'simulateur-per', canMatch: [visiteur], loadComponent: () => import('./simulateur-per/simulateur-per-page').then((m) => m.SimulateurPerPage) },
  // CU-589 (CRE-16) : simulateur de prêt immobilier de la landing page, sans connexion ; connectée, version de l'espace.
  { path: 'simulateur-credit-immobilier', canMatch: [visiteur], loadComponent: () => import('./simulateur-immo/simulateur-immo-page').then((m) => m.SimulateurImmoPage) },
  // CU-599 (IMMO-01) : découvrir le prêt immobilier, sans connexion ; connectée, version de l'espace.
  { path: 'decouvrir-pret-immobilier', canMatch: [visiteur], loadComponent: () => import('./decouverte-immo/decouverte-immo-page').then((m) => m.DecouverteImmoPage) },
  { path: 'mentions-legales', component: PageInfo, data: { titre: 'Mentions légales' } },
  { path: 'protection-des-donnees', component: PageInfo, data: { titre: 'Politique de protection des données' } },
  { path: 'accessibilite', component: PageInfo, data: { titre: 'Accessibilité' } },
] satisfies Routes).map(outils);

const ACCUEIL = { libelle: 'Accueil', lien: '/espace' };
const EPARGNE = { libelle: 'Produits à souscrire', lien: '/espace', fragment: 'epargne' };
// Lot 2 : fil d'Ariane (rubrique du menu unique, page) et cible du bouton retour de chaque page (gabarit-espace.ts).
const ariane = (a: Ariane) => ({ ariane: a });

const PAGES_DE_L_ESPACE: Routes = [
  { path: 'espace', component: Espace },
  { path: 'comptes', component: MesComptes, data: ariane({ rubrique: 'Mes comptes et contrats', page: 'Mes comptes', retour: ACCUEIL }) },
  {
    path: 'comptes/:id',
    component: DetailCompte,
    data: ariane({ rubrique: 'Mes comptes et contrats', parent: { libelle: 'Mes comptes', lien: '/comptes' }, page: 'Détail du compte', retour: { libelle: 'Mes comptes', lien: '/comptes' } }),
  },
  // CU-11 : ouverte par les boutons « Faire un virement » de l'espace.
  // CU-356, CU-358, CU-359, CU-364 : Mon patrimoine (vue 360), entrée « Mon patrimoine » du menu (FONCTIONNALITE_PATRIMOINE).
  {
    path: 'patrimoine',
    loadComponent: () => import('./patrimoine/patrimoine-page').then((m) => m.PatrimoinePage),
    data: ariane({ rubrique: 'Mes comptes et contrats', page: 'Mon patrimoine', retour: ACCUEIL }),
  },
  { path: 'versement', component: VersementPage, data: ariane({ rubrique: 'Virements et bénéficiaires', page: 'Faire un virement', retour: ACCUEIL }) },
  // CU-146 : rubrique « Mes bénéficiaires ».
  {
    path: 'beneficiaires',
    component: MesBeneficiaires,
    data: ariane({ rubrique: 'Virements et bénéficiaires', page: 'Mes bénéficiaires', retour: { libelle: 'Faire un virement', lien: '/versement' } }),
  },
  // Menu Livret A (PO, 16/12/2026) : présentation du Livret A dans l'espace, entrée « Livret A » du menu.
  {
    path: 'epargne/livret-a',
    loadComponent: () => import('./livret-a/presentation-livret-a').then((m) => m.PresentationLivretA),
    data: { ...ariane({ rubrique: 'Épargne et placements', page: 'Livret A', retour: EPARGNE }), dansEspace: true },
  },
  // CU-31 : ouverture d'un Livret A (éligibilité et contrôle de multidétention).
  {
    path: 'livret-a',
    loadComponent: () => import('./livret-a/livret-a-page').then((m) => m.LivretAPage),
    data: ariane({ rubrique: 'Épargne et placements', page: 'Ouvrir mon Livret A', retour: EPARGNE }),
  },
  // CU-37 : Livret A ouvert, solde, taux, intérêts acquis et plafond.
  {
    path: 'mon-livret-a',
    loadComponent: () => import('./livret-a/mon-livret-a').then((m) => m.MonLivretAPage),
    data: ariane({ rubrique: 'Épargne et placements', page: 'Mon Livret A', retour: ACCUEIL }),
  },
  // CU-10 : profil client, requis avant une souscription de PER ou d'assurance vie.
  {
    path: 'profil',
    loadComponent: () => import('./profil/profil-page').then((m) => m.ProfilPage),
    data: ariane({ rubrique: 'Mon profil et sécurité', page: 'Mon profil investisseur', retour: { libelle: 'Mes informations', lien: '/espace', fragment: 'infos' } }),
  },
  // CU-412 : supports en unités de compte disponibles pour le PER et l'assurance vie (?produit=PER|AV).
  {
    path: 'supports',
    loadComponent: () => import('./supports/supports-page').then((m) => m.SupportsPage),
    data: ariane({ rubrique: 'Épargne et placements', page: 'Supports disponibles', retour: EPARGNE }),
  },
  // Lot 5 : page d'entrée du tunnel de souscription (?produit=PER|AV) : présentation, frais, « Ouvrir mon PER ».
  {
    path: 'produit',
    loadComponent: () => import('./produit/produit-page').then((m) => m.ProduitPage),
    data: ariane({ rubrique: 'Épargne et placements', page: 'Présentation du produit', retour: EPARGNE }),
  },
  // CU-311 / CU-331 : découvrir le PER ou l'assurance vie et lire ses documents avant de souscrire (?produit=PER|AV).
  {
    path: 'decouvrir',
    loadComponent: () => import('./decouverte/decouverte-page').then((m) => m.DecouvertePage),
    data: ariane({ rubrique: 'Épargne et placements', page: 'Découvrir le produit', retour: EPARGNE }),
  },
  // CU-312 / CU-330 : souscrire son PER ou son assurance vie (premier versement, clause bénéficiaire pour l'assurance
  // vie, signature par code SMS) après « Continuer » sur Découvrir (?produit=PER|AV).
  {
    path: 'souscrire',
    loadComponent: () => import('./souscription/souscription-page').then((m) => m.SouscriptionPage),
    data: ariane({
      rubrique: 'Épargne et placements',
      parent: { libelle: 'Découvrir le produit', lien: '/decouvrir' },
      page: 'Souscrire',
      retour: { libelle: 'Découvrir le produit', lien: '/decouvrir' },
      garderProduit: true,
    }),
  },
  // CU-314 / CU-338 : choisir son mode de gestion (libre, pilotée, sous mandat) (?produit=PER|AV, &contrat=<numéro> : CU-706).
  {
    path: 'gestion',
    loadComponent: () => import('./gestion/gestion-page').then((m) => m.GestionPage),
    data: { ...ariane({ rubrique: 'Épargne et placements', page: 'Mon mode de gestion', retour: EPARGNE }), recreerSi: ['produit', 'contrat'] },
  },
  // AV-03 (CU-332) / PER-05 (CU-350) : verser sur son contrat (?contrat=<numéro> ; sans contrat : choix du contrat ou du Livret A, CU-710).
  {
    path: 'versement-libre',
    loadComponent: () => import('./versement-libre/versement-libre-page').then((m) => m.VersementLibrePage),
    data: { ...ariane({ rubrique: 'Épargne et placements', page: 'Verser', retour: { libelle: 'Mes contrats', lien: '/espace', fragment: 'contrats' } }), recreerSi: ['contrat'] },
  },
  // AV-08 (CU-339) / PER-12 (CU-319) : arbitrer sur son contrat (?contrat=<numéro>), bouton « Arbitrer » de l'espace.
  {
    path: 'arbitrage',
    loadComponent: () => import('./arbitrage/arbitrage-page').then((m) => m.ArbitragePage),
    data: { ...ariane({ rubrique: 'Épargne et placements', page: 'Arbitrer', retour: { libelle: 'Mes contrats', lien: '/espace', fragment: 'contrats' } }), recreerSi: ['contrat'] },
  },
  // AV-11 (CU-340) : rachat partiel d'une assurance vie, /rachat?contrat=<numéro>, ouvert depuis la ligne du contrat.
  {
    path: 'rachat',
    loadComponent: () => import('./rachat/rachat-page').then((m) => m.RachatPage),
    data: { ...ariane({ rubrique: 'Épargne et placements', page: 'Racheter', retour: { libelle: 'Mes contrats', lien: '/espace', fragment: 'contrats' } }), recreerSi: ['contrat'] },
  },
  // CU-343 / CU-620 : bénéficiaires en cas de décès d'un contrat (?contrat=<numéro>), ouvert depuis la ligne du contrat.
  {
    path: 'beneficiaires-deces',
    loadComponent: () => import('./clause-deces/beneficiaires-deces-page').then((m) => m.BeneficiairesDecesPage),
    data: { ...ariane({ rubrique: 'Épargne et placements', page: 'Bénéficiaires en cas de décès', retour: { libelle: 'Mes contrats', lien: '/espace', fragment: 'contrats' } }), recreerSi: ['contrat'] },
  },
  // CU-34 : copie d'un document signé, bouton « Consulter » de « Mes documents ».
  {
    path: 'documents/:reference',
    loadComponent: () => import('./documents/document-page').then((m) => m.DocumentPage),
    data: ariane({ rubrique: 'Documents', page: 'Mon document signé', retour: { libelle: 'Mes documents', lien: '/espace', fragment: 'documents' } }),
  },
  // PER-08 (CU-315) : plafond d'épargne retraite et TMI, historique daté, part déductible des versements PER, année par année (CU-572).
  // Ouverte depuis le suivi d'un PER, l'invitation des récapitulatifs et « Mon profil » (décision A du 04/12/2026).
  {
    path: 'situation-fiscale',
    loadComponent: () => import('./fiscalite/situation-fiscale-page').then((m) => m.SituationFiscalePage),
    data: ariane({ rubrique: 'Mon profil et sécurité', page: 'Ma situation fiscale', retour: { libelle: 'Mon profil investisseur', lien: '/profil' } }),
  },
  // CU-355 : simuler un crédit, boutons « Simuler un crédit » et « Simuler mon projet » de l'espace.
  {
    path: 'simulateur-credit',
    loadComponent: () => import('./credit/simulateur-credit-page').then((m) => m.SimulateurCreditPage),
    data: ariane({ rubrique: 'Simulateurs', page: 'Simuler un crédit', retour: { libelle: 'Simulateurs', lien: '/espace', fragment: 'simulateurs' } }),
  },
  // CU-548 / CU-549 : simulateur d'assurance vie, bouton de la rubrique Simulateurs et lien « Simuler » de Découvrir.
  {
    path: 'simulateur-assurance-vie',
    loadComponent: () => import('./simulateur-av/simulateur-av-page').then((m) => m.SimulateurAvPage),
    data: { ...ariane({ rubrique: 'Simulateurs', page: 'Simuler mon assurance vie', retour: { libelle: 'Simulateurs', lien: '/espace', fragment: 'simulateurs' } }), dansEspace: true },
  },
  // CU-555 à CU-557 : simulateur PER, bouton de la rubrique Simulateurs et lien « Simuler » de Découvrir le PER.
  {
    path: 'simulateur-per',
    loadComponent: () => import('./simulateur-per/simulateur-per-page').then((m) => m.SimulateurPerPage),
    data: { ...ariane({ rubrique: 'Simulateurs', page: 'Simuler mon PER', retour: { libelle: 'Simulateurs', lien: '/espace', fragment: 'simulateurs' } }), dansEspace: true },
  },
  // CU-589 : simulateur de prêt immobilier, bouton de la rubrique Simulateurs.
  {
    path: 'simulateur-credit-immobilier',
    loadComponent: () => import('./simulateur-immo/simulateur-immo-page').then((m) => m.SimulateurImmoPage),
    data: { ...ariane({ rubrique: 'Simulateurs', page: 'Simuler mon prêt immobilier', retour: { libelle: 'Simulateurs', lien: '/espace', fragment: 'simulateurs' } }), dansEspace: true },
  },
  // CU-599 : découvrir le prêt immobilier, lien « Découvrir » de la carte « Crédit immobilier ».
  {
    path: 'decouvrir-pret-immobilier',
    loadComponent: () => import('./decouverte-immo/decouverte-immo-page').then((m) => m.DecouverteImmoPage),
    data: { ...ariane({ rubrique: 'Crédits', page: 'Découvrir le prêt immobilier', retour: { libelle: 'Crédits', lien: '/espace', fragment: 'credits' } }), dansEspace: true },
  },
  // CU-600 : dossier de prêt immobilier, « Commencer mon dossier » (Découvrir) et « Faire une demande » (carte « Crédit immobilier »).
  {
    path: 'dossier-pret-immobilier',
    loadComponent: () => import('./dossier-immo/dossier-immo-page').then((m) => m.DossierImmoPage),
    canDeactivate: [(page: DossierImmoPage) => page.peutQuitter()],
    data: ariane({ rubrique: 'Crédits', page: 'Mon dossier de prêt immobilier', retour: { libelle: 'Crédits', lien: '/espace', fragment: 'credits' } }),
  },
  // CU-363 : déclarer ses revenus et ses charges, lien « Déclarer mes revenus et mes charges » du simulateur de crédit.
  {
    path: 'situation-financiere',
    loadComponent: () => import('./credit/situation-financiere-page').then((m) => m.SituationFinancierePage),
    data: ariane({ rubrique: 'Simulateurs', parent: { libelle: 'Simuler un crédit', lien: '/simulateur-credit' }, page: 'Ma situation financière', retour: { libelle: 'Simuler un crédit', lien: '/simulateur-credit' } }),
  },
  // AV-09 (CU-334) / PER-10 (CU-317) : suivre son contrat (?contrat=<numéro>), bouton « Suivre mon contrat » de l'espace.
  {
    path: 'suivi',
    loadComponent: () => import('./suivi/suivi-page').then((m) => m.SuiviPage),
    data: { ...ariane({ rubrique: 'Mes comptes et contrats', page: 'Suivre mon contrat', retour: { libelle: 'Mes contrats', lien: '/espace', fragment: 'contrats' } }), recreerSi: ['contrat'] },
  },
];

const protegee = (route: Route): Route => ({ ...route, canActivate: [espaceProtege, ...(route.canActivate ?? [])] });

// CU-711 : adresse inconnue d'une cliente connectée, dans l'espace (en dernier : après toutes les pages existantes).
const INTROUVABLE_CONNECTEE: Route = { path: '**', canMatch: [connectee], component: PageIntrouvable, data: { dansEspace: true } };

/** Pages de l'espace, chacune protégée (CU-18), dans le gabarit unique du lot 2 (en-tête, menu, fil d'Ariane). */
export const ESPACE: Route = { path: '', component: GabaritEspace, canActivate: [espaceProtege], children: [...PAGES_DE_L_ESPACE, INTROUVABLE_CONNECTEE].map(protegee) };

export const routes: Routes = [
  ...PAGES_PUBLIQUES,
  ESPACE,
  // CU-711 : adresse inconnue d'un visiteur (ou session expirée).
  { path: '**', component: PageIntrouvable },
];
