import { Injectable } from '@angular/core';
import type { LigneClause, TypeClause } from '../clause-deces/clause';
import { OrigineFonds, Produit } from '../souscription/souscription';

/** Saisie de l'étape « Mon versement », telle que tapée (pas encore envoyée). */
export interface Brouillon {
  montant: string;
  origineFonds: OrigineFonds | null;
  precision: string;
  typeClause: TypeClause;
  lignes: LigneClause[];
}

// Lot 5 (D6) : le retour arrière conserve les saisies tant que la session est ouverte. Gardées en mémoire de
// l'application seulement (rien en base, rien dans le navigateur) : perdues à la fermeture de l'onglet. CU-571 : liées à
// la cliente qui les a tapées, effacées à la signature et à la fermeture de la session (SaisiesEnCours).
@Injectable({ providedIn: 'root' })
export class BrouillonSouscription {
  private readonly saisies = new Map<Produit, { identifiant: string; brouillon: Brouillon }>();

  /** Saisie de cette cliente ; celle d'une autre est jetée, jamais rendue. */
  lire(identifiant: string | null, produit: Produit): Brouillon | undefined {
    const saisie = this.saisies.get(produit);
    if (saisie?.identifiant === identifiant) {
      return saisie?.brouillon;
    }
    this.oublier(produit);
    return undefined;
  }

  /** Sans cliente connue, rien n'est gardé. */
  garder(identifiant: string | null, produit: Produit, brouillon: Brouillon): void {
    if (identifiant !== null) {
      this.saisies.set(produit, { identifiant, brouillon });
    }
  }

  oublier(produit: Produit): void {
    this.saisies.delete(produit);
  }

  oublierTout(): void {
    this.saisies.clear();
  }
}
