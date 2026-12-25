import { Type } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AntivirusDocuments } from './antivirus-documents';
import { DocumentsImmobilierTest } from './documents-immobilier-test';

const BASE = '/api/backend/test';
const RECU = { id: 3, type: 'Avis d’imposition', etat: 'RECU', raison: null, le: '2026-12-24T10:00:00+01:00' };

function ouvrir<T>(composant: Type<T>) {
  TestBed.configureTestingModule({ imports: [composant], providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
  const fixture = TestBed.createComponent(composant);
  const http = TestBed.inject(HttpTestingController);
  const page = fixture.nativeElement as HTMLElement;
  fixture.detectChanges();
  return {
    page, http, rafraichir: () => fixture.detectChanges(),
    el: <E extends HTMLElement>(nom: string) => page.querySelector<E>(`[data-test="${nom}"]`)!,
    texte: (selecteur: string) => page.querySelector(selecteur)?.textContent?.replace(/\s+/g, ' ').trim(),
    lire: (chemin: string) => {
      page.querySelector<HTMLInputElement>('[name="identifiant-cliente"]')!.value = '12345678';
      page.querySelector('form')!.dispatchEvent(new Event('submit'));
      return http.expectOne((r) => r.url === `${BASE}/${chemin}` && r.params.get('identifiant') === '12345678');
    },
  };
}

// CU-619 : la session part avec chaque appel, comme dans le dossier de la cliente.
describe('Outils de recette : documents du prêt immobilier (CU-619)', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('accepter, ou faire remplacer avec une raison obligatoire', () => {
    const { el, texte, http, lire, rafraichir } = ouvrir(DocumentsImmobilierTest);
    const lecture = lire('documents-immobilier');
    expect(lecture.request.withCredentials).toBe(true);
    lecture.flush([{ id: 7, documents: [RECU, { ...RECU, id: 4, type: 'Devis' }] }, { id: 6, documents: [] }]);
    rafraichir();
    expect(texte('[data-test="etat"]')).toBe('Reçu');
    expect(texte('main')).toContain('Aucun document déposé.');
    el('remplacer-3').click();
    rafraichir();
    expect(texte('[role="alert"]')).toBe('Choisissez une raison.');

    el<HTMLSelectElement>('raison-3').value = 'TROP_ANCIEN';
    el('remplacer-3').click();
    const decision = http.expectOne(`${BASE}/documents-immobilier/3/decision`);
    expect(decision.request.withCredentials).toBe(true);
    expect(decision.request.body).toEqual({ identifiant: '12345678', accepte: false, raison: 'TROP_ANCIEN' });
    decision.flush([{ id: 7, documents: [{ ...RECU, etat: 'A_REMPLACER', raison: 'TROP_ANCIEN' }, { ...RECU, id: 4, type: 'Devis' }] }]);
    rafraichir();
    expect(texte('[data-test="etat"]')).toBe('À remplacer : Trop ancien');
    expect(texte('[role="status"]')).toContain('Un e-mail est envoyé');
    expect(el('accepter-3')).toBeNull();

    el('accepter-4').click();
    const accord = http.expectOne(`${BASE}/documents-immobilier/4/decision`);
    expect(accord.request.body).toEqual({ identifiant: '12345678', accepte: true, raison: null });
    accord.flush({ message: 'Déjà décidé.' }, { status: 409, statusText: 'Refus' });
    rafraichir();
    expect(texte('[role="alert"]')).toBe('Déjà décidé.');
    el('accepter-4').click();
    http.expectOne(`${BASE}/documents-immobilier/4/decision`).flush([]);
    rafraichir();
    expect(texte('[role="status"]')).toBe('Devis : accepté.');
    expect(el('aucun')).not.toBeNull();
  });

  it('cliente inconnue : message du serveur', () => {
    const { texte, lire, rafraichir } = ouvrir(DocumentsImmobilierTest);
    lire('documents-immobilier').flush({ message: 'Aucune cliente.' }, { status: 404, statusText: 'Refus' });
    rafraichir();
    expect(texte('[role="alert"]')).toBe('Aucune cliente.');
  });

  it('résultat du prochain contrôle antivirus', () => {
    const { page, texte, http, lire, rafraichir } = ouvrir(AntivirusDocuments);
    const lecture = lire('antivirus');
    expect(lecture.request.withCredentials).toBe(true);
    lecture.flush({ resultat: 'AUCUN_VIRUS' });
    rafraichir();
    expect(page.querySelector<HTMLInputElement>('input:checked')!.value).toBe('AUCUN_VIRUS');
    page.querySelector('input[value="VIRUS_TROUVE"]')!.dispatchEvent(new Event('change'));
    const choix = http.expectOne({ method: 'PUT', url: `${BASE}/antivirus` });
    expect(choix.request.withCredentials).toBe(true);
    expect(choix.request.body).toEqual({ identifiant: '12345678', resultat: 'VIRUS_TROUVE' });
    choix.flush({ resultat: 'VIRUS_TROUVE' });
    rafraichir();
    expect(texte('[role="status"]')).toBe('Choix enregistré pour le prochain contrôle.');
    page.querySelector('input[value="INDISPONIBLE"]')!.dispatchEvent(new Event('change'));
    http.expectOne({ method: 'PUT', url: `${BASE}/antivirus` }).flush(null, { status: 500, statusText: 'Panne' });
    rafraichir();
    expect(texte('[role="alert"]')).toContain('indisponible');
    lire('antivirus').flush({ message: 'Aucune cliente.' }, { status: 404, statusText: 'Refus' });
    rafraichir();
    expect(texte('[role="alert"]')).toBe('Aucune cliente.');
  });
});
