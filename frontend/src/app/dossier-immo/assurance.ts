import { FichierDepose } from './documents';
import { Dossier } from './dossier-immo';
import { ContenuPlan } from './plan';

// CU-606 : assurance du prêt. Le serveur décide et calcule tout ; aucune donnée de santé.

export type TypeAssurance = 'BANQUE' | 'AUTRE';

/** Règle 19 : avec un autre assureur, le TAEG et le taux annuel de l'assurance sont des estimations. */
export const siEstimation = (type: TypeAssurance | null | undefined): string => (type === 'AUTRE' ? ' (estimation)' : '');
export type EtatAssurance = 'A_ENVOYER' | 'EN_ATTENTE' | 'EN_ETUDE' | 'ACCEPTEE' | 'AVEC_CONDITIONS' | 'REFUSEE';

/** Reprise dans le dossier, pour toutes les étapes. */
export interface ResumeAssurance {
  /** Un plan a déjà été validé. */
  ouverte: boolean;
  planAJour: boolean;
  /** Assurance confirmée, vide sinon. */
  type: TypeAssurance | null;
  nomAssureur: string | null;
  aRevoir: boolean;
  contratDepose: boolean;
}

export interface GarantieAssurance {
  code: string;
  libelle: string;
  explication: string;
}

export interface CoutAssurance {
  mensuel: number;
  huitAns: number;
  total: number;
  /** Vide si le prêt a changé depuis. */
  tauxAnnuelPct: number | null;
}

export interface ChoixAssurance {
  numero: number;
  type: TypeAssurance;
  nomAssureur: string | null;
  etat: EtatAssurance;
  sansQuestionnaire: boolean;
  cout: CoutAssurance;
  aRevoir: string[];
  /** Montants à confirmer, vide si rien n'est à confirmer. */
  plan: ContenuPlan | null;
  messageUsure: string | null;
  contrat: FichierDepose | null;
  /** Remplacer ce choix efface son contrat. */
  contratEfface: boolean;
  garantiesManquantes: GarantieAssurance[];
  texteRefus: string | null;
  demandeLe: string;
  reponseLe: string | null;
  confirmeLe: string | null;
}

export interface Assurance {
  /** Raison si rien ne peut être changé. */
  lecture: string | null;
  ficheLe: string | null;
  garanties: GarantieAssurance[];
  /** Vide sans taux du jour. */
  banque: CoutAssurance | null;
  pretsEnCours: { id: number; capitalRestant: number; banque: string | null; part: number | null }[];
  enCours: ChoixAssurance | null;
  confirmee: ChoixAssurance | null;
}

export interface EnsembleAssurance {
  dossier: Dossier;
  assurance: Assurance;
}

export interface ContratAssurance {
  nom: string;
  coutTotal: number | null;
  coutHuitAns: number | null;
  /** Vide : le contrat déjà déposé est renvoyé. */
  fichier: File | null;
}
