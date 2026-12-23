import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';
import type { Methode, Tranche } from './avis-imposition';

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

/** Une valeur de l'historique : saisie sur la page, avis importé ou questionnaire validé (année et TMI vides : non répondu). */
export interface Situation {
  /** Ligne enregistrée (CU-570) ; vide pour le questionnaire. */
  id?: number | null;
  plafondEuros: number;
  anneePlafond: number | null;
  tmi: number | null;
  saisieLe: string | null;
  origine: 'SAISIE' | 'QUESTIONNAIRE' | 'AVIS_IMPOSITION';
  /** CU-545 : méthode de lecture de l'avis (texte du PDF ou OCR), vide sinon. */
  methode?: Methode | null;
}

export interface VersementAnnee {
  dateEncaissement: string;
  numeroContrat: string | null;
  montant: number;
  /** CU-569 : total remboursé ; les parts sont celles après remboursement. */
  montantRembourse?: number;
  partDeductible: number;
  partNonDeductible: number;
}

/** CU-572 : versements PER signés d'une année ; année passée : économie avec la TMI de chaque versement. */
export interface AnneeVersements {
  annee: number;
  versements: VersementAnnee[];
  totalDeductible: number;
  economieEstimee: number;
  information: string;
}

export interface SituationFiscale {
  enVigueur: Situation | null;
  historique: Situation[];
  annee: number;
  /** CU-572 : année en cours et années avec un versement signé, de la plus récente à la plus ancienne. */
  annees: number[];
  versements: VersementAnnee[];
  totalDeductible: number;
  plafondRestant: number | null;
  economieEstimee: number;
  message: string | null;
  information: string;
  /** CU-545 : la cliente a 70 ans ou plus aujourd'hui (économie affichée : 0 €). */
  apres70Ans?: boolean;
}

export interface SaisieSituation {
  plafondEuros: string;
  anneePlafond: number | null;
  tmi: number | null;
}

/** CU-545 : seules valeurs envoyées après la lecture de l'avis (ni revenu, ni nombre de parts, ni identité). */
export interface ImportAvis {
  plafondEuros: string;
  anneePlafond: number | null;
  tmi: number | null;
  methode: Methode;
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

  versements(annee: number): Observable<AnneeVersements> {
    return this.http.get<AnneeVersements>(`${this.url}/versements/${annee}`, { withCredentials: true });
  }

  saisir(saisie: SaisieSituation): Observable<SituationFiscale> {
    return this.http.post<SituationFiscale>(this.url, saisie, { withCredentials: true });
  }

  // CU-545 : POST /situation-fiscale/avis (valeurs confirmées, rien d'autre) ; GET /situation-fiscale/bareme/{année}.
  importer(avis: ImportAvis): Observable<SituationFiscale> {
    const corps: ImportAvis = { plafondEuros: avis.plafondEuros, anneePlafond: avis.anneePlafond, tmi: avis.tmi, methode: avis.methode };
    return this.http.post<SituationFiscale>(`${this.url}/avis`, corps, { withCredentials: true });
  }

  bareme(anneeRevenus: number): Observable<Tranche[]> {
    return this.http.get<Tranche[]>(`${this.url}/bareme/${anneeRevenus}`, { withCredentials: true });
  }
}
