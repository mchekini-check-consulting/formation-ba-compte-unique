import { Component, computed, input } from '@angular/core';

/** Une barre : versements cumulés et gains (capital − versements) à la fin de l'année. */
export interface BarreCapital {
  annee: number;
  verse: number;
  gains: number;
  capital: number;
}

// CU-548, repris par le simulateur PER (CU-555) : graphique année par année (part versée / part gagnée), décoratif
// (aria-hidden) ; chaque simulateur le double d'un tableau accessible (RGAA).
@Component({
  selector: 'app-graphique-capital',
  template: `
    <figure>
      <svg class="barres" aria-hidden="true" focusable="false" [attr.viewBox]="'0 0 ' + barres().length * 10 + ' 100'" preserveAspectRatio="none">
        @for (b of barres(); track b.annee; let i = $index) {
          <rect [attr.x]="i * 10 + 1.5" [attr.y]="100 - b.verse" width="7" [attr.height]="b.verse" fill="#0b2545" />
          <rect [attr.x]="i * 10 + 1.5" [attr.y]="100 - b.verse - b.gains" width="7" [attr.height]="b.gains" fill="#00b894" />
        }
      </svg>
      <figcaption class="legende"><span style="--c: #0b2545">Part versée</span><span style="--c: #00b894">Part gagnée</span></figcaption>
    </figure>
  `,
  styles: `
    figure { margin: 0; }
    .barres { width: 100%; height: 180px; }
    .legende { display: flex; gap: 16px; font-size: 13px; }
    .legende span::before { content: ""; display: inline-block; width: 10px; height: 10px; margin-right: 6px; background: var(--c); }
  `,
})
export class GraphiqueCapital {
  readonly annees = input.required<BarreCapital[]>();

  /** Hauteur de chaque barre (part versée, part gagnée), en % de la plus haute. */
  protected readonly barres = computed(() => {
    const annees = this.annees();
    const max = Math.max(1, ...annees.map((a) => Math.max(a.capital, a.verse)));
    return annees.map((a) => ({ annee: a.annee, verse: (Math.min(a.verse, a.capital) / max) * 100, gains: (Math.max(0, a.gains) / max) * 100 }));
  });
}
