import { HttpClient, HttpResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';

export type TypeOrdre = 'VERSEMENT' | 'RACHAT' | 'ARBITRAGE';

/**
 * Demande d'ordre (CU-376) : l'identifiant est créé par l'écran au moment de la validation. En euros (montant) ou,
 * pour un rachat ou un arbitrage, en nombre de parts du support vendu.
 */
export interface DemandeOrdre {
  id: string;
  numeroContrat: string;
  type: TypeOrdre;
  supportDepart: string | null;
  supportArrivee: string | null;
  montant: number | null;
  nombreParts: number | null;
}

export interface EvenementOrdre {
  id: string;
  statut: 'EN_ATTENTE' | 'PUBLIE';
  publieLe: string | null;
  derniereErreur: string | null;
}

export interface OrdreTest {
  id: string;
  numeroContrat: string;
  type: TypeOrdre;
  supportDepart: string | null;
  supportArrivee: string | null;
  /** Montant en euros ; vide pour un ordre en parts. */
  montant: number | null;
  /** Nombre de parts vendues ; vide pour un ordre en euros. */
  nombreParts: number | null;
  demandeLe: string;
  dateExecutionPrevue: string;
  statut: 'DEMANDE' | 'EN_COURS' | 'EXECUTE' | 'REJETE' | 'ANNULE';
  /** Date et heure métier de l'annulation (Paris) ; vide si l'ordre n'est pas annulé. */
  annuleLe: string | null;
  /** CU-377 : montant et parts réellement exécutés, qui remplacent l'estimation ; motif d'un rejet. */
  montantReel?: number | null;
  partsReelles?: number | null;
  motifRejet?: string | null;
  montantDisponible: number;
  evenement: EvenementOrdre | null;
}

export interface PositionTest {
  numeroContrat: string;
  codeIsin: string;
  montant: number | null;
  nombreParts: number | null;
  enregistreeLe: string;
}

/** Ordres d'un contrat face à la remise à zéro : supprimés (contrat de test) ou conservés, par statut. */
export interface VidageContrat {
  numeroContrat: string;
  supprime: boolean;
  ordres: Partial<Record<OrdreTest['statut'], number>>;
}

/** Versements d'un contrat souscrit, débités (gardés) ou non (retirés), avec leurs montants. */
export interface DetailRetrait {
  numeroContrat: string;
  montantSouscription: number;
  gardes: number;
  montantGarde: number;
  retires: number;
  montantRetire: number;
  autres: number;
  /** Vrai si les ordres gardés font exactement le montant débité à la signature ; sinon le retrait est refusé. */
  coherent: boolean;
}

export interface Disponible {
  numeroContrat: string;
  codeIsin: string;
  disponible: number;
}

// CU-376 (TECH-08) : routes /test/ordres du backend (absentes en preprod et prod : 404).
@Injectable({ providedIn: 'root' })
export class OrdresTestService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/test/ordres`;

  /** Réponse complète : 201 pour un ordre créé, 200 pour un doublon. */
  passer(demande: DemandeOrdre): Observable<HttpResponse<OrdreTest>> {
    return this.http.post<OrdreTest>(this.url, demande, { observe: 'response' });
  }

  ordres(): Observable<OrdreTest[]> {
    return this.http.get<OrdreTest[]>(this.url);
  }

  /** Annule un ordre « demandé » avant l'heure limite (409 sinon, avec le motif). */
  annuler(id: string): Observable<OrdreTest> {
    return this.http.post<OrdreTest>(`${this.url}/${encodeURIComponent(id)}/annulation`, null);
  }

  enregistrerPosition(
    numeroContrat: string,
    codeIsin: string,
    montant: number | null,
    nombreParts: number | null,
  ): Observable<Disponible> {
    return this.http.post<Disponible>(`${this.url}/positions`, { numeroContrat, codeIsin, montant, nombreParts });
  }

  positions(): Observable<PositionTest[]> {
    return this.http.get<PositionTest[]>(`${this.url}/positions`);
  }

  /** Ordres supprimés et conservés par la remise à zéro, par contrat (rien n'est effacé). */
  apercuVidage(): Observable<VidageContrat[]> {
    return this.http.get<VidageContrat[]>(`${this.url}/vidage`);
  }

  apercuNonDebites(contrat: string): Observable<DetailRetrait> {
    return this.http.get<DetailRetrait>(`${this.url}/non-debites`, { params: { contrat } });
  }

  retirerNonDebites(contrat: string): Observable<DetailRetrait> {
    return this.http.delete<DetailRetrait>(`${this.url}/non-debites`, { params: { contrat } });
  }

  vider(): Observable<void> {
    return this.http.delete<void>(this.url);
  }
}
