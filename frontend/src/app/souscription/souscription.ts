import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';
import type { SimulationGardee } from '../simulateur-av/simulateur-av';
import type { SimulationPerGardee } from '../simulateur-per/simulateur-per';
import type { Beneficiaire, ClauseStandard, TypeClause } from '../clause-deces/clause';
import { EstimationFiscale } from '../fiscalite/fiscalite';
import type { LigneContrat, ModeGestion, ProfilGestion } from '../gestion/gestion';
import { TypeFrais } from '../suivi/suivi';
import type { DemandeRepartition } from '../versement-libre/versement-libre';

export type Produit = 'PER' | 'AV';
export type OrigineFonds = 'REVENUS' | 'EPARGNE' | 'HERITAGE_DONATION' | 'VENTE_BIEN' | 'AUTRE';

/** PER-02 / AV-02 : refus du serveur quand les documents n'ont pas été lus (libellé du PO, 28/11/2026). */
/** CU-539 (PO 03/12/2026) : refus du serveur quand les conditions ont changé depuis l'affichage du récapitulatif. */
/** PER-08 (CU-315, décision F) : estimation fiscale changée depuis le récapitulatif. */
export const ESTIMATION_CHANGEE = 'Votre versement a changé depuis le récapitulatif (estimation fiscale) : vérifiez le nouveau récapitulatif avant de signer.';
/** CU-528 : répartition changée depuis le récapitulatif (catalogue ou grille) ; nouveau code nécessaire. */
export const GESTION_CHANGEE = 'La répartition de votre versement a changé depuis le récapitulatif : vérifiez-la, puis demandez un nouveau code.';
export const FRAIS_MIS_A_JOUR = 'Les frais de votre contrat ont été mis à jour. Vérifiez-les avant de signer.';
export const DOCUMENTS_NON_LUS = "Vous devez ouvrir et lire les documents d'information avant de souscrire.";

export const ORIGINES: { code: OrigineFonds; libelle: string }[] = [
  { code: 'REVENUS', libelle: 'Salaire ou revenus' },
  { code: 'EPARGNE', libelle: 'Épargne existante' },
  { code: 'HERITAGE_DONATION', libelle: 'Héritage ou donation' },
  { code: 'VENTE_BIEN', libelle: 'Vente d’un bien' },
  { code: 'AUTRE', libelle: 'Autre (à préciser)' },
];

/** CU-708 : encadré « Votre simulation ». */
export interface EstimationSimulation {
  capital: number;
  profil: ProfilGestion;
  /** Âge réel utilisé pour le PER ; vide pour l'assurance vie. */
  age: number | null;
}

/** Montant ou pourcentage saisi (virgule ou point, espaces acceptés) ; NaN si la saisie n'est pas un nombre. */
export function lireMontant(saisie: string): number {
  const texte = saisie.replace(/\s/g, '').replace(',', '.');
  return /^\d+(\.\d{1,2})?$/.test(texte) ? Number(texte) : Number.NaN;
}

/** CU-528 : gestion choisie avant la signature ; choisieLe vide : pas encore choisie (gestion pilotée présélectionnée). */
export interface GestionChoisie {
  mode: ModeGestion;
  /** Vide en gestion libre. */
  profil: ProfilGestion | null;
  choisieLe: string | null;
  /** Gestion libre : choix tel que saisi. */
  repartitionChoisie: DemandeRepartition | null;
  /** Répartition du premier versement calculée par le serveur. */
  repartition: { codeSupport: string; nom: string; nonCote: boolean; partPct: number; montant: number }[];
  /** Version du récapitulatif affiché, renvoyée à la signature. */
  version: string | null;
  /** Pourquoi ce choix ne convient plus (montant, profil, support), et l'étape à corriger. */
  refus: string | null;
  etapeACorriger: EtapeACorriger | null;
  /** Vide une fois le contrat signé. */
  regles: { profilInvestisseur: ProfilGestion; mandat: { tauxToutComprisPct: number; montantMinimum: number }; repartitionActive: boolean; minimumParSupport: number } | null;
}

export type EtapeACorriger = 'VERSEMENT' | 'GESTION' | 'SUPPORTS';

export interface DemandeGestion {
  mode: ModeGestion;
  profil: ProfilGestion | null;
  repartition: DemandeRepartition | null;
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
  /** CU-528 : null tant que le versement n'est pas saisi. */
  gestion?: GestionChoisie | null;
  /** PER-08 (CU-315) : part déductible du versement initial PER ; null pour l'assurance vie. */
  estimationFiscale?: EstimationFiscale | null;
  /** CU-343 : choix enregistré ; texteClause : clause standard choisie. */
  typeClause?: TypeClause;
  texteClause?: string | null;
  /** CU-343 : clause standard proposée ; vide : les trois choix ne sont pas ouverts. */
  clauseStandard?: ClauseStandard | null;
  /** CU-705 : souscription non signée en cours. */
  souscriptionId?: number | null;
  commenceeLe?: string | null;
  /** CU-705 : contrats de ce produit déjà ouverts. */
  contrats?: LigneContrat[];
}

export interface FraisContrat {
  type: TypeFrais;
  tauxPct: number;
}

export interface DemandeVersement {
  montant: number;
  origineFonds: OrigineFonds;
  originePrecision: string;
  /** null : déduit des bénéficiaires (les trois choix ne sont pas ouverts). */
  typeClause: TypeClause | null;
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

  /** CU-528 : mode de gestion et supports, avant la signature. */
  gestion(produit: Produit, demande: DemandeGestion): Observable<EtatSouscription> {
    return this.http.post<EtatSouscription>(`${this.adresse(produit)}/gestion`, demande, { withCredentials: true });
  }

  envoyerCode(produit: Produit): Observable<EtatSouscription> {
    return this.http.post<EtatSouscription>(`${this.adresse(produit)}/code`, {}, { withCredentials: true });
  }

  /** souscriptionId : un second envoi de la même signature reçoit la même confirmation (CU-705). */
  signer(produit: Produit, souscriptionId: number | null | undefined, code: string, versionConditions: string | undefined, versionGestion: string | null | undefined): Observable<EtatSouscription> {
    return this.http.post<EtatSouscription>(`${this.adresse(produit)}/signature`, { souscriptionId, code, versionConditions, versionGestion }, { withCredentials: true });
  }

  /** CU-705 : souscription non signée abandonnée, rien n'est débité. */
  abandonner(produit: Produit, souscriptionId: number): Observable<EtatSouscription> {
    return this.http.post<EtatSouscription>(`${this.adresse(produit)}/abandon`, { souscriptionId }, { withCredentials: true });
  }

  /** CU-708 : capital de la simulation gardée, recalculé avec les frais et les hypothèses de la banque. */
  estimer(produit: Produit, simulation: SimulationGardee | SimulationPerGardee): Observable<EstimationSimulation> {
    return this.http.post<EstimationSimulation>(`${this.adresse(produit)}/estimation`, simulation, { withCredentials: true });
  }

  private adresse(produit: Produit): string {
    return `${this.url}/${produit.toLowerCase()}`;
  }
}
