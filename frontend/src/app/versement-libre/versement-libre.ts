import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';
import { EstimationFiscale } from '../fiscalite/fiscalite';
import { ModeGestion, Produit, ProfilGestion } from '../gestion/gestion';
import { Choix, Saisie } from './repartition';

/** GL-01 (CU-525) : une ligne de la dernière répartition validée du contrat. */
export interface LigneActuelle {
  codeSupport: string;
  nom: string;
  partPct: number;
  nonCote: boolean;
}

/** GL-01 : étape de répartition d'un contrat en gestion libre (null en gestion pilotée ou sous mandat). */
export interface RepartitionLibre {
  /** Interrupteur « repartition-gestion-libre » : fermé, le versement va au fonds en euros (V5). */
  active: boolean;
  /** Profil non validé : fonds en euros seulement (CU-10). */
  profilValide: boolean;
  minimumParSupport: number;
  actuelle: LigneActuelle[];
  /** « Selon ma répartition actuelle » impossible : pourquoi (support retiré ou inadapté). */
  actuelleIndisponible: string | null;
}

/** GL-01 : choix envoyé avec le montant (vide : fonds en euros). */
export interface DemandeRepartition {
  choix: Choix;
  saisie: Saisie | null;
  lignes: { codeSupport: string; valeur: number }[] | null;
}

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
  repartitionLibre?: RepartitionLibre | null;
}

export interface LigneRepartition {
  codeSupport: string;
  nom: string;
  montant: number;
  nonCote: boolean;
  /** Gestion libre : part en % (GL-01). */
  partPct?: number | null;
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
  /** GL-01 : FONDS_EUROS, ACTUELLE ou NOUVELLE en gestion libre ; null sinon. */
  choixRepartition?: Choix | null;
  /** PER-08 (CU-315) : PER seulement ; null pour l'assurance vie ou interrupteur désactivé. */
  estimationFiscale?: EstimationFiscale | null;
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

  saisir(id: string, numeroContrat: string, montant: number, repartition: DemandeRepartition | null = null): Observable<VersementLibre> {
    return this.http.post<VersementLibre>(this.url, { id, numeroContrat, montant, repartition }, { withCredentials: true });
  }

  envoyerCode(id: string): Observable<VersementLibre> {
    return this.http.post<VersementLibre>(`${this.url}/${id}/code`, {}, { withCredentials: true });
  }

  /** Récapitulatif à jour (après un refus de signature : nouveau récapitulatif). */
  consulter(id: string): Observable<VersementLibre> {
    return this.http.get<VersementLibre>(`${this.url}/${id}`, { withCredentials: true });
  }

  signer(id: string, code: string): Observable<VersementLibre> {
    return this.http.post<VersementLibre>(`${this.url}/${id}/signature`, { code }, { withCredentials: true });
  }
}
