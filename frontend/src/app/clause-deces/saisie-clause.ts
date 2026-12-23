import { Component, input, output } from '@angular/core';
import { ErreurChamp } from '../pedagogie/erreur-champ';
import { BENEFICIAIRES_MAX, LigneClause, SaisieEnCours, TypeClause } from './clause';

// CU-343 / CU-620 : seul composant de saisie d'une clause bénéficiaire (souscription et contrat signé).
@Component({
  selector: 'app-saisie-clause',
  imports: [ErreurChamp],
  template: `
    <fieldset data-test="clause">
      <legend>Bénéficiaires en cas de décès (facultatif)</legend>
      @if (etat().standard(); as standard) {
        @for (c of choix; track c.type) {
          <label class="choix">
            <input type="radio" name="clause" [attr.data-test]="'clause-' + c.type" [checked]="etat().type() === c.type" (change)="etat().choisir(c.type); modifiee.emit()" />
            <span>{{ c.libelle }}@if (c.type === 'STANDARD') {<span data-test="texte-standard"> : « {{ standard.texte }} »</span>}</span>
          </label>
        }
      }
      @if (!etat().standard() || etat().type() === 'NOMMEE') {
        @for (ligne of etat().lignes(); track $index; let i = $index) {
          <div class="beneficiaire" data-test="beneficiaire" role="group" [attr.aria-label]="'Bénéficiaire ' + (i + 1)">
            <label>Nom <input maxlength="70" autocomplete="off" [value]="ligne.nom" (input)="changer(i, 'nom', $event)" /></label>
            <label>Prénom <input maxlength="70" autocomplete="off" [value]="ligne.prenom" (input)="changer(i, 'prenom', $event)" /></label>
            <label>Date de naissance
              <input type="date" autocomplete="off" [value]="ligne.dateNaissance" (input)="changer(i, 'dateNaissance', $event)" />
            </label>
            <label>Quote-part (%)
              <input inputmode="decimal" autocomplete="off" [value]="ligne.quotePart" (input)="changer(i, 'quotePart', $event)" />
            </label>
            <button class="lien" type="button" (click)="etat().retirer(i); modifiee.emit(); ajouter.focus()">Retirer<span class="sr-only"> le bénéficiaire {{ i + 1 }}</span></button>
          </div>
        }
        <button #ajouter class="btn o" type="button" data-test="ajouter" (click)="etat().ajouter(); modifiee.emit()">Ajouter un bénéficiaire</button>
        @if (etat().lignes().length >= max) {
          <p data-test="maximum">{{ max }} bénéficiaires au plus.</p>
        }
        @if (etat().lignes().length > 0 && !etat().totalCent()) {
          <app-erreur-champ pour="clause" data-test="quotes-parts" message="Les quotes-parts doivent totaliser 100 %" />
        }
      }
      @if (etat().standard() ? etat().type() === 'AUCUN' : etat().lignes().length === 0) {
        <p data-test="succession">Sans bénéficiaire désigné, le capital entrera dans votre succession.</p>
      }
    </fieldset>
  `,
  styles: `
    :host { display: block; min-width: 0; width: 100%; }
    fieldset { display: grid; grid-template-columns: minmax(0, 1fr); gap: 10px; min-width: 0; justify-items: start; }
    label { display: grid; grid-template-columns: minmax(0, 1fr); gap: 4px; min-width: 0; font-weight: 700; }
    .choix { display: flex; gap: 8px; align-items: baseline; font-weight: 400; }
    .beneficiaire { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 140px), 1fr)); gap: 8px; align-items: end;
      width: 100%; box-sizing: border-box; padding: 8px; border: 1px solid #eef1f5; border-radius: 8px; }
    .beneficiaire input { width: 100%; min-width: 0; box-sizing: border-box; }
    p { margin: 0; }
  `,
})
export class SaisieClause {
  readonly etat = input.required<SaisieEnCours>();
  /** Choix ou saisie changés par la cliente : l'écran efface le refus affiché, qui ne les concerne plus. */
  readonly modifiee = output();
  protected readonly max = BENEFICIAIRES_MAX;
  protected readonly choix: { type: TypeClause; libelle: string }[] = [
    { type: 'AUCUN', libelle: 'Aucun bénéficiaire' },
    { type: 'STANDARD', libelle: 'Clause standard' },
    { type: 'NOMMEE', libelle: 'Personnes nommées' },
  ];

  protected changer(index: number, champ: keyof LigneClause, event: Event): void {
    this.etat().changer(index, champ, (event.target as HTMLInputElement).value);
    this.modifiee.emit();
  }
}
