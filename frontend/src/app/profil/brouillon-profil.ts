import { Injectable } from '@angular/core';

/** Réponses telles que tapées (pas encore validées) et situation fiscale affichée à ce moment-là. */
export interface SaisieProfil {
  identifiant: string;
  valeurs: Record<string, string>;
  situationId: number | null;
}

// CU-570 : les réponses commencées sont gardées pendant un import de l'avis d'imposition. En mémoire de l'application
// seulement (rien en base, rien dans le navigateur), pour la cliente connectée ; effacées dès leur reprise, à la
// déconnexion et à la fermeture de l'onglet.
@Injectable({ providedIn: 'root' })
export class BrouillonProfil {
  private saisie: SaisieProfil | null = null;

  garder(saisie: SaisieProfil): void {
    this.saisie = saisie;
  }

  /** Rend les réponses de cette cliente, une seule fois. */
  reprendre(identifiant: string): SaisieProfil | null {
    const saisie = this.saisie;
    this.oublier();
    return saisie?.identifiant === identifiant ? saisie : null;
  }

  oublier(): void {
    this.saisie = null;
  }
}
