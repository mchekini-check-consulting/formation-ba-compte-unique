import { Component, computed, input } from '@angular/core';

/** Un segment de l'anneau : sa part (en %) et sa couleur. */
export interface Segment {
  libelle: string;
  pourcentage: number;
  couleur: string;
}

const RAYON = 15.915; // circonférence de 100 : un % = une unité de trait.

// CU-364 : graphique en anneau, en SVG sans bibliothèque, décoratif (aria-hidden) comme le graphique des simulateurs ;
// la page le double d'un tableau accessible (catégorie, montant, %).
@Component({
  selector: 'app-anneau',
  template: `
    <svg class="anneau" viewBox="0 0 42 42" aria-hidden="true" focusable="false">
      <circle cx="21" cy="21" [attr.r]="rayon" fill="none" stroke="#e5eaf3" stroke-width="6" />
      @for (s of arcs(); track s.libelle) {
        <circle cx="21" cy="21" [attr.r]="rayon" fill="none" [attr.stroke]="s.couleur" stroke-width="6"
                [attr.stroke-dasharray]="s.pourcentage + ' ' + (100 - s.pourcentage)" [attr.stroke-dashoffset]="s.decalage" />
      }
    </svg>
  `,
  styles: `
    .anneau { width: 180px; height: 180px; flex: none; }
  `,
})
export class Anneau {
  readonly segments = input.required<Segment[]>();
  protected readonly rayon = RAYON;

  /** Chaque arc commence où le précédent finit, à partir de midi. */
  protected readonly arcs = computed(() => {
    let debut = 0;
    return this.segments().map((s) => {
      const arc = { ...s, decalage: 25 - debut };
      debut += s.pourcentage;
      return arc;
    });
  });
}
