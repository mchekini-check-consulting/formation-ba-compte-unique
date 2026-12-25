import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';

export type Produit = 'PER' | 'AV';
export type ModeGestion = 'LIBRE' | 'PILOTEE' | 'MANDAT';
export type ProfilGestion = 'PRUDENT' | 'EQUILIBRE' | 'DYNAMIQUE';

export const PROFILS: Record<ProfilGestion, string> = { PRUDENT: 'Prudent', EQUILIBRE: 'Équilibré', DYNAMIQUE: 'Dynamique' };
export const LIBELLE_MODE: Record<ModeGestion, string> = { LIBRE: 'Libre', PILOTEE: 'Pilotée', MANDAT: 'Sous mandat' };

/** Lot 4 : un contrat PER ou assurance vie de la cliente (données en base, sans valorisation). */
export interface LigneContrat {
  produit: Produit;
  numeroContrat: string;
  ouvertLe: string;
  mode: ModeGestion;
  profil: ProfilGestion;
}

/** CU-706 : « Assurance vie n° AV-1234ABCD, ouverte le 03/12/2026 ». */
export function nomContrat(c: Pick<LigneContrat, 'produit' | 'numeroContrat' | 'ouvertLe'>): string {
  return `${c.produit === 'PER' ? 'PER' : 'Assurance vie'} n° ${c.numeroContrat}, ${ouvertLe(c.produit, c.ouvertLe)}`;
}

export function ouvertLe(produit: Produit, iso: string): string {
  const jour = new Date(iso).toLocaleDateString('fr-FR', { timeZone: 'Europe/Paris' });
  return `${produit === 'PER' ? 'ouvert' : 'ouverte'} le ${jour}`;
}

export interface LigneAllocation {
  codeIsin: string;
  nom: string;
  /** Lot 6 : catégorie du catalogue, pour la répartition par catégorie. */
  categorie: string;
  /** Vide pour le fonds en euros, qui n'a pas de niveau sur l'échelle de 1 à 7. */
  niveauRisque: number | null;
  nonCote: boolean;
  partPct: number;
}

export interface Contraintes {
  partMinNonCotePct: number;
  partMinFaibleRisquePct: number;
  horizonAnnees: number | null;
  grilleAValider: boolean;
}

export interface Changement {
  mode: ModeGestion;
  profil: ProfilGestion;
  horizonAnnees: number | null;
  frais: number;
  changeLe: string;
}

export interface Reequilibrage {
  demandeLe: string;
  montantArbitre: number;
  arbitrages: { ordreId: string; supportDepart: string; supportArrivee: string; montant: number }[];
}

export interface ContratGestion {
  numeroContrat: string;
  ouvertLe: string;
  mode: ModeGestion;
  profil: ProfilGestion;
  changeLe: string;
  encours: number;
  /** AV : encours des supports non cotés, conservés hors gestion pilotée (0 pour le PER). */
  encoursNonCote: number;
  contraintes: Contraintes;
  allocation: LigneAllocation[];
  allocationIndisponible: string | null;
  historique: Changement[];
  reequilibrages: Reequilibrage[];
}

export interface EtatGestion {
  produit: Produit;
  profilInvestisseur: ProfilGestion | null;
  contratsDeTest: boolean;
  mandat: { tauxToutComprisPct: number; montantMinimum: number };
  contrat: ContratGestion | null;
}

// CU-314 (PER-07) et CU-338 (AV-07) : choix du mode de gestion d'un contrat PER ou assurance vie. Les règles (profil
// plafonné, minimum du mandat, parts minimales) sont contrôlées par le backend, qui renvoie le message à afficher.
@Injectable({ providedIn: 'root' })
export class GestionService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/gestion`;

  // withCredentials : le cookie de session part vers le gateway (autre adresse que l'écran, CU-417).
  /** CU-706 : gestion de ce contrat ; 404 pour un contrat inconnu ou d'une autre cliente. */
  etat(contrat: string): Observable<EtatGestion> {
    return this.http.get<EtatGestion>(this.url, { params: { contrat }, withCredentials: true });
  }

  sansContrat(produit: Produit): Observable<EtatGestion> {
    return this.http.get<EtatGestion>(this.url, { params: { produit }, withCredentials: true });
  }

  /** Lot 4 : contrats de la cliente connectée, pour leurs lignes dans l'espace. */
  contrats(): Observable<LigneContrat[]> {
    return this.http.get<LigneContrat[]>(`${this.url}/contrats`, { withCredentials: true });
  }

  choisir(numeroContrat: string, mode: ModeGestion, profil: ProfilGestion | null): Observable<EtatGestion> {
    return this.http.post<EtatGestion>(`${this.url}/choix`, { numeroContrat, mode, profil }, { withCredentials: true });
  }
}
