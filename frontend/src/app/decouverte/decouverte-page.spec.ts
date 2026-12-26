import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { EtatDecouverte, EtatDocument } from './decouverte';
import { DecouvertePage } from './decouverte-page';

const URL = '/api/backend/decouverte';

function doc(code: EtatDocument['code'], ouvert = false, lu = false): EtatDocument {
  return { code, titre: `Titre ${code}`, version: `${code}-V1`, contenu: `Contenu ${code}`, ouvert, lu, luLe: lu ? '2026-12-18T23:30:00Z' : null };
}

function etat(dic: EtatDocument, fiche: EtatDocument, produit: 'PER' | 'AV' = 'PER'): EtatDecouverte {
  return { produit, documents: [dic, fiche], peutContinuer: dic.lu && fiche.lu };
}

async function ouvrirPage(reponse: EtatDecouverte, produit = 'PER', souscription: object | null = null) {
  TestBed.configureTestingModule({
    imports: [DecouvertePage],
    providers: [
      provideRouter([]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap({ produit }) } } },
    ],
  });
  const fixture = TestBed.createComponent(DecouvertePage);
  const http = TestBed.inject(HttpTestingController);
  // Sans réponse de la souscription, les documents restent affichés.
  http.expectOne(`/api/backend/souscriptions/${produit.toLowerCase()}`).flush(souscription, souscription ? undefined : { status: 503, statusText: 'Indisponible' });
  const demande = http.expectOne((r) => r.url === URL);
  expect(demande.request.params.get('produit')).toBe(produit);
  expect(demande.request.withCredentials).toBe(true);
  demande.flush(reponse);
  fixture.detectChanges();
  await fixture.whenStable();
  return { fixture, http, page: fixture.nativeElement as HTMLElement };
}

const element = <T extends HTMLElement>(page: HTMLElement, code: string, test: string) =>
  page.querySelector<T>(`[data-test="document-${code}"] [data-test="${test}"]`);

