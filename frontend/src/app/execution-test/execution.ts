import { HttpClient } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { Observable, tap } from 'rxjs';
import { apiBase } from '../api';

export type ReponseSociete = 'ACCEPTATION' | 'SUPPORT_SUSPENDU';

/** Réponse simulée de la société de gestion (D8), enregistrée en base ; codeIsin vide : tous les supports. */
export interface ScenarioSociete {
  reponse: ReponseSociete;
  codeIsin: string | null;
}

/** Réponses proposées ; la première est le cas nominal, comme sur /test/scenarios. */
export const REPONSES_SOCIETE: readonly { code: ReponseSociete; libelle: string }[] = [
  { code: 'ACCEPTATION', libelle: 'Ordre net accepté (cas nominal)' },
  { code: 'SUPPORT_SUSPENDU', libelle: 'Ordre net rejeté : support suspendu' },
];

export interface OrdreNet {
  support: string;
  sens: 'ACHAT' | 'VENTE' | 'NUL';
  montant: number;
  reponse: 'ACCEPTE' | 'REJETE' | 'NON_TRANSMIS';
  motif: string | null;
}

export interface OrdreExecute {
  ordreId: string;
  numeroContrat: string;
  produit: string | null;
  type: string;
  sens: 'ACHAT' | 'VENTE';
  support: string;
  nombreParts: number | null;
  valeurLiquidative: number | null;
  dateVl: string | null;
  montant: number;
  dateValeur: string;
}

export interface OrdreNonExecute {
  ordreId: string;
  numeroContrat: string;
  type: string;
  resultat: 'REJETE' | 'EN_COURS';
  motif: string;
}

export interface ExecutionDuJour {
  dateMetier: string;
  debut: string;
  fin: string | null;
  executes: number;
  rejetes: number;
  restesEnCours: number;
  nets: OrdreNet[];
  ordres: OrdreExecute[];
  nonExecutes: OrdreNonExecute[];
}

export interface ArbitrageEnAttente {
  ordreId: string;
  numeroContrat: string;
  supportDepart: string;
  supportArrivee: string;
  montant: number;
  motif: string;
  statut: string;
  depuis: string;
}

export interface EtatExecution {
  dateMetier: string;
  /** Chaîne suspendue dans cet environnement (EXECUTION_ACTIVE). */
  suspendue?: boolean;
  executeeAujourdhui: boolean;
  scenario: ScenarioSociete;
  jours: ExecutionDuJour[];
  enAttente: ArbitrageEnAttente[];
}

// CU-377 (TECH-09) : routes /test/execution du backend (absentes en preprod et prod : 404).
@Injectable({ providedIn: 'root' })
export class ExecutionTestService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/test/execution`;

  /** Scénario actif de la société de gestion ; null tant qu'il n'est pas lu, ou page de test indisponible. */
  readonly scenario = signal<ScenarioSociete | null>(null);

  etat(): Observable<EtatExecution> {
    return this.http.get<EtatExecution>(this.url).pipe(tap((etat) => this.scenario.set(etat.scenario)));
  }

  /** Publie « catalogue mis à jour » pour la date métier du jour : la chaîne démarre. */
  lancer(): Observable<void> {
    return this.http.post<void>(`${this.url}/lancement`, {});
  }

  chargerScenario(): void {
    this.http.get<ScenarioSociete>(`${this.url}/scenario`).subscribe({
      next: (scenario) => this.scenario.set(scenario),
      error: () => this.scenario.set(null),
    });
  }

  choisirScenario(reponse: ReponseSociete, codeIsin: string): Observable<ScenarioSociete> {
    const isin = codeIsin.trim();
    return this.http
      .put<ScenarioSociete>(`${this.url}/scenario`, { reponse, codeIsin: isin === '' ? null : isin })
      .pipe(tap((scenario) => this.scenario.set(scenario)));
  }
}

/** Montant en euros, ex. « 1 980,00 € ». */
export function montantEnEuros(montant: number): string {
  return `${montant.toLocaleString('fr-FR', { minimumFractionDigits: 2, maximumFractionDigits: 2 }).replace(/\s/g, ' ')} €`;
}

/** Nombre de parts ou valeur liquidative, 6 décimales au plus ; « — » sans valeur (fonds en euros). */
export function nombreDeParts(valeur: number | null): string {
  return valeur === null ? '—' : valeur.toLocaleString('fr-FR', { maximumFractionDigits: 6 }).replace(/\s/g, ' ');
}

/** Jour seul, ex. « 02/12/2026 » ; « — » sans date. */
export function jourSeul(date: string | null): string {
  return date === null ? '—' : date.split('-').reverse().join('/');
}
