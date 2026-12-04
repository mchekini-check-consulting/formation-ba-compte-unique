import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';
import { EstimationFiscale } from '../fiscalite/fiscalite';
import { TypeFrais } from '../suivi/suivi';

export type Produit = 'PER' | 'AV';
export type OrigineFonds = 'REVENUS' | 'EPARGNE' | 'HERITAGE_DONATION' | 'VENTE_BIEN' | 'AUTRE';

/** PER-02 / AV-02 : refus du serveur quand les documents n'ont pas été lus (libellé du PO, 28/11/2026). */
/** CU-539 (PO 03/12/2026) : refus du serveur quand les conditions ont changé depuis l'affichage du récapitulatif. */
/** PER-08 (CU-315, décision F) : estimation fiscale changée depuis le récapitulatif. */
export const ESTIMATION_CHANGEE = 'Votre versement a changé depuis le récapitulatif (estimation fiscale) : vérifiez le nouveau récapitulatif avant de signer.';
export const FRAIS_MIS_A_JOUR = 'Les frais de votre contrat ont été mis à jour. Vérifiez-les avant de signer.';
export const DOCUMENTS_NON_LUS = "Vous devez ouvrir et lire les documents d'information avant de souscrire.";

export const ORIGINES: { code: OrigineFonds; libelle: string }[] = [
  { code: 'REVENUS', libelle: 'Salaire ou revenus' },
  { code: 'EPARGNE', libelle: 'Épargne existante' },
  { code: 'HERITAGE_DONATION', libelle: 'Héritage ou donation' },
  { code: 'VENTE_BIEN', libelle: 'Vente d’un bien' },
  { code: 'AUTRE', libelle: 'Autre (à préciser)' },
];

/** Bénéficiaire de la clause d'assurance vie ; dateNaissance au format AAAA-MM-JJ. */
export interface Beneficiaire {
  nom: string;
  prenom: string;
  dateNaissance: string;
  quotePartPct: number;
}

export interface EtatSouscription {
  produit: Produit;
  profil: 'VALIDE' | 'A_COMPLETER' | 'A_REVALIDER';
  etape: 'VERSEMENT' | 'SIGNATURE' | 'SIGNEE';
  minimum: number;
  montant: number | null;
  origineFonds: OrigineFonds | null;
  originePrecision: string | null;
  beneficiaires: Beneficiaire[];
  codeEnvoyeLe: string | null;
  bloqueeJusquAu: string | null;
  numeroContrat: string | null;
  /** PER-02 / AV-02 : les deux documents du produit ont été ouverts et cochés. */
  documentsLus: boolean;
  /** Lot 5 : profil de gestion pilotée avec lequel le contrat démarrera (règle PER-07 / AV-07), null sans profil validé. */
  /** CU-10 : contrôle gel des avoirs / PPE de cette souscription ; message vide quand elle peut continuer. */
  statutControle?: string | null;
  messageControle?: string | null;
  profilGestionParDefaut: 'PRUDENT' | 'EQUILIBRE' | 'DYNAMIQUE' | null;
  /** CU-539 : frais du contrat (conditions en vigueur, copiées dans le contrat à la signature). */
  frais?: FraisContrat[];
  /** CU-539 : version des conditions affichée, renvoyée à la signature. */
  versionConditions?: string;
  /** PER-08 (CU-315) : part déductible du versement initial PER ; null pour l'assurance vie. */
  estimationFiscale?: EstimationFiscale | null;
}

export interface FraisContrat {
  type: TypeFrais;
  tauxPct: number;
}

export interface DemandeVersement {
  montant: number;
  origineFonds: OrigineFonds;
  originePrecision: string;
  beneficiaires: Beneficiaire[];
}

// CU-312 (PER-04) et CU-330 (AV-01) : souscription du PER ou de l'assurance vie (premier versement, clause
// bénéficiaire pour l'assurance vie, code SMS, signature). Les règles sont contrôlées par le backend, qui renvoie le
// message à afficher.
@Injectable({ providedIn: 'root' })
export class SouscriptionService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/souscriptions`;

  // withCredentials : le cookie de session part vers le gateway (autre adresse que l'écran, CU-417).
  etat(produit: Produit): Observable<EtatSouscription> {
    return this.http.get<EtatSouscription>(this.adresse(produit), { withCredentials: true });
  }

  versement(produit: Produit, demande: DemandeVersement): Observable<EtatSouscription> {
    return this.http.post<EtatSouscription>(`${this.adresse(produit)}/versement`, demande, { withCredentials: true });
  }

  envoyerCode(produit: Produit): Observable<EtatSouscription> {
    return this.http.post<EtatSouscription>(`${this.adresse(produit)}/code`, {}, { withCredentials: true });
  }

  signer(produit: Produit, code: string, versionConditions: string | undefined): Observable<EtatSouscription> {
    return this.http.post<EtatSouscription>(`${this.adresse(produit)}/signature`, { code, versionConditions }, { withCredentials: true });
  }

  private adresse(produit: Produit): string {
    return `${this.url}/${produit.toLowerCase()}`;
  }
}
