import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';

// CU-599 (IMMO-01) : textes versionnés et exemple calculé, fournis par le backend ; la page et le PDF affichent les mêmes.

export interface DecouverteImmo {
  version: string;
  /** Dates AAAA-MM-JJ ; creeLe : date métier du serveur, celle des taux de l'exemple. */
  versionDu: string;
  creeLe: string;
  /** « Texte provisoire… » : vide en preprod et prod. */
  avertissement: string | null;
  parties: { titre: string; paragraphes: string[]; etapes: string[] }[];
  /** Vide si un barème est absent ou périmé : exempleIndisponible le dit. */
  exemple: { montant: number; dureeAns: number; mensualites: number; mensualite: number; taegPct: number; coutTotal: number; totalDu: number } | null;
  exempleIndisponible: string | null;
  informations: { titre: string; paragraphes: string[] }[];
  engagement: string;
}

/** JJ/MM/AAAA. */
const jour = (date: string): string => date.split('-').reverse().join('/');

/** « Version 2026-12-provisoire du 24/12/2026. », sur la page et dans le PDF. */
export const versionDatee = (c: DecouverteImmo): string => `Version ${c.version} du ${jour(c.versionDu)}.`;
export const dateDeCreation = (c: DecouverteImmo): string => `Document créé le ${jour(c.creeLe)}.`;

@Injectable({ providedIn: 'root' })
export class DecouverteImmoService {
  private readonly http = inject(HttpClient);

  lire(): Observable<DecouverteImmo> {
    return this.http.get<DecouverteImmo>(`${apiBase('backend')}/decouverte-credit-immo`);
  }
}
