import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';
import { Comparaison } from '../simulateurs/comparaison-offres';

// CU-548 (AV-18) / CU-549 (AV-19) : simulateur d'assurance vie. Le backend fait tous les calculs (moteur unique,
// réutilisé par les simulateurs suivants) ; l'écran saisit, contrôle les limites et affiche. Rien n'est enregistré.

export type Frequence = 'MENSUELLE' | 'TRIMESTRIELLE' | 'AUCUNE';
export type ProfilGestion = 'PRUDENT' | 'EQUILIBRE' | 'DYNAMIQUE';

/** Valeurs pré-remplies d'un mode de gestion ; profil et part vides en gestion libre. */
export interface GestionAv {
  profil: ProfilGestion | null;
  partFondsEurosPct: number | null;
  rendementUcPct: number;
  fraisUcPct: number;
}

export interface FiscaliteAv {
  debutValidite: string;
  tauxForfaitairePct: number;
  tauxReduitPct: number;
  abattementSeul: number;
  abattementCouple: number;
  seuilVersements: number;
  tauxPrelevementsSociauxPct: number;
  ancienneteAns: number;
}

export interface HypothesesAv {
  rendementFondsEurosPct: number;
  dateTauxFondsEuros: string | null;
  fraisFondsEurosPct: number;
  fraisFondsEurosProvisoires: boolean;
  profils: GestionAv[];
  gestionLibre: GestionAv;
  rendementsUcProvisoires: boolean;
  /** Nos frais sur versement. */
  fraisVersementPct: number;
  limites: {
    versementInitialMin: number;
    versementMax: number;
    dureeMinAns: number;
    dureeMaxAns: number;
    rendementMaxPct: number;
    fraisMaxPct: number;
    fraisVersementMaxPct: number;
  };
  fiscalite: FiscaliteAv;
  mentions: string[];
}

export interface DemandeAv {
  versementInitial: number;
  versementProgramme: number;
  frequence: Frequence;
  dureeAns: number;
  profil: ProfilGestion | null;
  partFondsEurosPct: number | null;
  rendementFondsEurosPct: number;
  rendementUcPct: number;
  fraisFondsEurosPct: number;
  fraisUcPct: number;
  fraisVersementPct: number;
  couple: boolean;
}

/** Montants en euros entiers. */
export interface ResultatAv {
  /** Frais sur versement compris. */
  versementsCumules: number;
  /** Versements moins les frais sur versement. */
  montantInvesti: number;
  capital: number;
  gains: number;
  /** Frais de gestion et frais sur versement. */
  fraisEstimes: number;
  partFondsEurosPct: number;
  annees: { annee: number; verse: number; gains: number; capital: number }[];
  sortie: {
    ancienneteAns: number;
    gainsFondsEuros: number;
    gainsUc: number;
    /** Frais sur versement, déduits des gains. */
    fraisVersement: number;
    /** Base des prélèvements sociaux à la sortie. */
    gainsSoumis: number;
    /** Vide avant l'ancienneté de référence (8 ans). */
    abattement: number | null;
    impot: number;
    prelevementsSociaux: number;
    capitalNet: number;
    /** Vides à partir de 8 ans : économie d'impôt, sur les mêmes gains, d'une sortie à 8 ans. */
    anneesRestantes: number | null;
    economieImpot: number | null;
  };
}

@Injectable({ providedIn: 'root' })
export class SimulateurAvService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/simulateur-av`;

  hypotheses(): Observable<HypothesesAv> {
    return this.http.get<HypothesesAv>(this.url);
  }

  simuler(demande: DemandeAv): Observable<Comparaison<ResultatAv>> {
    return this.http.post<Comparaison<ResultatAv>>(`${this.url}/simulations`, demande);
  }
}

// « Ouvrir mon assurance vie » (BA, 17/12/2026) : la simulation est gardée dans ce navigateur seulement (localStorage),
// 24 heures au plus, pour être retrouvée à la souscription après la connexion ou l'ouverture de compte ; effacée après
// la souscription ou à l'expiration. CU-708 : seulement les versements, la fréquence et la durée ; ni frais, ni rendement, ni
// capital, ni donnée d'identité (le capital gardé par l'ancienne version est ignoré).

const CLE = 'simulation-assurance-vie';
export const CONSERVATION_MS = 24 * 60 * 60 * 1000;

/** versementProgramme et frequence : repris pour pré-remplir les versements programmés quand AV-04 sera livrée. */
export interface SimulationGardee {
  versementInitial: number;
  versementProgramme: number;
  frequence: Frequence;
  dureeAns: number;
}

export function garderSimulation(s: SimulationGardee, maintenant = Date.now()): void {
  try {
    localStorage.setItem(CLE, JSON.stringify({ ...s, expireLe: maintenant + CONSERVATION_MS }));
  } catch {
    // Stockage refusé par le navigateur : la souscription s'affiche simplement sans la simulation.
  }
}

/** Simulation gardée encore valable ; expirée ou illisible, elle est effacée et la souscription s'affiche normalement. */
export function lireSimulation(maintenant = Date.now()): SimulationGardee | null {
  try {
    const s = JSON.parse(localStorage.getItem(CLE) ?? 'null');
    const nombres = s && ['versementInitial', 'versementProgramme', 'dureeAns', 'expireLe']
      .every((c) => typeof s[c] === 'number' && Number.isFinite(s[c]));
    if (nombres && ['MENSUELLE', 'TRIMESTRIELLE', 'AUCUNE'].includes(s.frequence) && s.expireLe > maintenant) {
      return { versementInitial: s.versementInitial, versementProgramme: s.versementProgramme, frequence: s.frequence, dureeAns: s.dureeAns };
    }
  } catch {
    // Valeur illisible : traitée comme absente.
  }
  effacerSimulation();
  return null;
}

export function effacerSimulation(): void {
  try {
    localStorage.removeItem(CLE);
  } catch {
    // Rien à effacer.
  }
}
