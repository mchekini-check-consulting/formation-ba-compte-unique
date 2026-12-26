import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Chiffres, SaisieChiffres, garderChiffres } from './saisie-chiffres';

@Component({
  imports: [SaisieChiffres],
  template: `<input [appChiffres]="type()" [value]="lu()" (input)="lu.set($any($event.target).value)" />`,
})
class Page {
  readonly type = signal<Chiffres>('montant');
  readonly lu = signal('');
}

function ouvrir(type: Chiffres = 'montant') {
  const fixture = TestBed.createComponent(Page);
  fixture.componentInstance.type.set(type);
  fixture.detectChanges();
  const champ = (fixture.nativeElement as HTMLElement).querySelector('input')!;
  const saisir = (valeur: string, options: InputEventInit = {}) => {
    champ.value = valeur;
    champ.dispatchEvent(new InputEvent('input', { bubbles: true, ...options }));
  };
  const taper = (data: string | null, inputType = 'insertText') => {
    const e = new InputEvent('beforeinput', { data, inputType, cancelable: true });
    champ.dispatchEvent(e);
    return e.defaultPrevented;
  };
  return { champ, saisir, taper, page: fixture.componentInstance };
}

// CU-708 règle 5 : chiffres seulement dans les champs des deux simulateurs, sans gêner le clavier ni le collage.
describe('Saisie de chiffres', () => {
  it.each([
    ['10 000,50 €', 'montant', '10000,50'], ['12abc3', 'montant', '123'], ['1,5,7', 'montant', '1,57'], ['2.5', 'montant', '2.5'], ['.5.3', 'montant', '.53'],
    ['-1', 'montant', '1'], ['', 'montant', ''], ['8,5 ans', 'entier', '85'], ['abc', 'entier', ''],
  ])('« %s » (%s) → « %s »', (texte, type, attendu) => {
    expect(garderChiffres(texte, type as Chiffres)).toBe(attendu);
  });

  it('collage nettoyé avant d’être lu par la page, curseur gardé', () => {
    const { champ, saisir, page } = ouvrir();
    saisir('10 000,50 €');
    expect([champ.value, page.lu()]).toEqual(['10000,50', '10000,50']);
    expect(champ.selectionStart).toBe(8);
  });

  it('lettre refusée ; chiffre, virgule, effacement et annulation laissés libres', () => {
    const { taper } = ouvrir();
    expect(taper('a')).toBe(true);
    expect(taper('5')).toBe(false);
    expect(taper(',')).toBe(false);
    expect(taper(null, 'deleteContentBackward')).toBe(false);
    expect(taper(null, 'historyUndo')).toBe(false);
    expect(ouvrir('entier').taper(',')).toBe(true);
  });

  it('accent mort : nettoyé à la fin de la composition', () => {
    const { champ, saisir, page } = ouvrir();
    saisir('10^', { isComposing: true });
    expect(champ.value).toBe('10^');
    champ.dispatchEvent(new CompositionEvent('compositionend'));
    expect([champ.value, page.lu()]).toEqual(['10', '10']);
  });
});
