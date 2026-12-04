import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';

// PER-08 (CU-315), décisions PO du 04/12/2026 : part déductible des versements PER et situation fiscale de la cliente.
// Le serveur fait tous les calculs ; l'écran les affiche, libellés « estimation ».

export type Motif = 'APRES_70_ANS' | 'PLAFOND_NON_SAISI' | 'PLAFOND_ANNEE_PRECEDENTE' | 'PLAFOND_ANNEE_FUTURE';

/** Part déductible d'un versement PER (récapitulatif, puis confirmation). */
export interface EstimationFiscale {
  montant: number;
  dateEncaissement: string;
  annee: number;
  partDeductible: number;
  partNonDeductible: number;
  tmi: number | null;
  plafond: number | null;
  anneePlafond: number | null;
  plafondRestant: number | null;
  economieEstimee: number;
  motif: Motif | null;
  message: string | null;
  information: string;
}

/** Une valeur de l'historique : saisie sur la page ou reprise du dernier questionnaire validé. */
export interface Situation {
  plafondEuros: number;
  anneePlafond: number | null;
  tmi: number | null;
  saisieLe: string | null;
  origine: 'SAISIE' | 'QUESTIONNAIRE';
}

export interface VersementAnnee {
  dateEncaissement: string;
  numeroContrat: string | null;
  montant: number;
  partDeductible: number;
  partNonDeductible: number;
}

export interface SituationFiscale {
  enVigueur: Situation | null;
  historique: Situation[];
  annee: number;
  versements: VersementAnnee[];
  totalDeductible: number;
  plafondRestant: number | null;
  economieEstimee: number;
  message: string | null;
  information: string;
}

export interface SaisieSituation {
  plafondEuros: string;
  anneePlafond: number | null;
  tmi: number | null;
}

export const TMI = [0, 11, 30, 41, 45];

/** Les motifs qui invitent la cliente à saisir ou mettre à jour son plafond (lien vers la page). */
export const INVITATION: Motif[] = ['PLAFOND_NON_SAISI', 'PLAFOND_ANNEE_PRECEDENTE', 'PLAFOND_ANNEE_FUTURE'];

// GET / POST /situation-fiscale (session obligatoire).
@Injectable({ providedIn: 'root' })
export class FiscaliteService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/situation-fiscale`;

  // withCredentials : le cookie de session part vers le gateway (autre adresse que l'écran, CU-417).
  situation(): Observable<SituationFiscale> {
    return this.http.get<SituationFiscale>(this.url, { withCredentials: true });
  }

  saisir(saisie: SaisieSituation): Observable<SituationFiscale> {
    return this.http.post<SituationFiscale>(this.url, saisie, { withCredentials: true });
  }
}
