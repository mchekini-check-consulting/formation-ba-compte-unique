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

/** CU-357 : fiche d'information d'une simulation, remplie depuis la simulation. */
export interface FicheCredit {
  simulationId: number;
  version: string;
  preteur: string;
  typeCredit: string;
  montant: number;
  dureeMois: number;
  tauxNominalPct: number;
  taegPct: number;
  mensualite: number;
  assuranceMensuelle: number;
  tauxAssurancePct: number;
  coutTotal: number;
  montantTotalDu: number;
  mentions: string[];
  ouverteLe: string;
  lue: boolean;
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

  /** CU-357 : ouvre la fiche (l'ouverture est enregistrée côté serveur). */
  ouvrirFiche(simulationId: number): Observable<FicheCredit> {
    return this.http.post<FicheCredit>(`${this.url}/simulations/${simulationId}/fiche`, null, { withCredentials: true });
  }

  /** CU-357 : coche « J'ai lu la fiche d'information ». */
  cocherFiche(simulationId: number): Observable<FicheCredit> {
    return this.http.post<FicheCredit>(`${this.url}/simulations/${simulationId}/fiche/lue`, null, { withCredentials: true });
  }

  /** CU-366 : demande déjà faite depuis cette simulation (200), ou demande possible (204 : null). */
  preparerDemande(simulationId: number): Observable<DemandeCredit | null> {
    return this.http.get<DemandeCredit | null>(`${this.url}/simulations/${simulationId}/demande`, { withCredentials: true });
  }

  /** CU-366 : « Valider ma demande ». */
  demander(simulationId: number): Observable<DemandeCredit> {
    return this.http.post<DemandeCredit>(`${this.url}/simulations/${simulationId}/demande`, null, { withCredentials: true });
  }
}

/** CU-366 : demande de crédit, statut « Demandée » ou « Refusée » (motif). */
export interface DemandeCredit {
  id: number;
  simulationId: number;
  montant: number;
  dureeMois: number;
  statut: string;
  motif: string | null;
  demandeeLe: string;
}
