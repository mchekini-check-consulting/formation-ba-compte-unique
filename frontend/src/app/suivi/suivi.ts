import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';
import type { ArbitrageSuivi } from '../arbitrage/arbitrage';
import { ModeGestion, Produit, ProfilGestion } from '../gestion/gestion';
import type { RachatSuivi } from '../rachat/rachat';

/** AV-09 / PER-10 : une ligne du détail ; les champs des unités de compte sont vides pour le fonds en euros. */
export interface LigneSupport {
  codeSupport: string;
  nom: string;
  fondsEuros: boolean;
  retire: boolean;
  nombreParts: number | null;
  prixMoyen: number | null;
  sommeInvestie: number;
  valeurLiquidative: number | null;
  dateVl: string | null;
  valeurActuelle: number;
  gain: number | null;
  gainPct: number | null;
  /** Variation entre les deux dernières VL connues ; vide si une seule VL est connue (S2). */
  variationPct: number | null;
  variationDepuis: string | null;
  gainDuJour: number | null;
  partPct: number;
}

export interface VersementExecute {
  /** Date d'investissement (date de valeur). */
  date: string;
  /** PO 04/12/2026 : date du versement (encaissement) ; null pour une reprise de test. */
  verseLe: string | null;
  codeSupport: string;
  support: string;
  montant: number;
}

export interface VersementEnCours {
  id: string;
  codeSupport: string;
  support: string;
  montant: number;
  demandeLe: string;
  dateExecutionPrevue: string;
  /** PO 03/12/2026 : date d'encaissement lue à sa source ; à défaut, date de la demande. */
  verseLe?: string | null;
}

/** V9 (PO 02/12/2026) : versement rejeté, « Rejeté – remboursé » une fois le compte courant recrédité. */
export interface VersementRejete {
  id: string;
  codeSupport: string;
  support: string;
  montant: number;
  dateExecutionPrevue: string;
  motif: string | null;
  rembourse: boolean;
}

export type TypeFrais = 'UNITES_DE_COMPTE' | 'FONDS_EUROS' | 'GESTION_PILOTEE' | 'MANDAT';

export interface DetailContrat {
  numeroContrat: string;
  ouvertLe: string;
  produit: Produit;
  mode: ModeGestion;
  profil: ProfilGestion;
  dateValorisation: string;
  total: number;
  sommeInvestie: number;
  supports: LigneSupport[];
  versements: VersementExecute[];
  versementsEnCours: VersementEnCours[];
  frais: { type: TypeFrais; tauxPct: number }[];
  versementsRejetes: VersementRejete[];
  /** CU-544 règle 6 : date de demande du rééquilibrage dont les ordres d'arbitrage ne sont pas encore exécutés. */
  reequilibrageDemandeLe?: string | null;
  /** AV-08 / PER-12 : arbitrages demandés par la cliente, du plus récent au plus ancien. */
  arbitrages?: ArbitrageSuivi[];
  /** AV-11 (CU-340) : rachats signés, du plus récent au plus ancien. */
  rachats?: RachatSuivi[];
}

export interface Valorisation {
  numeroContrat: string;
  produit: Produit;
  total: number;
  dateValorisation: string;
}

/** S6 : libellé de chaque taux de frais du contrat (CU-529). */
export const LIBELLES_FRAIS: Record<TypeFrais, string> = {
  UNITES_DE_COMPTE: 'Frais de gestion sur les unités de compte',
  FONDS_EUROS: 'Frais de gestion sur le fonds en euros',
  GESTION_PILOTEE: 'Surcoût de la gestion pilotée',
  MANDAT: 'Frais de la gestion sous mandat (tout compris)',
};

// AV-09 (CU-334) et PER-10 (CU-317) : suivi de l'épargne. Tout est calculé par le backend (GET /suivi/...) : l'écran
// met seulement en forme (décision PO du 02/12/2026).
@Injectable({ providedIn: 'root' })
export class SuiviService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/suivi/contrats`;

  /** Valeur de chaque contrat de la cliente connectée. */
  contrats(): Observable<Valorisation[]> {
    return this.http.get<Valorisation[]>(this.url, { withCredentials: true });
  }

  /** Détail d'un contrat de la cliente connectée (403 pour un autre contrat). */
  detail(numeroContrat: string): Observable<DetailContrat> {
    return this.http.get<DetailContrat>(`${this.url}/${encodeURIComponent(numeroContrat)}`, { withCredentials: true });
  }
}

/** Espace insécable : un montant ne se coupe jamais en fin de ligne (PO, 02/12/2026). */
export const INSECABLE = '\u00A0';

/** « 1 234,56 € » (toujours au centime), espaces insécables entre les milliers et avant « € ». */
export function montant(valeur: number): string {
  const [entier, decimales] = Math.abs(valeur).toFixed(2).split('.');
  return `${valeur < 0 ? '−' : ''}${entier.replace(/\B(?=(\d{3})+(?!\d))/g, INSECABLE)},${decimales}${INSECABLE}€`;
}

/** « +252,00 € » / « −12,40 € » : gain signé. */
export function gainSigne(valeur: number): string {
  return valeur > 0 ? `+${montant(valeur)}` : montant(valeur);
}

/** « +8,40 % » / « −2,00 % ». */
export function pourcentageSigne(valeur: number): string {
  const texte = `${Math.abs(valeur).toFixed(2).replace('.', ',')} %`;
  return valeur > 0 ? `+${texte}` : valeur < 0 ? `−${texte}` : texte;
}

/** « 02/12/2026 » pour une date AAAA-MM-JJ. */
export function jourMois(date: string, avecAnnee = true): string {
  const [annee, mois, jour] = date.slice(0, 10).split('-');
  return avecAnnee ? `${jour}/${mois}/${annee}` : `${jour}/${mois}`;
}

/** Classe de couleur : hausse en vert, baisse en rouge (AV-09 critère 2). */
export function sens(valeur: number | null): string {
  return valeur == null || valeur === 0 ? '' : valeur > 0 ? 'hausse' : 'baisse';
}
