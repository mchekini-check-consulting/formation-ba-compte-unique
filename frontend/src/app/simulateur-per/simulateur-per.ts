import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';
import { ProfilGestion } from '../simulateur-av/simulateur-av';
import { Comparaison } from '../simulateurs/comparaison-offres';

// CU-555 (PER-27), CU-556 (PER-28), CU-557 (PER-29) : simulateur PER. Le backend fait tous les calculs (moteur unique) ;
// l'écran saisit, contrôle les limites et affiche. Rien n'est enregistré : revenus et plafonds ne quittent pas le calcul.

export type TypeSortie = 'CAPITAL' | 'RENTE' | 'MIXTE';

export interface GestionPer {
  profil: ProfilGestion | null;
  partFondsEurosPct: number | null;
  rendementUcPct: number;
  fraisUcPct: number;
}

export interface FiscalitePer {
  debutValidite: string;
  passParAnnee: string;
  reportParAnneePlafond: string;
  tauxPlafondPct: number;
  passMax: number;
  ageLimiteDeduction: number;
  tauxForfaitairePct: number;
  tauxPrelevementsSociauxPct: number;
  abattementRentePct: number;
  fractionRenteParAge: string;
}

export interface HypothesesPer {
  anneeEnCours: number;
  rendementFondsEurosPct: number;
  dateTauxFondsEuros: string | null;
  fraisFondsEurosPct: number;
  profils: GestionPer[];
  gestionLibre: GestionPer;
  /** Grille de sécurisation de la gestion pilotée : part sécurisée à partir de anneesMin années avant le départ. */
  grille: { profil: ProfilGestion; anneesMin: number; partSecuriseePct: number }[];
  /** Rendements des unités de compte et taux de conversion en rente pas encore validés par la conformité. */
  provisoires: boolean;
  /** Taux de conversion en rente (%) par âge de départ. */
  tauxConversionPct: Record<string, number>;
  plafondMinimum: number;
  tmis: number[];
  /** Nos frais sur versement. */
  fraisVersementPct: number;
  limites: {
    ageActuelMin: number;
    ageActuelMax: number;
    ageDepartMin: number;
    ageDepartMax: number;
    ageDepartDefaut: number;
    versementMax: number;
    rendementMaxPct: number;
    fraisMaxPct: number;
    fraisVersementMaxPct: number;
  };
  fiscalite: FiscalitePer;
  mentions: string[];
}

export interface DemandePer {
  ageActuel: number;
  ageDepart: number;
  versementInitial: number;
  versementMensuel: number;
  versementAnnuel: number;
  plafondAnnee: number;
  plafondsDetailles: boolean;
  reports: { annee: number; montant: number }[];
  revenuProfessionnel: number | null;
  utiliserPlafondConjoint: boolean;
  plafondConjoint: number | null;
  ageConjoint: number | null;
  tmi: number | null;
  modePrecis: boolean;
  revenuImposable: number | null;
  parts: number | null;
  profil: ProfilGestion | null;
  partFondsEurosPct: number | null;
  rendementFondsEurosPct: number;
  rendementUcPct: number;
  fraisFondsEurosPct: number;
  fraisUcPct: number;
  fraisVersementPct: number;
  sortie: TypeSortie;
  partCapitalPct: number | null;
  tmiRetraite: number;
}

export interface AnneePer {
  annee: number;
  age: number;
  verse: number;
  deduit: number;
  nonDeduit: number;
  economie: number;
  partFondsEurosPct: number;
  /** Palier de la grille (années avant le départ) ; vide en gestion libre. */
  palier: number | null;
  capital: number;
}

/** Montants en euros entiers. */
export interface ResultatPer {
  versementsCumules: number;
  versementsDeduits: number;
  versementsNonDeduits: number;
  /** Versements moins les frais sur versement. */
  montantInvesti: number;
  capital: number;
  gains: number;
  /** Frais de gestion et frais sur versement. */
  fraisEstimes: number;
  economiesImpot: number;
  effortReel: number;
  /** Mode précis : impôt du foyer avant et après le versement déduit de la première année ; vide sinon. */
  impotPremiereAnnee: { annee: number; impotAvant: number; impotApres: number } | null;
  annees: AnneePer[];
  plafondsRestants: { annee: number; montant: number; jusquEn: number }[];
  messages: { code: string; texte: string }[];
  sortie: {
    type: TypeSortie;
    partCapitalPct: number;
    capital: { montant: number; impotVersements: number; impotGains: number; prelevementsGains: number; optionBareme: number; capitalNet: number } | null;
    rente: { capitalConverti: number; tauxConversionPct: number; renteBrute: number; impot: number; prelevementsSociaux: number; renteNette: number; renteNetteMensuelle: number } | null;
    /** gainFiscalReel = economiesPartCapital (part en capital × économies) − impôt sur les versements déduits de cette partie. */
    bilan: { economies: number; economiesPartCapital: number; impotVersements: number; gainFiscalReel: number; rendementNetAnnuelPct: number | null };
  };
}

@Injectable({ providedIn: 'root' })
export class SimulateurPerService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/simulateur-per`;

  hypotheses(): Observable<HypothesesPer> {
    return this.http.get<HypothesesPer>(this.url);
  }

  simuler(demande: DemandePer): Observable<Comparaison<ResultatPer>> {
    return this.http.post<Comparaison<ResultatPer>>(`${this.url}/simulations`, demande);
  }
}

// « Ouvrir mon PER » (comme l'assurance vie, BA 17/12/2026) : la simulation est gardée dans ce navigateur seulement
// (localStorage), 24 heures au plus, pour l'encadré « Votre simulation » de la souscription PER ; effacée après la
// signature ou à l'expiration. CU-708 : seulement les versements et l'âge de départ ; ni frais, ni rendement, ni capital, ni
// revenu, ni plafond, ni donnée d'identité.

const CLE = 'simulation-per';
export const CONSERVATION_MS = 24 * 60 * 60 * 1000;

export interface SimulationPerGardee {
  versementInitial: number;
  versementMensuel: number;
  versementAnnuel: number;
  ageDepart: number;
}

export function garderSimulationPer(s: SimulationPerGardee, maintenant = Date.now()): void {
  try {
    localStorage.setItem(CLE, JSON.stringify({ ...s, expireLe: maintenant + CONSERVATION_MS }));
  } catch {
    // Stockage refusé par le navigateur : la souscription s'affiche simplement sans la simulation.
  }
}

/** Simulation gardée encore valable ; expirée ou illisible, elle est effacée et la souscription s'affiche normalement. */
export function lireSimulationPer(maintenant = Date.now()): SimulationPerGardee | null {
  try {
    const garde = JSON.parse(localStorage.getItem(CLE) ?? 'null');
    // Gardée par l'ancienne version : sans versement annuel, et avec un capital qui est ignoré.
    const s = garde && { versementAnnuel: 0, ...garde };
    const nombres = s && ['versementInitial', 'versementMensuel', 'versementAnnuel', 'ageDepart', 'expireLe']
      .every((c) => typeof s[c] === 'number' && Number.isFinite(s[c]));
    if (nombres && s.expireLe > maintenant) {
      return { versementInitial: s.versementInitial, versementMensuel: s.versementMensuel, versementAnnuel: s.versementAnnuel, ageDepart: s.ageDepart };
    }
  } catch {
    // Valeur illisible : traitée comme absente.
  }
  effacerSimulationPer();
  return null;
}

export function effacerSimulationPer(): void {
  try {
    localStorage.removeItem(CLE);
  } catch {
    // Rien à effacer.
  }
}
