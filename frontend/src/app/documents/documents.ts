import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';

/** CU-34 : document signé de « Mes documents » (copie figée à la signature). */
export type TypeDocument = 'CONVENTION_LIVRET_A' | 'EXPLICATION_REFUS_CREDIT' | 'OFFRE_PRET' | 'CLAUSE_BENEFICIAIRES_DECES';

/** CU-367, CU-368 : « Signée le » (convention), « Établie le » (courrier), « Envoyée le » (offre de prêt). */
export function libelleDate(type: TypeDocument): string {
  if (type === 'EXPLICATION_REFUS_CREDIT') {
    return 'Établie';
  }
  return type === 'OFFRE_PRET' ? 'Envoyée' : 'Signée';
}

/** Ligne de la liste « Mes documents ». */
export interface DocumentResume {
  reference: string;
  type: TypeDocument;
  titre: string;
  signeLe: string;
}

/** Copie complète d'un document signé. */
export interface DocumentSigne extends DocumentResume {
  version: string;
  contenu: string;
  empreinte: string;
}

/** Date de signature, à Paris : « 02/12/2026 ». */
export function jourDeSignature(iso: string): string {
  return new Date(iso).toLocaleDateString('fr-FR', { timeZone: 'Europe/Paris' });
}

// CU-34 : « Mes documents » de la cliente connectée (routes /documents du backend).
@Injectable({ providedIn: 'root' })
export class DocumentsService {
  private readonly http = inject(HttpClient);
  private readonly base = `${apiBase('backend')}/documents`;

  mesDocuments(): Observable<DocumentResume[]> {
    return this.http.get<DocumentResume[]>(this.base, { withCredentials: true });
  }

  lire(reference: string): Observable<DocumentSigne> {
    return this.http.get<DocumentSigne>(`${this.base}/${encodeURIComponent(reference)}`, { withCredentials: true });
  }
}
