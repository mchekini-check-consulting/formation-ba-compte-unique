import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';

// CU-355 : simulateur de crédit de la cliente connectée. Le serveur fait tous les calculs ; l'écran les affiche.

/** Hypothèses affichées avant la simulation. */
export interface ConditionsCredit {
  tauxNominalPct: number;
  tauxAssurancePct: number;
  montantMin: number;
  montantMax: number;
  dureeMinExclue: number;
  dureeMax: number;
  seuilEndettementPct: number;
  budgetConnu: boolean;
  information: string;
}

export interface SimulationCredit {
  id: number;
  montant: number;
  dureeMois: number;
  tauxNominalPct: number;
  tauxAssurancePct: number;
  mensualite: number;
  mensualiteHorsAssurance: number;
  assuranceMensuelle: number;
  taegPct: number;
  coutTotal: number;
  montantTotalDu: number;
  /** Vide tant que les revenus et charges de la cliente ne sont pas connus (CU-363). */
  tauxEndettementPct: number | null;
  seuilEndettementPct: number;
  simuleeLe: string;
  information: string;
}

@Injectable({ providedIn: 'root' })
export class SimulateurCreditService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/simulateur-credit`;

  conditions(): Observable<ConditionsCredit> {
    return this.http.get<ConditionsCredit>(this.url, { withCredentials: true });
  }

  simuler(montant: number, dureeMois: number): Observable<SimulationCredit> {
    return this.http.post<SimulationCredit>(`${this.url}/simulations`, { montant, dureeMois }, { withCredentials: true });
  }
}
