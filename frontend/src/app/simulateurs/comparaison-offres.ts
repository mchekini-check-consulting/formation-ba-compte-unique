import { Component, input } from '@angular/core';
import { euros } from '../livret-a/parametres';

/** CU-708 : réponse du serveur ; ecart : différence entre les deux capitaux arrondis affichés, sans signe. */
export interface Comparaison<R> {
  avecVosValeurs: R;
  avecNosFrais: R;
  ecart: number;
}

export interface LigneComparaison {
  /** Repère de test : « vous-<cle> » et « nous-<cle> ». */
  cle: string;
  libelle: string;
  vous: number;
  nous: number;
}

// CU-708 : les deux résultats côte à côte, l'un sous l'autre sur téléphone. Aucun jugement ni nom de concurrent.
@Component({
  selector: 'app-comparaison-offres',
  template: `
    <div class="offres">
      <section class="offre" aria-labelledby="offre-vous" data-test="offre-vous">
        <h3 id="offre-vous">Avec vos valeurs</h3>
        <dl>
          @for (l of lignes(); track l.cle) {
            <dt>{{ l.libelle }}</dt><dd [class.principal]="$first" [attr.data-test]="'vous-' + l.cle">{{ euros(l.vous) }}</dd>
          }
        </dl>
      </section>
      <section class="offre" aria-labelledby="offre-nous" data-test="offre-nous">
        <h3 id="offre-nous">Avec les frais de Hi-Tech Bank</h3>
        <dl>
          @for (l of lignes(); track l.cle) {
            <dt>{{ l.libelle }}</dt><dd [class.principal]="$first" [attr.data-test]="'nous-' + l.cle">{{ euros(l.nous) }}</dd>
          }
        </dl>
        @if (fraisVersementPct() === 0) {
          <p class="atout" data-test="frais-versement-nous">0 % de frais sur versement : chaque euro versé est investi.</p>
        }
      </section>
    </div>
    <p id="ecart" class="ecart" data-test="ecart">Écart entre les deux résultats : {{ euros(ecart()) }}.</p>
    <p class="aide">Versements, durée, répartition et rendements identiques : seuls les frais changent.</p>
  `,
  styles: `
    :host { display: grid; gap: 10px; }
    .offres { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 210px), 1fr)); gap: 12px; }
    .offre { min-width: 0; border: 1px solid #e5eaf3; border-radius: 12px; padding: 12px 14px; }
    h3 { margin: 0 0 8px; font-size: 16px; }
    dl { margin: 0; }
    dt { font-size: 13px; color: #5d6887; }
    dd { margin: 0 0 8px; font-weight: 700; overflow-wrap: anywhere; }
    .principal { font-size: 26px; font-weight: 800; color: #0b2545; }
    .atout { margin: 0; padding: 8px 10px; border-radius: 10px; background: #e7f8f3; color: #067647; font-size: 13px; font-weight: 700; }
    .ecart { margin: 0; font-weight: 800; }
    .aide { margin: 0; font-size: 13px; color: #5d6887; }
  `,
})
export class ComparaisonOffres {
  readonly lignes = input.required<LigneComparaison[]>();
  readonly ecart = input.required<number>();
  /** Nos frais sur versement en vigueur. */
  readonly fraisVersementPct = input.required<number>();
  protected readonly euros = euros;
}
