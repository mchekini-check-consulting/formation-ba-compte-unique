import { TypeProduit } from '../patrimoine/patrimoine';
import { Dossier } from './dossier-immo';

// CU-602 : situation détaillée de la cliente, commune à ses dossiers ; « soldé » et « utilise » dépendent du dossier.

export type PartieSituation = 'revenus' | 'charges' | 'epargne';

export type Contrat = 'CDI' | 'CDD' | 'FONCTIONNAIRE' | 'INTERIM' | 'AUTRE';
export const CONTRATS: { code: Contrat; libelle: string }[] = [
  { code: 'CDI', libelle: 'CDI' },
  { code: 'CDD', libelle: 'CDD' },
  { code: 'FONCTIONNAIRE', libelle: 'Fonctionnaire' },
  { code: 'INTERIM', libelle: 'Intérim' },
  { code: 'AUTRE', libelle: 'Autre' },
];

export type TypeCredit = 'AUTO' | 'IMMOBILIER' | 'TRAVAUX' | 'PERSONNEL' | 'RENOUVELABLE' | 'ETUDIANT' | 'AUTRE';
export const TYPES_CREDIT: { code: TypeCredit; libelle: string }[] = [
  { code: 'AUTO', libelle: 'Crédit auto' },
  { code: 'IMMOBILIER', libelle: 'Prêt immobilier' },
  { code: 'TRAVAUX', libelle: 'Crédit travaux' },
  { code: 'PERSONNEL', libelle: 'Prêt personnel' },
  { code: 'RENOUVELABLE', libelle: 'Crédit renouvelable' },
  { code: 'ETUDIANT', libelle: 'Prêt étudiant' },
  { code: 'AUTRE', libelle: 'Autre crédit' },
];

export type TypeEpargne = 'LIVRET' | 'EPARGNE_LOGEMENT' | 'ASSURANCE_VIE' | 'PER' | 'EPARGNE_SALARIALE' | 'TITRES' | 'AUTRE';
export const TYPES_EPARGNE: { code: TypeEpargne; libelle: string }[] = [
  { code: 'LIVRET', libelle: 'Livret' },
  { code: 'EPARGNE_LOGEMENT', libelle: 'Épargne logement (PEL, CEL)' },
  { code: 'ASSURANCE_VIE', libelle: 'Assurance vie' },
  { code: 'PER', libelle: 'PER (plan d’épargne retraite)' },
  { code: 'EPARGNE_SALARIALE', libelle: 'Épargne salariale' },
  { code: 'TITRES', libelle: 'Actions, compte-titres' },
  { code: 'AUTRE', libelle: 'Autre' },
];

export const LIBELLE_COMPTE: Record<TypeProduit, string> = { COMPTE_COURANT: 'Compte courant', LIVRET_A: 'Livret A', PER: 'PER', AV: 'Assurance vie', CREDIT: 'Crédit' };

/** le : vide si la partie n'est pas déclarée ; aVerifier : déclarée il y a 12 mois ou plus. */
export interface Declaration {
  le: string | null;
  aVerifier: boolean;
}

export interface CreditDeclare {
  id: number;
  type: TypeCredit;
  mensualite: number;
  capitalRestant: number;
  dateFin: string;
  banque: string | null;
  /** null : question pas encore posée pour ce projet, le crédit est compté. */
  solde: boolean | null;
  finitAvant: boolean;
}

export interface CompteBanque {
  cle: string;
  type: TypeProduit;
  reference: string;
  solde: number;
  utilise: number;
}

export interface EpargneDeclaree {
  id: number;
  type: TypeEpargne;
  montant: number;
  utilise: number;
}

export interface Situation {
  version: number;
  annee: number;
  revenus: {
    declaration: Declaration;
    /** numero : attribué par le serveur, à renvoyer ; il relie un salaire à ses bulletins (CU-604). */
    salaires: { numero: number; montant: number; contrat: Contrat; debut: string }[];
    primes: Record<string, number>;
    independant: Record<string, number>;
    pensionsRecues: number | null;
    loyersRecus: number | null;
  };
  charges: { declaration: Declaration; aucunCredit: boolean | null; credits: CreditDeclare[]; loyerActuel: number | null; loyerCompte: boolean; pensionVersee: number | null };
  epargne: { declaration: Declaration; epargnes: EpargneDeclaree[]; comptes: CompteBanque[]; perPropose: boolean; adultes: number | null; enfants: number | null };
  creditsBanque: { reference: string; montant: number; mensualite: number | null }[];
  messageCredits: string | null;
  messageComptes: string | null;
  premierRemboursement: string;
  calcul: {
    salaires: number; primes: number; primesAEtudier: boolean; independant: number; independantAEtudier: boolean; pensionsRecues: number;
    loyersRecus: number; loyersComptes: number | null; partLoyersPct: number | null; pensionVersee: number; revenus: number | null;
    mensualite: number | null; credits: number; loyer: number; tauxEffortPct: number | null;
  };
  seuilPct: number;
  messageEffort: string | null;
  /** Raison si le taux d'effort reste « À calculer ». */
  aCalculer: string | null;
  rappelConso: { revenusNets: number; loyerOuCreditImmobilier: number; creditsEnCours: number; declareeLe: string } | null;
}

export interface Ensemble {
  dossier: Dossier;
  situation: Situation;
}
