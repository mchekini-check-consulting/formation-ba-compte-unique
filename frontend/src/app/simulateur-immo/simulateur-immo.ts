import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';

// CU-589 (CRE-16) : simulateur de prêt immobilier. Le backend fait tous les calculs et contrôles ; les montants sont dans
// le corps de la demande, jamais dans l'adresse. Rien n'est gardé dans le navigateur.

export type TypeBien = 'ANCIEN' | 'NEUF' | 'CONSTRUCTION';
export type UsageBien = 'RESIDENCE_PRINCIPALE' | 'RESIDENCE_SECONDAIRE' | 'LOCATION';
export type NatureLogement = 'LOYER' | 'PRET_GARDE' | 'PRET_SOLDE';

export type Garantie = 'CAUTION' | 'HYPOTHEQUE';

export interface Departement {
  code: string;
  nom: string;
}

/** CU-590 : logement dont les frais de notaire sont estimés ; proprietaireRecent : null sans réponse. */
export interface AchatImmo {
  typeBien: TypeBien;
  usage: UsageBien | null;
  prix: number;
  departement: string | null;
  proprietaireRecent: boolean | null;
}

export interface EstimationNotaire {
  taxes: number;
  honoraires: number;
  contribution: number;
  autres: number;
  total: number;
  tauxTaxesPct: number;
  outreMer: boolean;
}

export interface GarantieComparee {
  garantie: Garantie;
  cout: number;
  partRendue: number;
  taegPct: number;
  /** false : au-dessus du taux d'usure avec cette garantie. */
  proposee: boolean;
}

export interface HypothesesImmo {
  taux: { durees: string; tauxPct: number }[];
  tauxAssurancePct: number;
  fraisDossier: number;
  garantiePct: number;
  cautionPartRenduePct: number;
  hypothequeAncienSansTravauxPct: number;
  hypothequeAutresCasPct: number;
  seuilEffortPct: number;
  mentions: string[];
  departements: Departement[];
  /** Cliente connectée, déclaration de moins de 12 mois (CU-363) ; logement : loyer ou crédit immobilier. */
  declaration: { revenus: number; creditsGardes: number; logement: number } | null;
}

export interface DemandeImmo {
  /** fraisNotaire vide : estimés par le serveur. */
  projet: {
    typeBien: TypeBien | null; usage: UsageBien | null; prix: number | null; travaux: number | null; fraisAgence: number | null;
    fraisNotaire: number | null; departement: string | null; proprietaireRecent: boolean | null; apport: number | null;
  };
  dureeAns: number | null;
  charges: { revenus: number | null; creditsGardes: number | null; logement: number | null; nature: NatureLogement | null };
  garantie: Garantie;
}

export interface ResultatImmo {
  montant: number;
  dureeAns: number;
  mensualite: number;
  assuranceMensuelle: number;
  taegPct: number;
  tauxUsurePct: number;
  coutTotal: number;
  coutInterets: number;
  coutAssurance: number;
  fraisDossier: number;
  fraisGarantie: number;
  tauxNominalPct: number;
  tauxAssurancePct: number;
  /** Vide : « À calculer ». */
  tauxEffortPct: number | null;
  seuilEffortPct: number;
  /** Au-delà du seuil : message et solutions possibles. */
  alerteEffort: string | null;
  fraisNotaire: number;
  /** Vide : frais de notaire saisis par la cliente. */
  estimation: EstimationNotaire | null;
  garantie: Garantie;
  garanties: GarantieComparee[];
  /** Apport + frais de dossier + garantie, hors du prêt. */
  aPrevoir: number;
}

@Injectable({ providedIn: 'root' })
// CU-417 : session envoyée au gateway (autre adresse que l’écran) pour la cliente connectée seulement.
export class SimulateurImmoService {
  private readonly http = inject(HttpClient);

  hypotheses(cliente: boolean): Observable<HypothesesImmo> {
    return this.http.get<HypothesesImmo>(this.url(cliente), { withCredentials: cliente });
  }

  /** Cliente connectée : la simulation est enregistrée ; visiteuse : rien ne l'est. */
  simuler(demande: DemandeImmo, cliente: boolean): Observable<ResultatImmo> {
    return this.http.post<ResultatImmo>(`${this.url(cliente)}/simulations`, demande, { withCredentials: cliente });
  }

  /** Même adresse pour la visiteuse et la cliente : rien n'est enregistré. */
  estimerFraisNotaire(achat: AchatImmo): Observable<EstimationNotaire> {
    return this.http.post<EstimationNotaire>(`${this.url(false)}/frais-notaire`, achat);
  }

  private url(cliente: boolean): string {
    return `${apiBase('backend')}/${cliente ? 'mon-simulateur-credit-immo' : 'simulateur-credit-immo'}`;
  }
}
