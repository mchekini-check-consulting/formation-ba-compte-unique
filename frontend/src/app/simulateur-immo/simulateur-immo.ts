import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';

// CU-589 (CRE-16) : simulateur de prêt immobilier. Le backend fait tous les calculs et contrôles ; les montants sont dans
// le corps de la demande, jamais dans l'adresse. Rien n'est gardé dans le navigateur.

export type TypeBien = 'ANCIEN' | 'NEUF' | 'CONSTRUCTION';
export type UsageBien = 'RESIDENCE_PRINCIPALE' | 'RESIDENCE_SECONDAIRE' | 'LOCATION';
export type NatureLogement = 'LOYER' | 'PRET_GARDE' | 'PRET_SOLDE';

export interface HypothesesImmo {
  taux: { durees: string; tauxPct: number }[];
  tauxAssurancePct: number;
  fraisDossier: number;
  garantiePct: number;
  seuilEffortPct: number;
  mentions: string[];
  /** Cliente connectée, déclaration de moins de 12 mois (CU-363) ; logement : loyer ou crédit immobilier. */
  declaration: { revenus: number; creditsGardes: number; logement: number } | null;
}

export interface DemandeImmo {
  projet: { typeBien: TypeBien | null; usage: UsageBien | null; prix: number | null; travaux: number | null; frais: number | null; apport: number | null };
  dureeAns: number | null;
  charges: { revenus: number | null; creditsGardes: number | null; logement: number | null; nature: NatureLogement | null };
}

export interface ResultatImmo {
  montant: number;
  dureeAns: number;
  mensualite: number;
  assuranceMensuelle: number;
  taegPct: number;
  tauxUsurePct: number;
  coutTotal: number;
  coutInterets: number;
  coutAssurance: number;
  fraisDossier: number;
  fraisGarantie: number;
  tauxNominalPct: number;
  tauxAssurancePct: number;
  /** Vide : « À calculer ». */
  tauxEffortPct: number | null;
  seuilEffortPct: number;
  /** Au-delà du seuil : message et solutions possibles. */
  alerteEffort: string | null;
}

@Injectable({ providedIn: 'root' })
export class SimulateurImmoService {
  private readonly http = inject(HttpClient);

  hypotheses(cliente: boolean): Observable<HypothesesImmo> {
    return this.http.get<HypothesesImmo>(this.url(cliente));
  }

  /** Cliente connectée : la simulation est enregistrée ; visiteuse : rien ne l'est. */
  simuler(demande: DemandeImmo, cliente: boolean): Observable<ResultatImmo> {
    return this.http.post<ResultatImmo>(`${this.url(cliente)}/simulations`, demande);
  }

  private url(cliente: boolean): string {
    return `${apiBase('backend')}/${cliente ? 'mon-simulateur-credit-immo' : 'simulateur-credit-immo'}`;
  }
}
