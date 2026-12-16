import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { JoursNonOuvresTest } from './jours-non-ouvres-test';

const URL = '/api/backend/test/calendrier';
const NOEL = { jour: '2026-12-25', libelle: 'Noël' };
const LENDEMAIN = { jour: '2026-12-26', libelle: 'Lendemain de Noël' };

async function ouvrir(jours: object, statut = 200) {
  TestBed.configureTestingModule({ imports: [JoursNonOuvresTest], providers: [provideHttpClient(), provideHttpClientTesting()] });
  const fixture = TestBed.createComponent(JoursNonOuvresTest);
  const http = TestBed.inject(HttpTestingController);
  const page = fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  await rafraichir();
  http.expectOne(URL).flush(jours, statut === 200 ? undefined : { status: statut, statusText: 'Refus' });
  await rafraichir();
  const texte = (selecteur: string) => page.querySelector(selecteur)?.textContent?.replace(/\s+/g, ' ').trim();
  const ajouter = async (date: string, libelle: string) => {
    page.querySelector<HTMLInputElement>('[data-test="date-non-ouvree"]')!.value = date;
    page.querySelector<HTMLInputElement>('[data-test="libelle-non-ouvre"]')!.value = libelle;
    page.querySelector('[data-test="jours-non-ouvres"] form')!.dispatchEvent(new Event('submit'));
    await rafraichir();
  };
  return { page, http, rafraichir, texte, ajouter };
}

// TECH-18 : calendrier des jours non ouvrés sur /test/parametres.
describe('Jours non ouvrés', () => {
  it('liste les jours, en ajoute un puis en retire un, en rechargeant la liste', async () => {
    const { page, http, rafraichir, texte, ajouter } = await ouvrir([NOEL]);
    expect(page.querySelectorAll('[data-test="jour-non-ouvre"]').length).toBe(1);
    expect(texte('[data-test="jour-non-ouvre"] td')).toBe('25/12/2026');
    expect(texte('[data-test="jour-non-ouvre"] td:nth-child(2)')).toBe('Noël');

    await ajouter('2026-12-26', 'Lendemain de Noël');
    const ajout = http.expectOne(URL);
    expect([ajout.request.method, ajout.request.body]).toEqual(['POST', LENDEMAIN]);
    ajout.flush(LENDEMAIN);
    await rafraichir();
    http.expectOne(URL).flush([NOEL, LENDEMAIN]);
    await rafraichir();
    expect(texte('[data-test="succes-calendrier"]')).toBe('26/12/2026 ajouté au calendrier. Le changement est noté dans le journal.');
    expect(page.querySelectorAll('[data-test="jour-non-ouvre"]').length).toBe(2);

    page.querySelector<HTMLElement>('[aria-label="Retirer le 25/12/2026"]')!.click();
    await rafraichir();
    const retrait = http.expectOne(`${URL}/2026-12-25`);
    expect(retrait.request.method).toBe('DELETE');
    retrait.flush(null);
    await rafraichir();
    http.expectOne(URL).flush([LENDEMAIN]);
    await rafraichir();
    expect(texte('[data-test="succes-calendrier"]')).toContain('25/12/2026 retiré du calendrier');
    expect(page.querySelectorAll('[data-test="jour-non-ouvre"]').length).toBe(1);
    http.verify();
  });

  it('refuse une date vide sans appeler le serveur et affiche le refus du serveur', async () => {
    const { http, texte, ajouter, rafraichir } = await ouvrir([]);
    expect(texte('[data-test="jours-non-ouvres"] tbody')).toBe('Aucun jour non ouvré.');

    await ajouter('', 'Noël');
    expect(texte('[data-test="erreur-calendrier"]')).toBe('Indiquez la date du jour non ouvré.');
    http.verify();

    await ajouter('2026-12-25', 'Noël');
    http.expectOne(URL).flush({ message: 'Ce jour est déjà dans le calendrier.' }, { status: 400, statusText: 'Refus' });
    await rafraichir();
    expect(texte('[data-test="erreur-calendrier"]')).toBe('Ce jour est déjà dans le calendrier.');
    http.verify();
  });

  it('affiche un message clair si la page de test est absente (preprod, prod)', async () => {
    const { texte } = await ouvrir({}, 404);
    expect(texte('[data-test="erreur-calendrier"]')).toBe('Page de test indisponible dans cet environnement ou pour le moment.');
  });
});
