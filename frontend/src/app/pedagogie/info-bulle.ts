import { Component, computed, inject, input, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { catchError, of } from 'rxjs';
import { ParametresPublics, SupportsService } from '../supports/supports';

/**
 * Lot 7 (PO, 28 et 29/11/2026) : termes techniques expliqués par une info-bulle. Seul le nom du terme (pour le lecteur
 * d'écran) est ici : la phrase est un paramètre (INFOBULLE_* de helm.yaml, lu par GET /catalogue/parametres-publics),
 * modifiable sans toucher au code. {cle} y est remplacé par la mention de même clé (une seule source).
 */
export const GLOSSAIRE = {
  'unite-de-compte': { terme: 'Unité de compte' },
  'valeur-liquidative': { terme: 'Valeur liquidative' },
  'niveau-risque': { terme: 'Niveau de risque' },
  'non-cote': { terme: 'Non coté' },
  'fonds-euros': { terme: 'Fonds en euros' },
  'gestion-pilotee': { terme: 'Gestion pilotée' },
  'gestion-libre': { terme: 'Gestion libre' },
  'plafond-retraite': { terme: 'Plafond épargne retraite' },
} as const;

export type Terme = keyof typeof GLOSSAIRE;

/** Phrase d'une info-bulle : le paramètre, chaque {cle} remplacé par la mention de même clé ; '' sans paramètre. */
export function phraseInfoBulle(terme: Terme, p: Pick<ParametresPublics, 'infoBulles' | 'mentions'> | null): string {
  const modele = p?.infoBulles?.[terme] ?? '';
  return modele.replace(/\{([a-z-]+)\}/g, (_, cle: string) => p?.mentions?.[cle] ?? '').replace(/\s+/g, ' ').trim();
}

let numero = 0;

// Lot 7 : info-bulle d'un terme technique : bouton « ? » à côté du terme, phrase affichée au survol, au focus clavier
// ou au clic, refermée par Échap ; la phrase est reliée au bouton (aria-describedby) pour les lecteurs d'écran. Sans
// phrase (paramètre vide ou illisible), rien ne s'affiche.
@Component({
  selector: 'app-info',
  template: `
    @if (phrase(); as texte) {
      <span class="info-bulle" (mouseenter)="ouverte.set(true)" (mouseleave)="ouverte.set(false)">
        <button type="button" class="info-bouton" [attr.aria-label]="'Qu’est-ce que : ' + nom() + ' ?'"
          [attr.aria-describedby]="id" [attr.aria-expanded]="ouverte()" data-test="info"
          (click)="basculer($event)" (focus)="ouverte.set(true)" (blur)="ouverte.set(false)"
          (keydown.escape)="ouverte.set(false)">?</button>
        <span class="info-texte" role="tooltip" [id]="id" [class.visible]="ouverte()">{{ texte }}</span>
      </span>
    }
  `,
  styles: `
    .info-bulle { position: relative; display: inline-block; vertical-align: middle; margin-left: 6px; font-weight: 400; text-transform: none; letter-spacing: 0; }
    .info-bouton { width: 20px; height: 20px; border-radius: 50%; border: 1px solid #8a97ad; background: #fff; color: #0b2545; font: 700 12px/1 system-ui, sans-serif; cursor: help; padding: 0; }
    .info-bouton:focus-visible { outline: 3px solid #00b894; outline-offset: 2px; }
    .info-texte { position: absolute; z-index: 30; left: 50%; top: calc(100% + 8px); transform: translateX(-50%); width: max-content; max-width: 280px; padding: 10px 12px; border-radius: 10px; background: #0b2545; color: #fff; font-size: 13px; line-height: 1.45; text-align: left; box-shadow: 0 8px 24px rgba(11, 37, 69, .25); visibility: hidden; opacity: 0; transition: opacity .12s; }
    .info-texte.visible { visibility: visible; opacity: 1; }
    /* Téléphone et tablette : centrée sur le bouton, la phrase sortirait de l'écran ; elle s'affiche en bas, sur toute la largeur. */
    @media (max-width: 980px) { .info-texte { position: fixed; left: 16px; right: 16px; top: auto; bottom: 16px; transform: none; width: auto; max-width: none; } }
  `,
})
export class InfoBulle {
  readonly terme = input.required<Terme>();
  private readonly parametres = toSignal(
    inject(SupportsService).parametresPublics().pipe(catchError(() => of(null as ParametresPublics | null))),
    { initialValue: null },
  );
  protected readonly nom = computed(() => GLOSSAIRE[this.terme()].terme);
  protected readonly phrase = computed(() => phraseInfoBulle(this.terme(), this.parametres()));
  protected readonly ouverte = signal(false);
  protected readonly id = `info-${++numero}`;

  /** Le clic affiche la phrase (Échap ou la sortie du bouton la referme) ; dans une étiquette, il ne coche pas l’option. */
  protected basculer(event: Event): void {
    event.preventDefault();
    event.stopPropagation();
    this.ouverte.set(true);
  }
}
