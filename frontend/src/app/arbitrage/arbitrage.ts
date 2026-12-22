import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';
import { ModeGestion, Produit } from '../gestion/gestion';
import { INSECABLE } from '../suivi/suivi';
import { SupportEligible } from '../supports/supports';

/** Un support détenu : encours, montant disponible (hors ordres en cours) et s'il a un ordre en cours. */
export interface SupportDepart {
  codeSupport: string;
  nom: string;
  fondsEuros: boolean;
  encours: number;
  disponible: number;
  ordreEnCours: boolean;
}

/** Étape « saisie » : fermée hors gestion libre ; arrivées = UC éligibles (le fonds en euros est ajouté par l'écran). */
export interface PreparationArbitrage {
  numeroContrat: string;
  produit: Produit;
  mode: ModeGestion;
  ouvert: boolean;
  minimum: number;
  dateExecutionPrevue: string;
  delai: string;
  codeFondsEuros: string;
  departs: SupportDepart[];
  arrivees: SupportEligible[];
  /** Pourquoi aucune UC n'est proposée (profil à valider, demande PPE en cours) ; null sinon. */
  messageArrivees: string | null;
}

export interface DemandeArbitrage {
  id: string;
  numeroContrat: string;
  supportDepart: string;
  supportArrivee: string;
  /** Vide pour « Tout arbitrer ». */
  montant: number | null;
  totalite: boolean;
}

/** Récapitulatif (statut null, rien d'enregistré) ou confirmation (statut de l'ordre). */
export interface Arbitrage {
  id: string;
  numeroContrat: string;
  produit: Produit;
  supportDepart: string;
  nomDepart: string;
  supportArrivee: string;
  nomArrivee: string;
  montant: number;
  /** Une UC est vendue : le montant sera connu à la valeur liquidative. */
  estimation: boolean;
  totalite: boolean;
  /** « Tout arbitrer » sur le disponible alors qu'un ordre est déjà en cours : un petit reste est possible. */
  ordreEnCours: boolean;
  frais: number;
  dateExecutionPrevue: string;
  delai: string;
  statut: string | null;
  /** VL non quotidienne au départ ou à l'arrivée : date d'exécution prévue « à partir du ». */
  aPartirDu: boolean;
}

/** Une ligne de « Mes arbitrages » (suivi). */
export interface ArbitrageSuivi {
  id: string;
  supportDepart: string;
  nomDepart: string;
  supportArrivee: string;
  nomArrivee: string;
  montant: number;
  estimation: boolean;
  statut: 'demandé' | 'en cours' | 'exécuté' | 'rejeté' | 'annulé';
  demandeLe: string;
  dateExecutionPrevue: string;
  dateValeur: string | null;
  motif: string | null;
  /** Entre deux UC : vente faite, achat pas encore (montant hors valeur de l'épargne en attendant). */
  achatAVenir: boolean;
  /** VL non quotidienne au départ ou à l'arrivée : date d'exécution prévue « à partir du ». */
  aPartirDu: boolean;
}

/** « 2 000 € », « 26,96 € » : centimes seulement s'il y en a (messages des règles, comme le serveur). */
export function eurosCourts(valeur: number): string {
  const centimes = Math.round(valeur * 100);
  const [entier, decimales] = (centimes / 100).toFixed(2).split('.');
  const groupe = entier.replace(/\B(?=(\d{3})+(?!\d))/g, INSECABLE);
  return `${groupe}${centimes % 100 === 0 ? '' : ',' + decimales}${INSECABLE}€`;
}

export const messageMinimum = (minimum: number) => `Le montant minimum par support est de ${eurosCourts(minimum)}`;
export const messageDisponible = (disponible: number) => `Montant disponible : ${eurosCourts(disponible)}`;
export const messageReste = (minimum: number) =>
  `Il vous resterait moins de ${eurosCourts(minimum)} sur ce support : arbitrez la totalité.`;

// AV-08 (CU-339) et PER-12 (CU-319) : arbitrage (GET /arbitrages/preparation, POST /arbitrages/recapitulatif et
// /arbitrages). Le serveur refait tous les contrôles ; l'écran refait le minimum, le reste et le disponible pour guider.
@Injectable({ providedIn: 'root' })
export class ArbitrageService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/arbitrages`;

  // withCredentials : le cookie de session part vers le gateway (autre adresse que l'écran, CU-417).
  preparer(contrat: string): Observable<PreparationArbitrage> {
    return this.http.get<PreparationArbitrage>(`${this.url}/preparation`, { params: { contrat }, withCredentials: true });
  }

  recapituler(demande: DemandeArbitrage): Observable<Arbitrage> {
    return this.http.post<Arbitrage>(`${this.url}/recapitulatif`, demande, { withCredentials: true });
  }

  demander(demande: DemandeArbitrage): Observable<Arbitrage> {
    return this.http.post<Arbitrage>(this.url, demande, { withCredentials: true });
  }
}
