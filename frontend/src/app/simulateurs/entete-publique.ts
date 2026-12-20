import { Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';

// Recette AV du 17/12 (CU-548), reprise par le simulateur PER (CU-555) : en-tête des simulateurs publics = barre de la
// landing page (fond, logo visible, pleine largeur, styles de src/landing.scss), hors du socle .espace dont les styles
// (barre .top grise) la déformaient. « Me connecter » ramène au simulateur après la connexion.
@Component({
  selector: 'app-entete-publique',
  imports: [RouterLink],
  template: `
    <div class="landing entete-publique">
      <header class="barre-site">
        <div class="barre-haut">
          <a routerLink="/" class="logo" aria-label="Hi-Tech Bank, accueil">Hi-Tech<span>Bank</span></a>
          <div class="top">
            <a class="btn o" routerLink="/connexion" [queryParams]="{ suite: suite() }" data-test="me-connecter">Me connecter</a>
          </div>
        </div>
      </header>
    </div>
  `,
  styles: `
    :host { display: block; }
    .entete-publique { min-height: 0; }
    .entete-publique .logo { text-decoration: none; }
  `,
})
export class EntetePublique {
  /** Adresse du simulateur, rouverte après la connexion. */
  readonly suite = input.required<string>();
}
