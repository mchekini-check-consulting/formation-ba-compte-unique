import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ChampDate } from './champ-date';

describe('ChampDate (saisie guidée et calendrier, PO 13/12/2026)', () => {
  let fixture: ComponentFixture<ChampDate>;
  let page: HTMLElement;
  let emis: string[];

  const champ = () => page.querySelector<HTMLInputElement>('input')!;
  const boutonCalendrier = () => page.querySelector<HTMLButtonElement>('.bouton-calendrier')!;
  const jour = (cle: string) => page.querySelector<HTMLButtonElement>(`[data-jour="${cle}"]`)!;
  const calendrier = () => page.querySelector<HTMLElement>('.calendrier');
  const touche = async (cible: Element, key: string) => {
    cible.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
    await fixture.whenStable();
  };
  const taper = async (valeur: string, inputType = 'insertText', curseur = valeur.length) => {
    champ().value = valeur;
    champ().setSelectionRange(curseur, curseur);
    champ().dispatchEvent(new InputEvent('input', { inputType }));
    await fixture.whenStable();
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({ imports: [ChampDate] }).compileComponents();
    fixture = TestBed.createComponent(ChampDate);
    fixture.componentRef.setInput('idChamp', 'id-date');
    fixture.componentRef.setInput('libelle', 'date de naissance');
    fixture.componentRef.setInput('anneeMin', 1906);
    fixture.componentRef.setInput('anneeMax', 2008);
    fixture.componentRef.setInput('moisParDefaut', new Date(1996, 11, 13));
    // Dates possibles : jusqu'au 13/12/2008 (majeure).
    fixture.componentRef.setInput('selectionnable', (d: Date) => d <= new Date(2008, 11, 13));
    emis = [];
    fixture.componentInstance.changement.subscribe((v) => {
      emis.push(v);
      fixture.componentRef.setInput('valeur', v);
    });
    await fixture.whenStable();
    page = fixture.nativeElement as HTMLElement;
  });

  it('affiche le repère JJ/MM/AAAA et n’accepte que des chiffres', () => {
    expect(champ().placeholder).toBe('JJ/MM/AAAA');
    expect(champ().getAttribute('inputmode')).toBe('numeric');
    expect(champ().maxLength).toBe(10);
  });

  it('ajoute les « / » en frappe et place le curseur après', async () => {
    await taper('12');
    expect(champ().value).toBe('12/');
    expect(champ().selectionStart).toBe(3);
    await taper('12/03');
    expect(champ().value).toBe('12/03/');
    await taper('12/03/1958');
    expect(emis.at(-1)).toBe('12/03/1958');
  });

  it('effacer retire aussi le « / »', async () => {
    await taper('12/03/');
    await taper('12/03', 'deleteContentBackward');
    expect(champ().value).toBe('12/03');
    await taper('12/0', 'deleteContentBackward');
    expect(champ().value).toBe('12/0');
    await taper('12/', 'deleteContentBackward');
    await taper('12', 'deleteContentBackward');
    expect(champ().value).toBe('12');
  });

  it('un copier-coller donne la date formatée', async () => {
    await taper('12031958', 'insertFromPaste');
    expect(champ().value).toBe('12/03/1958');
    await taper('12/03/1958', 'insertFromPaste');
    expect(emis.at(-1)).toBe('12/03/1958');
  });

  it('ouvre le calendrier sur le mois par défaut, le jour en focus, puis le choix remplit le champ', async () => {
    boutonCalendrier().click();
    await fixture.whenStable();
    expect(boutonCalendrier().getAttribute('aria-expanded')).toBe('true');
    expect(calendrier()?.getAttribute('role')).toBe('dialog');
    expect(document.activeElement).toBe(jour('13/12/1996'));
    expect(jour('13/12/1996').getAttribute('aria-label')).toBe('vendredi 13 décembre 1996');
    jour('20/12/1996').click();
    await fixture.whenStable();
    expect(emis.at(-1)).toBe('20/12/1996');
    expect(calendrier()).toBeNull();
    expect(document.activeElement).toBe(champ());
  });

  it('rouvre le calendrier sur la date saisie', async () => {
    await taper('12/03/1958');
    boutonCalendrier().click();
    await fixture.whenStable();
    expect(jour('12/03/1958').classList).toContain('choisie');
    expect(jour('12/03/1958').closest('td')?.getAttribute('aria-selected')).toBe('true');
  });

  it('grise les dates refusées par la règle de l’écran : elles ne peuvent pas être choisies', async () => {
    fixture.componentRef.setInput('valeur', '01/12/2008');
    boutonCalendrier().click();
    await fixture.whenStable();
    const refusee = jour('14/12/2008');
    expect(refusee.classList).toContain('grise');
    expect(refusee.getAttribute('aria-disabled')).toBe('true');
    expect(refusee.getAttribute('aria-label')).toContain('non disponible');
    refusee.click();
    await fixture.whenStable();
    expect(emis).toEqual([]);
    expect(calendrier()).not.toBeNull();
  });

  it('choisit directement le mois et l’année dans les listes', async () => {
    boutonCalendrier().click();
    await fixture.whenStable();
    const [mois, annee] = [...page.querySelectorAll<HTMLSelectElement>('.calendrier select')];
    expect(annee.options[0].value).toBe('1906');
    expect(annee.options[annee.options.length - 1].value).toBe('2008');
    annee.value = '1958';
    annee.dispatchEvent(new Event('change'));
    await fixture.whenStable();
    mois.value = '2';
    mois.dispatchEvent(new Event('change'));
    await fixture.whenStable();
    expect(page.querySelector('.calendrier [aria-live]')?.textContent).toBe('mars 1958');
    jour('12/03/1958').click();
    await fixture.whenStable();
    expect(emis.at(-1)).toBe('12/03/1958');
  });

  it('se navigue au clavier : flèches, pages, début et fin de semaine, Entrée, Échap', async () => {
    boutonCalendrier().click();
    await fixture.whenStable();
    const grille = () => page.querySelector('table[role=grid]')!;
    await touche(grille(), 'ArrowRight');
    expect(document.activeElement).toBe(jour('14/12/1996'));
    await touche(grille(), 'ArrowDown');
    expect(document.activeElement).toBe(jour('21/12/1996'));
    await touche(grille(), 'ArrowLeft');
    await touche(grille(), 'ArrowUp');
    expect(document.activeElement).toBe(jour('13/12/1996'));
    await touche(grille(), 'PageUp');
    expect(document.activeElement).toBe(jour('13/11/1996'));
    await touche(grille(), 'PageDown');
    await touche(grille(), 'Home');
    expect(document.activeElement).toBe(jour('09/12/1996'));
    await touche(grille(), 'End');
    expect(document.activeElement).toBe(jour('15/12/1996'));
    expect(jour('15/12/1996').tabIndex).toBe(0);
    expect(jour('14/12/1996').tabIndex).toBe(-1);
    await touche(grille(), 'Enter');
    expect(emis.at(-1)).toBe('15/12/1996');

    boutonCalendrier().click();
    await fixture.whenStable();
    await touche(page.querySelector('.calendrier select')!, 'Escape');
    expect(calendrier()).toBeNull();
    expect(document.activeElement).toBe(boutonCalendrier());
  });

  it('les flèches partent du jour qui a le focus (souris puis clavier)', async () => {
    boutonCalendrier().click();
    await fixture.whenStable();
    jour('20/12/1996').focus();
    await fixture.whenStable();
    expect(jour('20/12/1996').tabIndex).toBe(0);
    await touche(page.querySelector('table')!, 'ArrowRight');
    expect(document.activeElement).toBe(jour('21/12/1996'));
  });

  it('ne sort pas des années du calendrier, et Entrée sur une date grisée ne fait rien', async () => {
    fixture.componentRef.setInput('valeur', '31/12/2008');
    boutonCalendrier().click();
    await fixture.whenStable();
    await touche(page.querySelector('table')!, 'ArrowRight');
    expect(document.activeElement).toBe(jour('31/12/2008'));
    await touche(page.querySelector('table')!, 'Enter');
    expect(emis).toEqual([]);
    page.querySelector<HTMLButtonElement>('.precedent')!.click();
    await fixture.whenStable();
    expect(page.querySelector('.calendrier [aria-live]')?.textContent).toBe('novembre 2008');
    page.querySelector<HTMLButtonElement>('.suivant')!.click();
    page.querySelector<HTMLButtonElement>('.suivant')!.click();
    await fixture.whenStable();
    expect(page.querySelector('.calendrier [aria-live]')?.textContent).toBe('décembre 2008');
  });

  it('se ferme avec « Fermer », un second clic sur le bouton ou un clic ailleurs', async () => {
    boutonCalendrier().click();
    await fixture.whenStable();
    page.querySelector<HTMLButtonElement>('.fermer')!.click();
    await fixture.whenStable();
    expect(calendrier()).toBeNull();
    boutonCalendrier().click();
    await fixture.whenStable();
    boutonCalendrier().click();
    await fixture.whenStable();
    expect(calendrier()).toBeNull();
    boutonCalendrier().click();
    await fixture.whenStable();
    calendrier()!.click();
    await fixture.whenStable();
    expect(calendrier()).not.toBeNull();
    document.body.click();
    await fixture.whenStable();
    expect(calendrier()).toBeNull();
  });
});
