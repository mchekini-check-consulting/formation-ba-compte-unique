import { Component, input } from '@angular/core';

/** Identifiant du message d'erreur d'un champ, à mettre dans l'aria-describedby du champ quand le message existe. */
export function idErreur(champ: string): string {
  return `${champ}-erreur`;
}

// Lot 7 (PO, 29/11/2026) : composant unique d'erreur de champ, partagé par tous les formulaires. Le texte est celui de
// la story, mot pour mot (fourni par l'écran) ; seuls l'emplacement (juste sous le champ) et la visibilité changent.
// Le champ porte aria-invalid et aria-describedby = idErreur(champ) ; le message est annoncé (role="alert").
@Component({
  selector: 'app-erreur-champ',
  template: `
    @if (message()) {
      <p class="erreur-champ" role="alert" [id]="id()" [attr.data-erreur]="pour()"><span>@if (titre()) {<b class="titre">{{ titre() }}</b>}{{ message() }}</span></p>
    }
  `,
  styles: `
    :host { display: block; }
    .erreur-champ { display: flex; gap: 8px; align-items: flex-start; margin: 6px 0 4px; padding: 7px 10px; border-radius: 8px; background: #fef3f2; border-left: 4px solid #b42318; color: #b42318; font-size: 13.5px; font-weight: 700; line-height: 1.4; }
    .titre { display: block; }
    .erreur-champ::before { content: "!"; flex: none; width: 18px; height: 18px; border-radius: 50%; background: #b42318; color: #fff; font-size: 12px; line-height: 18px; text-align: center; }
  `,
})
export class ErreurChamp {
  /** id du champ concerné. */
  readonly pour = input.required<string>();
  readonly message = input<string | null | undefined>('');
  /** Titre existant de l'écran, gardé mot pour mot (ex. « Connexion impossible »). */
  readonly titre = input('');
  protected id(): string {
    return idErreur(this.pour());
  }
}
