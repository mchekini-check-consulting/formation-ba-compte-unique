import { Directive, ElementRef, inject, input } from '@angular/core';

export type Chiffres = 'montant' | 'entier';

/** Garde les chiffres ; montant ou taux : aussi la première virgule ou le premier point (« 10 000,50 € » → « 10000,50 »). */
export function garderChiffres(texte: string, type: Chiffres): string {
  if (type === 'entier') {
    return texte.replace(/\D/g, '');
  }
  const [debut, ...suite] = texte.replace(/[^\d.,]/g, '').split(/(?=[.,])/);
  return debut + suite.map((s, i) => (i === 0 && !/^[.,]/.test(debut) ? s : s.slice(1))).join('');
}

// CU-708 : champs des simulateurs assurance vie et PER seulement ; les lettres ne s'inscrivent pas. Filtre sur le texte
// saisi, jamais sur les touches : raccourcis, effacement et collage restent libres.
@Directive({ selector: 'input[appChiffres]', host: { '(beforeinput)': 'refuser($event)', '(compositionend)': 'relire()' } })
export class SaisieChiffres {
  readonly appChiffres = input.required<Chiffres>();
  private readonly champ = inject<ElementRef<HTMLInputElement>>(ElementRef).nativeElement;

  constructor() {
    // En capture : la valeur est nettoyée avant d'être lue par la page.
    this.champ.addEventListener('input', (e) => this.nettoyer(e as InputEvent), { capture: true });
  }

  /** Lettre tapée : refusée avant d'être inscrite, pour garder l'annulation (Ctrl+Z). */
  protected refuser(e: InputEvent): void {
    if (e.inputType === 'insertText' && e.data && !garderChiffres(e.data, this.appChiffres())) {
      e.preventDefault();
    }
  }

  /** Accent mort (« ^ ») ou clavier prédictif : nettoyé à la fin de la composition. */
  protected relire(): void {
    this.champ.dispatchEvent(new Event('input', { bubbles: true }));
  }

  private nettoyer(e: InputEvent): void {
    const propre = garderChiffres(this.champ.value, this.appChiffres());
    if (e.isComposing || propre === this.champ.value) {
      return;
    }
    const curseur = garderChiffres(this.champ.value.slice(0, this.champ.selectionStart ?? undefined), this.appChiffres()).length;
    this.champ.value = propre;
    this.champ.setSelectionRange(curseur, curseur);
  }
}
