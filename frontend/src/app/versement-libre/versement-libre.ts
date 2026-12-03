import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';
import { ModeGestion, Produit, ProfilGestion } from '../gestion/gestion';

/** Étape « montant » : contrat, compte courant débité (V3), minimum (V2) et mentions. */
export interface PreparationVersement {
  numeroContrat: string;
  produit: Produit;
  mode: ModeGestion;
  profil: ProfilGestion;
  minimum: number;
  compte: string;
  soldeCentimes: number;
  /** Assurance vie : « Non déductible du revenu » ; rien sur la déductibilité pour le PER (PER-08, PER-25). */
  nonDeductible: boolean;
}

export interface LigneRepartition {
  codeSupport: string;
  nom: string;
  montant: number;
  nonCote: boolean;
}

/** Récapitulatif (A_SIGNER) ou confirmation (SIGNE) d'un versement libre. */
export interface VersementLibre {
  id: string;
  numeroContrat: string;
  produit: Produit;
  mode: ModeGestion;
  montant: number;
  compte: string;
  repartition: LigneRepartition[];
  partNonCotee: number;
  dateInvestissementPrevue: string;
  statut: 'A_SIGNER' | 'SIGNE';
  codeEnvoyeLe: string | null;
  signeLe: string | null;
  dateEncaissement: string | null;
  nonDeductible: boolean;
}

export const MINIMUM = 60;
export const MESSAGE_MINIMUM = 'Le versement minimum est de 60 €';

// AV-03 (CU-332) et PER-05 (CU-350) : versement libre (GET/POST /versements-libres). Les contrôles (minimum, solde,
// profil, répartition, code SMS) sont faits par le serveur ; l'écran en refait seulement le minimum (V2).
@Injectable({ providedIn: 'root' })
export class VersementLibreService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/versements-libres`;

  // withCredentials : le cookie de session part vers le gateway (autre adresse que l'écran, CU-417).
  preparer(contrat: string): Observable<PreparationVersement> {
    return this.http.get<PreparationVersement>(this.url, { params: { contrat }, withCredentials: true });
  }

  saisir(id: string, numeroContrat: string, montant: number): Observable<VersementLibre> {
    return this.http.post<VersementLibre>(this.url, { id, numeroContrat, montant }, { withCredentials: true });
  }

  envoyerCode(id: string): Observable<VersementLibre> {
    return this.http.post<VersementLibre>(`${this.url}/${id}/code`, {}, { withCredentials: true });
  }

  signer(id: string, code: string): Observable<VersementLibre> {
    return this.http.post<VersementLibre>(`${this.url}/${id}/signature`, { code }, { withCredentials: true });
  }
}