describe('DecouvertePage (CU-311, CU-331)', () => {
  it('présente le PER, ses règles de blocage et de fiscalité, et ses deux documents', async () => {
    const { page } = await ouvrirPage(etat(doc('DIC'), doc('FICHE_PRODUIT')));
    expect(page.querySelector('h1')?.textContent).toContain('Découvrir le PER');
    expect(page.textContent).toContain('Blocage jusqu’à la retraite');
    expect(page.textContent).toContain('Fiscalité');
    expect(page.querySelector('[data-test="document-DIC"] h3')?.textContent).toBe('Titre DIC');
    expect(page.querySelector('[data-test="document-FICHE_PRODUIT"] h3')?.textContent).toBe('Titre FICHE_PRODUIT');
  });

  it('présente l’assurance vie et ses règles de rachat', async () => {
    const { page } = await ouvrirPage(etat(doc('DIC'), doc('FICHE_PRODUIT'), 'AV'), 'AV');
    expect(page.querySelector('h1')?.textContent).toContain('Découvrir l’assurance vie');
    expect(page.textContent).toContain('Rachat');
  });

  it('PO 28/11 : renvoyée par la souscription faute de documents lus, la cliente voit le message du serveur', async () => {
    history.replaceState({ refus: "Vous devez ouvrir et lire les documents d'information avant de souscrire." }, '');
    const { page } = await ouvrirPage(etat(doc('DIC'), doc('FICHE_PRODUIT')));
    expect(page.querySelector('[role="alert"]')?.textContent).toContain("Vous devez ouvrir et lire les documents d'information avant de souscrire.");
    history.replaceState(null, '');
  });

  it('la case d’un document pas encore ouvert reste désactivée, comme « Continuer »', async () => {
    const { page } = await ouvrirPage(etat(doc('DIC'), doc('FICHE_PRODUIT')));
    expect(element<HTMLInputElement>(page, 'DIC', 'case')!.disabled).toBe(true);
    expect(page.querySelector<HTMLButtonElement>('[data-test="continuer"]')!.disabled).toBe(true);
  });

  it('ouvrir un document enregistre l’ouverture, affiche son contenu et active sa case', async () => {
    const { fixture, http, page } = await ouvrirPage(etat(doc('DIC'), doc('FICHE_PRODUIT')));
    element<HTMLButtonElement>(page, 'DIC', 'ouvrir')!.click();
    const envoi = http.expectOne(`${URL}/ouvertures`);
    expect(envoi.request.body).toEqual({ produit: 'PER', document: 'DIC' });
    envoi.flush(etat(doc('DIC', true), doc('FICHE_PRODUIT')));
    fixture.detectChanges();

    expect(element(page, 'DIC', 'contenu')?.textContent).toBe('Contenu DIC');
    expect(element<HTMLInputElement>(page, 'DIC', 'case')!.disabled).toBe(false);
    expect(element<HTMLInputElement>(page, 'FICHE_PRODUIT', 'case')!.disabled).toBe(true);
  });

  it('« Continuer » reste désactivé avec une seule case cochée', async () => {
    const { fixture, http, page } = await ouvrirPage(etat(doc('DIC', true), doc('FICHE_PRODUIT', true)));
    element<HTMLInputElement>(page, 'DIC', 'case')!.click();
    const envoi = http.expectOne(`${URL}/lectures`);
    expect(envoi.request.body).toEqual({ produit: 'PER', document: 'DIC' });
    envoi.flush(etat(doc('DIC', true, true), doc('FICHE_PRODUIT', true)));
    fixture.detectChanges();

    // CU-711 : date de la case cochée, à l'heure de Paris, reliée à la case ; rien sous une case non cochée.
    expect(element(page, 'DIC', 'lu-le')?.textContent).toBe('Lu le 19/12/2026');
    expect(element(page, 'DIC', 'case')?.getAttribute('aria-describedby')).toBe(element(page, 'DIC', 'lu-le')?.id);
    expect(element(page, 'FICHE_PRODUIT', 'lu-le')).toBeNull();
    expect(element<HTMLInputElement>(page, 'FICHE_PRODUIT', 'case')!.checked).toBe(false);

    expect(page.querySelector<HTMLButtonElement>('[data-test="continuer"]')!.disabled).toBe(true);
  });

  it('PER, les deux documents ouverts et cochés : « Continuer » mène à la souscription (CU-312)', async () => {
    const { page } = await ouvrirPage(etat(doc('DIC', true, true), doc('FICHE_PRODUIT', true, true)));
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const continuer = page.querySelector<HTMLButtonElement>('[data-test="continuer"]')!;
    expect(continuer.disabled).toBe(false);
    continuer.click();
    expect(navigate).toHaveBeenCalledWith(['/souscrire'], { queryParams: { produit: 'PER' } });
  });

  it('assurance vie : « Continuer » mène à la souscription de l’assurance vie (CU-330)', async () => {
    const { page } = await ouvrirPage(etat(doc('DIC', true, true), doc('FICHE_PRODUIT', true, true), 'AV'), 'AV');
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    page.querySelector<HTMLButtonElement>('[data-test="continuer"]')!.click();
    expect(navigate).toHaveBeenCalledWith(['/souscrire'], { queryParams: { produit: 'AV' } });
  });

  it('une case refusée par le backend redevient décochée, avec un message', async () => {
    const { fixture, http, page } = await ouvrirPage(etat(doc('DIC', true), doc('FICHE_PRODUIT')));
    const caseDic = element<HTMLInputElement>(page, 'DIC', 'case')!;
    caseDic.click();
    http.expectOne(`${URL}/lectures`).flush({ message: 'refus' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();

    expect(caseDic.checked).toBe(false);
    expect(page.querySelector('[role="alert"]')?.textContent).toContain('n’a pas pu être enregistrée');
  });

  it('documents indisponibles : message, sans bouton « Continuer »', async () => {
    TestBed.configureTestingModule({
      imports: [DecouvertePage],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap({}) } } },
      ],
    });
    const fixture = TestBed.createComponent(DecouvertePage);
    TestBed.inject(HttpTestingController).expectOne('/api/backend/souscriptions/av').flush({ etape: 'VERSEMENT', produit: 'AV', profil: 'VALIDE', beneficiaires: [], contrats: [] });
    TestBed.inject(HttpTestingController)
      .expectOne((r) => r.url === URL)
      .flush(null, { status: 503, statusText: 'Unavailable' });
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;
    expect(page.querySelector('[role="alert"]')?.textContent).toContain('momentanément indisponibles');
    expect(page.querySelector('[data-test="continuer"]')).toBeNull();
  });
});

