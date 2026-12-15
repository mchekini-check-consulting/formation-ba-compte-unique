import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';

// CU-363 : revenus, charges et crédits en cours de la cliente connectée (montants mensuels en euros).

export interface SaisieSituation {
  revenusNets: number;
  loyerOuCreditImmobilier: number;
  creditsEnCours: number;
}

/** Montants vides si rien n'a été déclaré ; aJour faux et message si la déclaration date de plus de 12 mois. */
export interface EtatSituation {
  revenusNets: number | null;
  loyerOuCreditImmobilier: number | null;
  creditsEnCours: number | null;
  declareeLe: string | null;
  aJour: boolean;
  message: string | null;
}

@Injectable({ providedIn: 'root' })
export class SituationFinanciereService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/situation-financiere`;

  consulter(): Observable<EtatSituation> {
    return this.http.get<EtatSituation>(this.url, { withCredentials: true });
  }

  declarer(saisie: SaisieSituation): Observable<EtatSituation> {
    return this.http.put<EtatSituation>(this.url, saisie, { withCredentials: true });
  }
}
