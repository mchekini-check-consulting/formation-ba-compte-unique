import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';
import { CasDeTest, ControleSanctionsReponse, Suite } from './bouchons-identite';
import { Identite, MESSAGE_INDISPONIBLE, versIso } from './regles';

// Dossier d'ouverture de compte, enregistré par le backend principal (CUB-8) :
// PUT /dossiers/{reference}/identite puis PUT /dossiers/{reference}/controles.

export type ResultatControle = 'OK' | 'NOK';

export type StatutDossier =
  | 'EN_COURS_DE_VERIFICATION'
  | 'ACCEPTE'
  | 'ANNULE'
  | 'CONVENTION_SIGNEE'
  | 'CREATION_A_RELANCER'
  | 'COMPTE_OUVERT';

/** Résultat des contrôles sanctions et PEP, affiché à la cliente et enregistré en base. */
export interface Controles {
  sanctions: ResultatControle;
  pep: ResultatControle;
}

export interface DossierReponse {
  reference: string;
  statut: StatutDossier;
  indiceAmericain: boolean;
  residenceFrancaise: boolean;
  controleSanctions: ResultatControle | null;
  controlePep: ResultatControle | null;
  controleLe: string | null;
}

/**
 * CU-9 : refus (409) d'une nouvelle ouverture pour une personne déjà connue. Les messages viennent
 * du backend (textes exacts du ticket). Seule une ouverture en cours donne de quoi la reprendre ;
 * seule une ouverture annulée par contrôle donne les coordonnées du conseiller.
 */
export type CodeRefusOuverture = 'ESPACE_EXISTANT' | 'ACTIVATION_ATTENDUE' | 'OUVERTURE_ANNULEE' | 'OUVERTURE_EN_COURS';

export interface RepriseOuverture {
  /** SIGNATURE : référence du dossier ; IDENTITE : référence d'une reprise, le dossier ne change pas avant le selfie (CU-573). */
  reference: string;
  etape: 'IDENTITE' | 'SIGNATURE';
}

/** CU-573 : où continuer quand le selfie d'une reprise est validé. */
export type EtapeApresReprise = 'QUESTIONS' | 'SIGNATURE' | 'OUVERTURE';

export interface ReponseReprise {
  suite: Suite;
  motif: string | null;
  message: string | null;
  controles: Controles | null;
  /** Le dossier lui-même est annulé, pas seulement la reprise. */
  dossierAnnule: boolean;
  etape: EtapeApresReprise | null;
}

export const MESSAGE_REPRISE_INDISPONIBLE =
  "La vérification de votre identité n'est pas disponible pour le moment. Votre ouverture de compte en cours n'a pas été modifiée. Réessayez plus tard.";
export const MESSAGE_REPRISE_TERMINEE =
  "Cette reprise n'est plus valable. Retournez à « Mon identité » pour recommencer. Votre ouverture de compte en cours n'a pas été modifiée.";

/** Pièce ou selfie sans réponse : message selon qu'il s'agit d'une reprise (409 : plus valable) ou non. */
export function messageSansReponse(erreur: HttpErrorResponse, reprise: boolean): string {
  if (!reprise) {
    return MESSAGE_INDISPONIBLE;
  }
  return erreur.status === 409 ? MESSAGE_REPRISE_TERMINEE : MESSAGE_REPRISE_INDISPONIBLE;
}

export interface RefusOuverture {
  code: CodeRefusOuverture;
  message: string;
  reprise: RepriseOuverture | null;
  conseiller: string | null;
}

/** CU-9 : annulations que l'écran signale (pièce, selfie, questions : contrôle automatique). */
export type MotifAnnulation = 'CONTROLE_AUTOMATIQUE' | 'DEMANDE_CLIENTE';

/** Seul le contrôle en correspondance est en échec (NOK). */
export function controlesDe(resultat: ControleSanctionsReponse['resultat']): Controles {
  return {
    sanctions: resultat === 'CORRESPONDANCE_SANCTIONS' ? 'NOK' : 'OK',
    pep: resultat === 'CORRESPONDANCE_PEP' ? 'NOK' : 'OK',
  };
}

@Injectable({ providedIn: 'root' })
export class DossierService {
  private readonly http = inject(HttpClient);
  private readonly base = `${apiBase('backend')}/dossiers`;

  enregistrerIdentite(reference: string, identite: Identite): Observable<DossierReponse> {
    return this.http.put<DossierReponse>(`${this.base}/${encodeURIComponent(reference)}/identite`, {
      ...identite,
      dateNaissance: versIso(identite.dateNaissance),
      dateExpiration: versIso(identite.dateExpiration),
    });
  }

  enregistrerControles(reference: string, controles: Controles): Observable<DossierReponse> {
    return this.http.put<DossierReponse>(`${this.base}/${encodeURIComponent(reference)}/controles`, controles);
  }

  // CU-573 : reprise d'un dossier existant. Le serveur interroge lui-même les services et ne change le dossier qu'à la fin.
  controlerReprise(reprise: string, casDeTest: CasDeTest): Observable<ReponseReprise> {
    return this.reprise(reprise, 'controles', { casDeTest });
  }

  /** code : pièce de test du bouchon (aucune image n'est envoyée). */
  verifierPieceReprise(reprise: string, code: string): Observable<ReponseReprise> {
    return this.reprise(reprise, 'piece', { code });
  }

  /** code : selfie de test du bouchon ; null : selfie enregistré depuis /test/presence. */
  verifierSelfieReprise(reprise: string, code: string | null): Observable<ReponseReprise> {
    return this.reprise(reprise, 'selfie', { code });
  }

  private reprise(reference: string, etape: string, corps: object): Observable<ReponseReprise> {
    return this.http.post<ReponseReprise>(`${this.base}/${encodeURIComponent(reference)}/reprise/${etape}`, corps);
  }

  /** CU-9 : annulation du dossier par un contrôle des étapes pièce, selfie ou questions. */
  annuler(reference: string, motif: MotifAnnulation): Observable<DossierReponse> {
    return this.http.put<DossierReponse>(`${this.base}/${encodeURIComponent(reference)}/annulation`, { motif });
  }
}
