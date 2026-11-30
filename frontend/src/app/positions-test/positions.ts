import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';

/** Position d'un contrat ; parts, prix moyen et VL vides pour le fonds en euros. */
export interface PositionContrat {
  support: string;
  nombreParts: number | null;
  prixMoyen: number | null;
  montantInvesti: number;
  valeurLiquidative: number | null;
  valorisation: number | null;
}

export interface MouvementRegistre {
  id: string;
  dateValeur: string;
  support: string;
  type: string;
  sens: string;
  nombreParts: number | null;
  valeurLiquidative: number | null;
  montant: number;
  mouvementAnnule: string | null;
  annule: boolean;
  evenementOrigine: string | null;
  dateMetier: string;
}

export interface ContratRegistre {
  numeroContrat: string;
  positions: PositionContrat[];
  primesNettes: number;
  mouvements: MouvementRegistre[];
  instantane: { dateMetier: string; calculeLe: string; positions: PositionContrat[] } | null;
}

export interface PurgeTest {
  purgeLe: string;
  contrats: string;
  mouvements: number;
}

export interface AccueilPositions {
  contrats: string[];
  purges: PurgeTest[];
}

export interface Recalcul {
  dateInstantane: string;
  identique: boolean;
  mouvementsDepuis: boolean;
  recalcul: PositionContrat[];
  instantane: PositionContrat[];
}

// CU-378 (TECH-10) : routes /test/positions du backend (absentes en preprod et prod : 404).
@Injectable({ providedIn: 'root' })
export class PositionsTestService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/test/positions`;

  accueil(): Observable<AccueilPositions> {
    return this.http.get<AccueilPositions>(this.url);
  }

  contrat(numero: string): Observable<ContratRegistre> {
    return this.http.get<ContratRegistre>(`${this.url}/contrat`, { params: new HttpParams().set('contrat', numero) });
  }

  recalculer(numero: string): Observable<Recalcul> {
    return this.http.post<Recalcul>(`${this.url}/recalcul`, null, { params: new HttpParams().set('contrat', numero) });
  }

  /** Annulation puis nouveau mouvement : parts pour une unité de compte, euros pour le fonds en euros. */
  corriger(mouvement: string, quantite: number): Observable<ContratRegistre> {
    return this.http.post<ContratRegistre>(`${this.url}/mouvements/${encodeURIComponent(mouvement)}/correction`, { quantite });
  }
}
