import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';

/** Un événement de la boîte d'envoi (CU-382). */
export interface EvenementADistribuer {
  id: string;
  type: string;
  topic: string;
  cle: string;
  dateMetier: string;
  creeLe: string;
  publieLe: string | null;
  essais: number;
  derniereErreur: string | null;
}

/** Un événement reçu par le journal back-office. */
export interface EvenementRecu {
  id: string;
  type: string;
  topic: string;
  cle: string;
  dateMetier: string;
  recuLe: string;
}

/** Un message en erreur après 3 essais. */
export interface MessageEnErreur {
  topic: string;
  cle: string | null;
  groupe: string;
  motif: string;
  essais: number;
  enErreurLe: string;
}

export interface EtatEvenements {
  aDistribuer: EvenementADistribuer[];
  recus: EvenementRecu[];
  enErreur: MessageEnErreur[];
  /** Tous les types connus (filtre). */
  types: string[];
}

// CU-382 (TECH-14) : routes /test/evenements du backend (absentes en preprod et prod : 404).
@Injectable({ providedIn: 'root' })
export class EvenementsTestService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/test/evenements`;

  /** Sans filtre : les 50 derniers ; sinon 200 au plus pour ce type et cette date métier. */
  lire(type = '', date = ''): Observable<EtatEvenements> {
    const params: Record<string, string> = { ...(type && { type }), ...(date && { date }) };
    return this.http.get<EtatEvenements>(this.url, { params });
  }

  envoyerMessageInvalide(): Observable<void> {
    return this.http.post<void>(`${this.url}/message-invalide`, {});
  }
}
