import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of, throwError } from 'rxjs';
import { PAGES_PUBLIQUES, routes } from './app.routes';
import { ConnexionService } from './connexion';
import { PageIntrouvable } from './page-introuvable/page-introuvable';
import { connectee, espaceProtege, visiteur } from './session/garde-session';

describe('Routes', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter(routes), provideHttpClient(), provideHttpClientTesting()],
    });
  });

  it("affiche la landing page à l'accueil", async () => {
    const harness = await RouterTestingHarness.create('/');
    expect(harness.routeNativeElement?.querySelector('h1')?.textContent).toContain(
      'Tout votre argent',
    );
  });

  it.each([
    ['/mentions-legales', 'Mentions légales'],
    ['/protection-des-donnees', 'Politique de protection des données'],
    ['/accessibilite', 'Accessibilité'],
  ])('affiche la page %s', async (adresse, titre) => {
    const harness = await RouterTestingHarness.create(adresse);
    const ecran = harness.routeNativeElement!;
    expect(ecran.querySelector('h1')?.textContent).toBe(titre);
    expect(ecran.querySelector('a')?.getAttribute('href')).toBe('/');
  });

  it('CU-27 : la page Livret A est publique (visiteur sans session)', async () => {
    const route = PAGES_PUBLIQUES.find((r) => r.path === 'epargne/livret-a');
    expect(route?.canActivate).toBeUndefined();
    expect(route?.canMatch).toEqual([visiteur]);
    TestBed.overrideProvider(ConnexionService, {
      useValue: { session: () => throwError(() => new HttpErrorResponse({ status: 401, statusText: 'Unauthorized' })) },
    });
    const harness = await RouterTestingHarness.create('/epargne/livret-a');
    expect(harness.routeNativeElement?.querySelector('h1')?.textContent).toContain('Livret A');
  });

  it('Menu Livret A : connectée, la présentation du Livret A est une page de l’espace, protégée, avec son fil d’Ariane', () => {
    const espace = routes.flatMap((r) => r.children ?? []).find((r) => r.path === 'epargne/livret-a');
    expect(espace?.canActivate).toContain(espaceProtege);
    expect(espace?.data).toEqual({
      ariane: { rubrique: 'Épargne et placements', page: 'Livret A', retour: { libelle: 'Produits à souscrire', lien: '/espace', fragment: 'epargne' } },
      dansEspace: true,
    });
  });
});

// CU-170 : refus par défaut. Toute page absente de PAGES_PUBLIQUES exige une session ; une page
// ajoutée sans protection, ou rendue publique par erreur, fait échouer ce test.
const SESSION = { identifiant: 'ABC', expireDansSecondes: 600 };
describe('Routes protégées par défaut', () => {
  const publiques = new Set(PAGES_PUBLIQUES.map((route) => route.path));
  // Lot 2 : les pages de l'espace sont les enfants du gabarit unique ; chacune reste protégée.
  const pages = routes.flatMap((route) => route.children ?? [route]);
  const protegees = pages.filter((route) => !publiques.has(route.path) && route.path !== '**');

  it('chaque page non publique exige une session', () => {
    expect(protegees.map((route) => route.path)).toEqual(expect.arrayContaining(['espace', 'comptes', 'comptes/:id']));
    for (const route of protegees) {
      expect(route.canActivate, `/${route.path}`).toContain(espaceProtege);
    }
  });

  it('CU-711 : adresse inconnue : page de l’espace, protégée, pour une cliente connectée ; sinon page publique, en dernier', () => {
    const espace = routes.find((route) => route.children)!.children!;
    const inconnues = [espace.at(-1)!, routes.at(-1)!];
    expect(inconnues.map((r) => [r.path, r.component, r.redirectTo])).toEqual([['**', PageIntrouvable, undefined], ['**', PageIntrouvable, undefined]]);
    expect(inconnues[0].canMatch).toEqual([connectee]);
    expect(inconnues[0].canActivate).toContain(espaceProtege);
    expect(inconnues[1].canActivate).toBeUndefined();
  });

  it('CU-711 : cliente connectée sur une adresse inconnue : dans l’espace, avec son menu, sans l’adresse tapée', async () => {
    TestBed.configureTestingModule({
      providers: [provideRouter(routes), provideHttpClient(), provideHttpClientTesting(),
        { provide: ConnexionService, useValue: { session: () => of(SESSION), activite: () => of(SESSION) } }],
    });
    const harness = await RouterTestingHarness.create('/une-adresse-inconnue?x=1');
    const page = harness.fixture.nativeElement as HTMLElement;
    expect(page.querySelector('h1')?.textContent).toBe("Cette page n'existe pas");
    expect(page.querySelector('aside nav')).not.toBeNull();
    expect(page.querySelector('[data-test="page-introuvable"] a')?.getAttribute('href')).toBe('/espace');
    expect(page.textContent).not.toContain('une-adresse-inconnue');
    expect(TestBed.inject(Router).url).toBe('/une-adresse-inconnue?x=1');
  });

  it('le gabarit des pages de l’espace exige lui aussi une session', () => {
    expect(routes.find((route) => route.children)?.canActivate).toContain(espaceProtege);
  });

  it("la page /items n'existe plus", () => {
    expect(pages.some((route) => route.path?.startsWith('items'))).toBe(false);
  });

  describe('sans session', () => {
    beforeEach(() => {
      TestBed.configureTestingModule({
        providers: [
          provideRouter(routes),
          provideHttpClient(),
          provideHttpClientTesting(),
          {
            provide: ConnexionService,
            useValue: {
              session: () => throwError(() => new HttpErrorResponse({ status: 401, statusText: 'Unauthorized' })),
            },
          },
        ],
      });
    });

    it.each(['/items', '/une-adresse-inconnue', '/comptes/5/inconnue'])(
      'CU-711 : %s affiche « Cette page n’existe pas », publique, sans l’adresse tapée',
      async (adresse) => {
        const harness = await RouterTestingHarness.create(adresse);
        const page = harness.fixture.nativeElement as HTMLElement;
        expect(page.querySelector('h1')?.textContent).toBe("Cette page n'existe pas");
        expect(page.querySelector('a')?.getAttribute('href')).toBe('/');
        expect(page.querySelector('aside')).toBeNull();
        expect(page.textContent).not.toContain(adresse.split('/').pop());
      },
    );

    it.each(['/espace', '/comptes', '/comptes/5'])(
      '%s renvoie vers la connexion',
      async (adresse) => {
        const harness = await RouterTestingHarness.create();
        await harness.navigateByUrl(adresse);
        // CU-27 : la page demandée est transmise à la connexion (paramètre « suite »).
        expect(TestBed.inject(Router).url.split('?')[0]).toBe('/connexion');
      },
    );
  });
});
