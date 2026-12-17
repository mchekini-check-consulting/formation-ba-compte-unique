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

  /**
   * CU-366 : « Valider ma demande » ; CU-367 : décision immédiate, ou relance (« Obtenir la décision ») d'une demande
   * restée « Demandée ». casDeTest : résultat simulé de la Banque de France choisi sur /test/scenarios.
   */
  demander(simulationId: number, casDeTest: CasBanqueDeFrance): Observable<DemandeCredit> {
    return this.http.post<DemandeCredit>(`${this.url}/simulations/${simulationId}/demande`, { casDeTest }, { withCredentials: true });
  }

  /** CU-367 : explication écrite d'un refus, déposée dans « Mes documents ». */
  demanderExplication(simulationId: number): Observable<DemandeCredit> {
    return this.http.post<DemandeCredit>(`${this.url}/simulations/${simulationId}/demande/explication`, null, { withCredentials: true });
  }

  /** CU-369 : « Accepter et signer mon offre » ou « Recevoir un nouveau code » : code envoyé par SMS. */
  envoyerCodeOffre(simulationId: number): Observable<OffrePret> {
    return this.http.post<OffrePret>(`${this.url}/simulations/${simulationId}/demande/offre/code`, null, { withCredentials: true });
  }

  /** CU-369 : « Signer » avec le code reçu. */
  signerOffre(simulationId: number, code: string): Observable<OffrePret> {
    return this.http.post<OffrePret>(`${this.url}/simulations/${simulationId}/demande/offre/signature`, { code }, { withCredentials: true });
  }
}

/** CU-367 : résultat simulé du bouchon de la Banque de France (CU-373). */
export type CasBanqueDeFrance = 'SANS_INCIDENT' | 'INCIDENT' | 'INDISPONIBLE';

export const CAS_BANQUE_DE_FRANCE: { code: CasBanqueDeFrance; libelle: string }[] = [
  { code: 'SANS_INCIDENT', libelle: 'Aucun incident de paiement' },
  { code: 'INCIDENT', libelle: 'Incident de paiement inscrit' },
  { code: 'INDISPONIBLE', libelle: 'Service indisponible' },
];

/**
 * CU-366 : demande de crédit ; CU-367 : statut « Demandée », « Acceptée » ou « Refusée » (motif), taux d'endettement
 * calculé et seuil appliqué, message si la vérification n'a pas pu être faite, explication écrite déjà demandée.
 */
export interface DemandeCredit {
  id: number;
  simulationId: number;
  montant: number;
  dureeMois: number;
  statut: string;
  motif: string | null;
  demandeeLe: string;
  tauxEndettementPct?: number | null;
  seuilEndettementPct?: number | null;
  decideeLe?: string | null;
  explicationDemandee?: boolean;
  message?: string | null;
  /** CU-368 : offre de prêt d'une demande acceptée. */
  offre?: OffrePret | null;
}

/**
 * CU-368 : offre « Envoyée », « Expirée » (message) ou « Bloquée » (message, sans conditions) ; CU-369 : « Acceptée »
 * (accepteeLe), code de signature en cours (codeEnvoyeLe).
 */
export interface OffrePret {
  statut: 'Envoyée' | 'Expirée' | 'Bloquée' | 'Acceptée';
  accepteeLe?: string | null;
  codeEnvoyeLe?: string | null;
  montant: number | null;
  dureeMois: number | null;
  mensualite: number | null;
  tauxNominalPct: number | null;
  tauxAssurancePct: number | null;
  taegPct: number | null;
  coutTotal: number | null;
  montantTotalDu: number | null;
  envoyeeLe: string | null;
  expireLe: string | null;
  retractation: string | null;
  version: string;
  message: string | null;
}