// CU-548 (BA, 17/12/2026) : lien « Simuler » de Découvrir l'assurance vie vers le simulateur (« Bientôt » s'il n'est pas livré).
describe('DecouvertePage : lien « Simuler » (CU-548)', () => {
  it('assurance vie et PER : « Simuler » ouvre le simulateur du produit quand il est livré', async () => {
    const { fixture, http, page } = await ouvrirPage(etat(doc('DIC'), doc('FICHE_PRODUIT'), 'AV'), 'AV');
    http.match('/api/backend/fonctionnalites').forEach((r) => r.flush({ 'simulateur-av': true }));
    fixture.detectChanges();
    await fixture.whenStable();
    expect(page.querySelector('[data-test="simuler"] a')?.getAttribute('href')).toBe('/simulateur-assurance-vie');
    TestBed.resetTestingModule();

    const per = await ouvrirPage(etat(doc('DIC'), doc('FICHE_PRODUIT')));
    per.http.match('/api/backend/fonctionnalites').forEach((r) => r.flush({ 'simulateur-per': true }));
    per.fixture.detectChanges();
    await per.fixture.whenStable();
    // CU-555 : lien « Simuler » de Découvrir le PER.
    expect(per.page.querySelector('[data-test="simuler"] a')?.getAttribute('href')).toBe('/simulateur-per');
  });

  it('simulateur pas encore livré : « Simuler » reste « Bientôt »', async () => {
    const { fixture, http, page } = await ouvrirPage(etat(doc('DIC'), doc('FICHE_PRODUIT'), 'AV'), 'AV');
    http.match('/api/backend/fonctionnalites').forEach((r) => r.flush({}));
    fixture.detectChanges();
    await fixture.whenStable();
    expect(page.querySelector('[data-test="simuler"] [data-etat="bientot"]')).not.toBeNull();
  });
});

// CU-705 : choix avant les documents quand la cliente a déjà un contrat ; documents d'un contrat signé en lecture seule.
describe('DecouvertePage : cliente qui a déjà un contrat (CU-705)', () => {
  const SOUSCRIPTION = { produit: 'AV', profil: 'VALIDE', etape: 'VERSEMENT', montant: null, beneficiaires: [], documentsLus: false, souscriptionId: null,
    contrats: [{ produit: 'AV', numeroContrat: 'AV-1', ouvertLe: '2026-11-27T22:30:00Z', mode: 'PILOTEE', profil: 'EQUILIBRE' }] };
  const EN_COURS = { ...SOUSCRIPTION, etape: 'SIGNATURE', montant: 500, documentsLus: true, souscriptionId: 7, commenceeLe: '2026-12-20T09:00:00Z' };

  function creer(parametres: Record<string, string>) {
    TestBed.configureTestingModule({
      imports: [DecouvertePage],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(),
        { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap(parametres) } } }],
    });
    const fixture = TestBed.createComponent(DecouvertePage);
    const http = TestBed.inject(HttpTestingController);
    return { fixture, http, page: fixture.nativeElement as HTMLElement };
  }

  it('le choix vient avant les documents ; « Ouvrir un nouveau contrat » les affiche, à relire', () => {
    const { fixture, http, page } = creer({ produit: 'AV' });
    http.expectOne('/api/backend/souscriptions/av').flush(SOUSCRIPTION);
    fixture.detectChanges();
    expect(page.querySelector('h1')?.textContent).toBe('Vous avez déjà une assurance vie');
    http.expectNone((r) => r.url === URL);
    page.querySelector<HTMLButtonElement>('[data-test="nouveau"]')!.click();
    http.expectOne((r) => r.url === URL).flush(etat(doc('DIC'), doc('FICHE_PRODUIT'), 'AV'));
    fixture.detectChanges();
    expect(element<HTMLInputElement>(page, 'DIC', 'case')!.checked).toBe(false);
  });

  it('souscription non signée : reprise sans relire les documents ; abandonnée, message et choix', () => {
    const { fixture, http, page } = creer({ produit: 'AV' });
    http.expectOne('/api/backend/souscriptions/av').flush(EN_COURS);
    fixture.detectChanges();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    page.querySelector<HTMLButtonElement>('[data-test="reprendre"]')!.click();
    expect(navigate).toHaveBeenCalledWith(['/souscrire'], { queryParams: { produit: 'AV' } });

    page.querySelector<HTMLButtonElement>('[data-test="abandonner"]')!.click();
    fixture.detectChanges();
    page.querySelector<HTMLButtonElement>('[data-test="oui-abandonner"]')!.click();
    http.expectOne('/api/backend/souscriptions/av/abandon').flush(SOUSCRIPTION);
    fixture.detectChanges();
    expect(page.querySelector('[role="status"]')?.textContent).toContain('Votre souscription est abandonnée');
    expect(document.activeElement).toBe(page.querySelector('[role="status"]'));
    expect(page.querySelector('[data-test="nouveau"]')).not.toBeNull();
  });

  it('depuis la confirmation (lecture) : contenu affiché, ni ouverture ni case ni « Continuer », hors tunnel', () => {
    const { fixture, http, page } = creer({ produit: 'AV', lecture: '1' });
    http.expectNone('/api/backend/souscriptions/av');
    http.expectOne((r) => r.url === URL).flush(etat(doc('DIC'), doc('FICHE_PRODUIT'), 'AV'));
    fixture.detectChanges();
    expect(element(page, 'DIC', 'contenu')?.textContent).toBe('Contenu DIC');
    expect(page.querySelector('[data-test="case"], [data-test="ouvrir"], [data-test="continuer"], [data-test="etape"]')).toBeNull();
  });
});
