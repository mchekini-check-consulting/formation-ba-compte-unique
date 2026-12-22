import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';
import { eurosCourts } from '../arbitrage/arbitrage';
import { ModeGestion } from '../gestion/gestion';

export type OptionFiscale = 'PFU' | 'BAREME';

/** Étape « saisie » ; supports : à choisir, en gestion libre seulement. */
export interface PreparationRachat {
  numeroContrat: string;
  mode: ModeGestion;
  minimum: number;
  disponible: number;
  compte: string;
  supports: { codeSupport: string; nom: string; disponible: number }[];
  /** Contrat de moins de 8 ans à l'exécution : impôt au choix. */
  optionPossible: boolean;
  /** Choix déjà fait pour l'année d'exécution. */
  optionFixee: OptionFiscale | null;
  anneeExecution: number;
}

export interface DemandeRachat {
  id: string;
  numeroContrat: string;
  montant: number;
  support: string | null;
  option: OptionFiscale | null;
}

/** Récapitulatif (A_SIGNER) ou confirmation (SIGNE) ; tout est estimé jusqu'à l'exécution. */
export interface Rachat {
  id: string;
  numeroContrat: string;
  montant: number;
  repartition: { codeSupport: string; nom: string; montant: number }[];
  /** Vide pour un contrat de 8 ans ou plus. */
  optionFiscale: OptionFiscale | null;
  optionFixee: boolean;
  gains: number;
  abattementUtilise: number;
  abattementRestant: number;
  /** Vide avec l'option barème : ni calculé ni prélevé. */
  impot: number | null;
  prelevementsSociaux: number;
  net: number;
  compte: string;
  dateExecutionPrevue: string;
  aPartirDu: boolean;
  delai: string;
  virements: { montant: number; net: number; delai: string; plusTard: boolean }[];
  anneeExecution: number;
  anneeSuivante: boolean;
  statut: 'A_SIGNER' | 'SIGNE';
  codeEnvoyeLe: string | null;
  signeLe: string | null;
}

export interface MontantsRachat {
  montant: number;
  gains: number;
  abattement: number;
  impot: number | null;
  prelevementsSociaux: number;
  net: number;
}

/** Une ligne de « Mes rachats » (suivi). */
export interface RachatSuivi {
  id: string;
  demandeLe: string;
  dateExecutionPrevue: string;
  aPartirDu: boolean;
  estimation: MontantsRachat;
  supports: { codeSupport: string; nom: string; montant: number; estimation: boolean; statut: string; motif: string | null }[];
  /** Montants réels, un virement par nuit d'exécution ; verseLe vide : pas encore versé. */
  virements: { montants: MontantsRachat; verseLe: string | null }[];
}

export const messageMinimum = (minimum: number) => `Le montant minimum d'un rachat est de ${eurosCourts(minimum)}`;
/** Refus du serveur quand il resterait moins de 60 € : la clôture (CU-341) est proposée, « Bientôt ». */
export const SOLDE_MINIMUM = 'Le solde minimum est de 60 €. Vous pouvez racheter la totalité du contrat';

// AV-11 (CU-340) : rachat partiel d'une assurance vie (/rachats). Tous les contrôles et calculs sont faits par le
// serveur ; l'écran refait seulement le minimum et le disponible pour guider la saisie.
@Injectable({ providedIn: 'root' })
export class RachatService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/rachats`;

  // withCredentials : le cookie de session part vers le gateway (autre adresse que l'écran, CU-417).
  preparer(contrat: string): Observable<PreparationRachat> {
    return this.http.get<PreparationRachat>(`${this.url}/preparation`, { params: { contrat }, withCredentials: true });
  }

  saisir(demande: DemandeRachat): Observable<Rachat> {
    return this.http.post<Rachat>(this.url, demande, { withCredentials: true });
  }

  envoyerCode(id: string): Observable<Rachat> {
    return this.http.post<Rachat>(`${this.url}/${id}/code`, {}, { withCredentials: true });
  }

  signer(id: string, code: string): Observable<Rachat> {
    return this.http.post<Rachat>(`${this.url}/${id}/signature`, { code }, { withCredentials: true });
  }
}
