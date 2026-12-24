import { Component, computed, input, output } from '@angular/core';
import { ChampDate } from '../champ-date/champ-date';
import { lireDate, versIso } from '../identification/regles';
import { ErreurChamp, idErreur } from '../pedagogie/erreur-champ';
import { STYLE_SIMULATEUR } from '../simulateurs/style-simulateur';
import { lireMontant } from '../souscription/souscription-page';

export const MONTANT_INVALIDE = 'Indiquez un montant en euros, par exemple 15 000 ou 15 000,50';

/** null : champ vide ; NaN : saisie illisible ou négative. */
export const montantSaisi = (texte: string): number | null => (texte.trim() ? lireMontant(texte) : null);

export const DATE_INVALIDE = 'Indiquez une date au format JJ/MM/AAAA';

/** AAAA-MM-JJ -> JJ/MM/AAAA, vide sans date. */
export const texteDate = (iso: string | null | undefined): string => (iso ?? '').split('-').reverse().join('/');
/** null : champ vide ; '' : date illisible. */
export const dateSaisie = (texte: string): string | null => (texte.trim() ? (lireDate(texte) ? versIso(texte) : '') : null);

const STYLE = STYLE_SIMULATEUR + ':host { display: grid; gap: 4px; min-width: 0; }';

// CU-600 : champ de saisie du dossier immobilier : libellé, aide et erreur reliés au champ (aria-describedby).
@Component({
  selector: 'app-champ-saisie',
  imports: [ErreurChamp],
  template: `
    <label [for]="cle()">{{ libelle() }}
      <input [id]="cle()" [attr.inputmode]="mode()" autocomplete="off" [attr.data-test]="cle()" [value]="valeur()" (input)="changement.emit($any($event.target).value)"
        [attr.aria-invalid]="!!erreur()" [attr.aria-describedby]="decrit()" />
    </label>
    @if (aide()) { <p class="aide" [id]="cle() + '-aide'">{{ aide() }}</p> }
    <app-erreur-champ [pour]="cle()" [message]="erreur()" />
  `,
  styles: STYLE,
})
export class ChampSaisie {
  /** id du champ, unique dans la page. */
  readonly cle = input.required<string>();
  readonly libelle = input.required<string>();
  readonly valeur = input('');
  readonly erreur = input<string | undefined>();
  readonly aide = input('');
  readonly mode = input<'decimal' | 'numeric' | 'text'>('decimal');
  readonly changement = output<string>();
  protected readonly decrit = computed(() => [this.erreur() ? idErreur(this.cle()) : '', this.aide() ? `${this.cle()}-aide` : ''].filter(Boolean).join(' ') || null);
}

/** Même présentation pour une liste de choix ; valeur vide : rien de choisi. */
@Component({
  selector: 'app-champ-choix',
  imports: [ErreurChamp],
  template: `
    <label [for]="cle()">{{ libelle() }}
      <select [id]="cle()" [attr.data-test]="cle()" (change)="changement.emit($any($event.target).value)"
        [attr.aria-invalid]="!!erreur()" [attr.aria-describedby]="erreur() ? id(cle()) : null">
        <option value="" [selected]="!valeur()">Choisir</option>
        @for (o of options(); track o.code) { <option [value]="o.code" [selected]="valeur() === o.code">{{ o.libelle }}</option> }
      </select>
    </label>
    <app-erreur-champ [pour]="cle()" [message]="erreur()" />
  `,
  styles: STYLE,
})
export class ChampChoix {
  readonly cle = input.required<string>();
  readonly libelle = input.required<string>();
  readonly options = input.required<{ code: string; libelle: string }[]>();
  readonly valeur = input<string | null>(null);
  readonly erreur = input<string | undefined>();
  readonly changement = output<string>();
  protected readonly id = idErreur;
}

/** Date JJ/MM/AAAA avec calendrier ; .ident : portée du style commun du calendrier. */
@Component({
  selector: 'app-champ-jour',
  imports: [ChampDate, ErreurChamp],
  template: `
    <label [for]="cle()">{{ libelle() }}</label>
    <div class="ident">
      <app-champ-date [idChamp]="cle()" [libelle]="nom()" [valeur]="valeur()" [invalide]="!!erreur()" [decritPar]="decrit()" [anneeMin]="anneeMin()" [anneeMax]="anneeMax()" (changement)="changement.emit($event)" />
    </div>
    @if (aide()) { <p class="aide" [id]="cle() + '-aide'">{{ aide() }}</p> }
    <app-erreur-champ [pour]="cle()" [message]="erreur()" />
  `,
  styles: STYLE,
})
export class ChampJour {
  readonly cle = input.required<string>();
  readonly libelle = input.required<string>();
  /** Nom de la date dans le calendrier : « date limite ». */
  readonly nom = input.required<string>();
  readonly valeur = input('');
  readonly erreur = input<string | undefined>();
  readonly aide = input('');
  readonly anneeMin = input.required<number>();
  readonly anneeMax = input.required<number>();
  readonly changement = output<string>();
  protected readonly decrit = computed(() => [this.erreur() ? idErreur(this.cle()) : '', this.aide() ? `${this.cle()}-aide` : ''].filter(Boolean).join(' ') || null);
}
