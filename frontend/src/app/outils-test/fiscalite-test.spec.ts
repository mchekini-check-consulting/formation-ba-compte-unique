import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Type } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AvisFictifsTest, BaremeTest, nouvelleAnnee } from './fiscalite-test';

// CU-545 (PER-26) : outils de recette de l'import de l'avis (barème de l'impôt, avis fictifs).
const URL = '/api/backend/test/fiscalite';
const BAREME_2025 = [
  { debutEuros: 0, taux: 0 }, { debutEuros: 11601, taux: 11 }, { debutEuros: 29580, taux: 30 },
  { debutEuros: 84578, taux: 41 }, { debutEuros: 181918, taux: 45 },
];

const element = <T extends HTMLElement = HTMLElement>(page: HTMLElement, test: string) => page.querySelector<T>(`[data-test="${test}"]`);
const texte = (page: HTMLElement, test: string) => element(page, test)?.textContent?.replace(/[ \t\n]+/g, ' ').trim();

async function ouvrir<T>(composant: Type<T>) {
  TestBed.configureTestingModule({ imports: [composant], providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
  const fixture = TestBed.createComponent(composant);
  const http = TestBed.inject(HttpTestingController);
  const page = fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  await rafraichir();
  return { http, page, rafraichir };
}

function saisir(champ: HTMLInputElement, valeur: string) {
  champ.value = valeur;
  champ.dispatchEvent(new Event('input'));
}

describe('BaremeTest (CU-545, /test/parametres)', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('affiche le barème de chaque année et enregistre une tranche modifiée', async () => {
    const o = await ouvrir(BaremeTest);
    o.http.expectOne(`${URL}/bareme`).flush([{ anneeRevenus: 2025, tranches: BAREME_2025 }]);
    await o.rafraichir();
    expect(element<HTMLInputElement>(o.page, 'debut-2025-1')!.value).toBe('11601');
    saisir(element<HTMLInputElement>(o.page, 'debut-2025-1')!, '11 700');
    element(o.page, 'enregistrer-bareme-2025')!.click();
    const envoi = o.http.expectOne(`${URL}/bareme/2025`);
    expect(envoi.request.method).toBe('PUT');
    expect(envoi.request.body[1]).toEqual({ debutEuros: 11700, taux: 11 });
    envoi.flush({ anneeRevenus: 2025, tranches: BAREME_2025 });
    await o.rafraichir();
    expect(texte(o.page, 'succes-bareme')).toBe('Barème des revenus 2025 enregistré.');
  });

  it('ajoute une nouvelle année (5 taux, début à saisir) ; refus du serveur affiché', async () => {
    const o = await ouvrir(BaremeTest);
    o.http.expectOne(`${URL}/bareme`).flush([{ anneeRevenus: 2025, tranches: BAREME_2025 }]);
    await o.rafraichir();
    const annee = element<HTMLInputElement>(o.page, 'nouvelle-annee')!;
    annee.value = '2025';
    element(o.page, 'ajouter-annee')!.click();
    await o.rafraichir();
    expect(texte(o.page, 'erreur-bareme')).toBe('Le barème des revenus 2025 existe déjà : modifiez-le.');
    annee.value = 'abc';
    element(o.page, 'ajouter-annee')!.click();
    await o.rafraichir();
    expect(texte(o.page, 'erreur-bareme')).toBe('Saisissez une année de revenus (ex. 2026).');
    annee.value = '2026';
    element(o.page, 'ajouter-annee')!.click();
    await o.rafraichir();
    expect(element(o.page, 'bareme-2026')).not.toBeNull();
    element(o.page, 'enregistrer-bareme-2026')!.click();
    await o.rafraichir();
    expect(texte(o.page, 'erreur-bareme')).toBe('Chaque tranche a un début en euros entiers.');
    ['11800', '29900', '85000', '183000'].forEach((v, i) => saisir(element<HTMLInputElement>(o.page, `debut-2026-${i + 1}`)!, v));
    element(o.page, 'enregistrer-bareme-2026')!.click();
    const envoi = o.http.expectOne(`${URL}/bareme/2026`);
    expect(envoi.request.body).toEqual([
      { debutEuros: 0, taux: 0 }, { debutEuros: 11800, taux: 11 }, { debutEuros: 29900, taux: 30 },
      { debutEuros: 85000, taux: 41 }, { debutEuros: 183000, taux: 45 },
    ]);
    envoi.flush({ message: 'Les tranches sont rangées par début croissant, avec des taux croissants.' }, { status: 400, statusText: 'Bad Request' });
    await o.rafraichir();
    expect(texte(o.page, 'erreur-bareme')).toBe('Les tranches sont rangées par début croissant, avec des taux croissants.');
  });

  it('chargement impossible : message', async () => {
    const o = await ouvrir(BaremeTest);
    o.http.expectOne(`${URL}/bareme`).error(new ProgressEvent('error'));
    await o.rafraichir();
    expect(texte(o.page, 'erreur-bareme')).toBe('Le barème n’a pas pu être chargé.');
    expect(nouvelleAnnee(2027).tranches.map((t) => t.taux)).toEqual([0, 11, 30, 41, 45]);
  });
});

describe('AvisFictifsTest (CU-545, /test/avis-fictifs)', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('liste les avis fictifs avec le résultat attendu et le lien de téléchargement servi par le backend', async () => {
    const o = await ouvrir(AvisFictifsTest);
    o.http.expectOne(`${URL}/avis-fictifs`).flush([
      { fichier: 'avis-fictif-personne-seule-2025.pdf', libelle: 'Personne seule', attendu: 'Plafond 4 710 €' },
    ]);
    await o.rafraichir();
    expect(o.page.textContent).toContain('SPÉCIMEN – FICTIF');
    expect(element<HTMLAnchorElement>(o.page, 'avis-fictif-personne-seule-2025.pdf')!.getAttribute('href'))
      .toBe(`${URL}/avis-fictifs/avis-fictif-personne-seule-2025.pdf`);
    expect(texte(o.page, 'avis-fictifs')).toContain('Plafond 4 710 €');
  });

  it('liste indisponible : message', async () => {
    const o = await ouvrir(AvisFictifsTest);
    o.http.expectOne(`${URL}/avis-fictifs`).error(new ProgressEvent('error'));
    await o.rafraichir();
    expect(texte(o.page, 'erreur-avis')).toBe('La liste des avis fictifs n’a pas pu être chargée.');
  });
});
