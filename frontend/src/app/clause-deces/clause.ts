import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';
import { lireMontant, type Produit } from '../souscription/souscription';

/** CU-343 / CU-620 : clause standard, personnes nommées, ou aucun bénéficiaire (succession). */
export type TypeClause = 'STANDARD' | 'NOMMEE' | 'AUCUN';

/** Texte proposé par le serveur (un seul endroit), avec son numéro de version. */
export interface ClauseStandard {
  version: string;
  texte: string;
}

/** Personne nommée ; dateNaissance au format AAAA-MM-JJ. */
export interface Beneficiaire {
  nom: string;
  prenom: string;
  dateNaissance: string;
  quotePartPct: number;
}

/** Ligne en cours de saisie (quote-part en texte, comme saisie). */
export interface LigneClause {
  nom: string;
  prenom: string;
  dateNaissance: string;
  quotePart: string;
}

export const BENEFICIAIRES_MAX = 10;
export const AUCUN_BENEFICIAIRE = 'Aucun bénéficiaire désigné : le capital entrera dans votre succession';

/** « 33,33 % ». */
export const enPart = (part: number) => `${String(part).replace('.', ',')} %`;

const ligneComplete = (l: LigneClause) =>
  l.nom.trim() !== '' && l.prenom.trim() !== '' && l.dateNaissance !== '' && lireMontant(l.quotePart) > 0;

/**
 * Saisie d'une clause, partagée par la souscription et la page « Bénéficiaires en cas de décès ». Gardée en mémoire
 * seulement. standard vide (interrupteur désactivé) : personnes nommées seulement, comme avant CU-343.
 */
export class SaisieEnCours {
  readonly standard = signal<ClauseStandard | null>(null);
  readonly type = signal<TypeClause>('AUCUN');
  readonly lignes = signal<LigneClause[]>([]);

  private readonly choix = computed<TypeClause>(() =>
    this.standard() ? this.type() : this.lignes().length > 0 ? 'NOMMEE' : 'AUCUN');
  // Centièmes entiers : 33,33 + 33,33 + 33,34 totalise exactement 100.
  readonly totalCent = computed(() =>
    this.lignes().reduce((total, l) => total + Math.round(lireMontant(l.quotePart) * 100), 0) === 10000);
  readonly valide = computed(() =>
    this.choix() !== 'NOMMEE' || (this.lignes().length > 0 && this.lignes().every(ligneComplete) && this.totalCent()));

  reprendre(type: TypeClause, beneficiaires: Beneficiaire[]): void {
    this.type.set(type);
    this.lignes.set(beneficiaires.map((b) => ({
      nom: b.nom, prenom: b.prenom, dateNaissance: b.dateNaissance, quotePart: String(b.quotePartPct).replace('.', ','),
    })));
  }

  choisir(type: TypeClause): void {
    this.type.set(type);
    if (type === 'NOMMEE' && this.lignes().length === 0) {
      this.ajouter();
    }
  }

  ajouter(): void {
    if (this.lignes().length < BENEFICIAIRES_MAX) {
      this.lignes.update((l) => [...l, { nom: '', prenom: '', dateNaissance: '', quotePart: '' }]);
    }
  }

  retirer(index: number): void {
    this.lignes.update((l) => l.filter((_, i) => i !== index));
  }

  changer(index: number, champ: keyof LigneClause, valeur: string): void {
    this.lignes.update((l) => l.map((ligne, i) => (i === index ? { ...ligne, [champ]: valeur } : ligne)));
  }

  /** À envoyer au serveur, qui refait tous les contrôles. */
  beneficiaires(): Beneficiaire[] {
    return this.choix() !== 'NOMMEE' ? [] : this.lignes().map((l) => ({
      nom: l.nom.trim(), prenom: l.prenom.trim(), dateNaissance: l.dateNaissance, quotePartPct: lireMontant(l.quotePart),
    }));
  }
}

export interface ClauseVersion {
  version: number;
  type: TypeClause;
  /** Clause standard : texte signé. */
  texte: string | null;
  beneficiaires: (Beneficiaire & { accepte: boolean })[];
  debut: string;
  /** Vide : clause en vigueur. */
  fin: string | null;
}

export interface ClauseContrat {
  numeroContrat: string;
  produit: Produit;
  enVigueur: ClauseVersion;
  historique: ClauseVersion[];
  /** Clause acceptée par un bénéficiaire : motif et coordonnées du service client. */
  nonModifiable: string | null;
  serviceClient: string | null;
  clauseStandard: ClauseStandard;
}

export interface DemandeClause {
  id: string;
  numeroContrat: string;
  /** Version affichée : refus si elle a changé depuis (deux onglets). */
  versionVue: number;
  type: TypeClause;
  beneficiaires: Beneficiaire[];
}

export interface ClauseASigner {
  id: string;
  numeroContrat: string;
  type: TypeClause;
  texte: string | null;
  beneficiaires: Beneficiaire[];
  statut: 'A_SIGNER' | 'SIGNE';
  codeEnvoyeLe: string | null;
  signeLe: string | null;
}

// CU-343 (AV-14) / CU-620 (PER-33) : bénéficiaires en cas de décès d'un contrat signé (/clauses-deces). Rien à voir avec
// « Mes bénéficiaires » (virements).
@Injectable({ providedIn: 'root' })
export class ClauseDecesService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/clauses-deces`;

  // withCredentials : le cookie de session part vers le gateway (autre adresse que l'écran, CU-417).
  consulter(contrat: string): Observable<ClauseContrat> {
    return this.http.get<ClauseContrat>(this.url, { params: { contrat }, withCredentials: true });
  }

  saisir(demande: DemandeClause): Observable<ClauseASigner> {
    return this.http.post<ClauseASigner>(this.url, demande, { withCredentials: true });
  }

  envoyerCode(id: string): Observable<ClauseASigner> {
    return this.http.post<ClauseASigner>(`${this.url}/${id}/code`, {}, { withCredentials: true });
  }

  signer(id: string, code: string): Observable<ClauseASigner> {
    return this.http.post<ClauseASigner>(`${this.url}/${id}/signature`, { code }, { withCredentials: true });
  }
}
