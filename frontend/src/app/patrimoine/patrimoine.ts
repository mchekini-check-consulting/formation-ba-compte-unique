import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';

export type Categorie = 'COMPTE_COURANT' | 'EPARGNE' | 'PLACEMENTS' | 'CREDITS';
export type TypeProduit = 'COMPTE_COURANT' | 'LIVRET_A' | 'PER' | 'AV' | 'CREDIT';

/** CU-356 : un produit, tel que le backend le lit à la source de sa page (montants en euros, dates ISO). */
export interface ProduitPatrimoine {
  type: TypeProduit;
  id: string;
  reference: string;
  montant: number;
  dateValeur: string | null;
  enCoursInvestissement: number | null;
  statut: string | null;
  finRetractation: string | null;
  mensualite: number | null;
  prochaineEcheance: string | null;
  /** CU-706 : ouverture du contrat (PER, assurance vie). */
  ouvertLe: string | null;
}

export interface Rubrique {
  categorie: Categorie;
  disponible: boolean;
  produits: ProduitPatrimoine[];
}

export interface Totaux {
  avoirs: number;
  dettes: number;
  net: number;
}

export interface Part {
  categorie: Categorie;
  montant: number;
  pourcentage: number;
}

/** CU-358 : totaux absents (null) dès qu'une rubrique est indisponible ; répartition alors vide. */
export interface VuePatrimoine {
  rubriques: Rubrique[];
  totaux: Totaux | null;
  repartition: Part[];
}

export const TITRES: Record<Categorie, string> = {
  COMPTE_COURANT: 'Compte courant',
  EPARGNE: 'Épargne',
  PLACEMENTS: 'Placements',
  CREDITS: 'Crédits',
};

export const LIBELLES: Record<TypeProduit, string> = {
  COMPTE_COURANT: 'Compte courant',
  LIVRET_A: 'Livret A',
  PER: 'Plan d’épargne retraite (PER)',
  AV: 'Assurance vie',
  CREDIT: 'Crédit à la consommation',
};

/** Nom court du produit dans le libellé de son lien (« Voir le détail de mon PER PER-… »). */
const NOMS_COURTS: Record<TypeProduit, string> = {
  COMPTE_COURANT: 'compte courant',
  LIVRET_A: 'Livret A',
  PER: 'PER',
  AV: 'assurance vie',
  CREDIT: 'crédit',
};

/** CU-356 règle 8 : rubrique vide, liens vers la découverte des produits. */
export const DECOUVERTES: Record<Categorie, { libelle: string; lien: string; queryParams?: Record<string, string> }[]> = {
  COMPTE_COURANT: [],
  EPARGNE: [{ libelle: 'Découvrir le Livret A', lien: '/epargne/livret-a' }],
  PLACEMENTS: [
    { libelle: 'Découvrir le PER', lien: '/decouvrir', queryParams: { produit: 'PER' } },
    { libelle: 'Découvrir l’assurance vie', lien: '/decouvrir', queryParams: { produit: 'AV' } },
  ],
  CREDITS: [{ libelle: 'Simuler un crédit', lien: '/simulateur-credit' }],
};

export const MESSAGE_INDISPONIBLE = 'Montant momentanément indisponible';
export const TOTAL_INDISPONIBLE = 'Total momentanément indisponible';

/** Ancre du produit dans /patrimoine ou /comptes : « ← Retour » de sa page y ramène (CU-359 règle 2, CU-709). */
export function ancre(p: Pick<ProduitPatrimoine, 'type' | 'id'>): string {
  return `produit-${p.type}-${p.id}`.replace(/[^A-Za-z0-9_-]/g, '-');
}

/**
 * CU-359 : page de détail du produit, avec ?patrimoine=<ancre> (ou ?comptes=<ancre>, CU-709) pour le retour. Crédit : aucune page tant que
 * l'échéancier (CU-372) n'existe pas (BA, 18/12/2026) : null.
 */
export function lienDetail(
  p: Pick<ProduitPatrimoine, 'type' | 'id'>,
  liste: 'patrimoine' | 'comptes' = 'patrimoine',
): { lien: string[]; queryParams: Record<string, string> } | null {
  const retour: Record<string, string> = { [liste]: ancre(p) };
  switch (p.type) {
    case 'COMPTE_COURANT':
      return { lien: ['/comptes', p.id], queryParams: retour };
    case 'LIVRET_A':
      return { lien: ['/mon-livret-a'], queryParams: retour };
    case 'PER':
    case 'AV':
      return { lien: ['/suivi'], queryParams: { contrat: p.id, ...retour } };
    default:
      return null;
  }
}

/** Retour d'une page de produit : la liste affichée revient sur ce produit, qui reçoit le focus. */
export function revenirAuProduit(document: Document, fragment: string | null): void {
  const produit = fragment ? document.getElementById(fragment) : null;
  produit?.scrollIntoView?.({ block: 'center' });
  produit?.querySelector<HTMLElement>('a')?.focus({ preventScroll: true });
}

export function libelleLien(p: ProduitPatrimoine): string {
  return `Voir le détail de mon ${NOMS_COURTS[p.type]} ${p.reference}`;
}

// CU-356, CU-358, CU-364 : GET /patrimoine, Mon patrimoine de la cliente connectée (tout est calculé par le backend).
@Injectable({ providedIn: 'root' })
export class PatrimoineService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/patrimoine`;

  lire(): Observable<VuePatrimoine> {
    return this.http.get<VuePatrimoine>(this.url, { withCredentials: true });
  }
}
