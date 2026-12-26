import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, convertToParamMap } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { BehaviorSubject, Observable, of, throwError } from 'rxjs';
import { vi } from 'vitest';
import { FonctionnalitesService } from '../fonctionnalites/fonctionnalites';
import { ProfilService } from '../profil/profil';
import { sessionFermee } from '../session/session-fermee';
import { SuiviSession } from '../session/suivi-session';
import { Ariane, GabaritEspace, MENU, depuisListe } from './gabarit-espace';

@Component({ template: '<p class="contenu">Contenu</p>' })
class PageTest {}

const VIREMENT: Ariane = { rubrique: 'Virements et bénéficiaires', page: 'Faire un virement', retour: { libelle: 'Accueil', lien: '/espace' } };
const SOUSCRIRE: Ariane = {
  rubrique: 'Épargne et placements',
  parent: { libelle: 'Découvrir le produit', lien: '/decouvrir' },
  page: 'Souscrire',
  retour: { libelle: 'Découvrir le produit', lien: '/decouvrir' },
  garderProduit: true,
};

const LIVRET_A: Ariane = { rubrique: 'Épargne et placements', page: 'Livret A', retour: { libelle: 'Produits à souscrire', lien: '/espace', fragment: 'epargne' } };

// Lot 2 (PO, 27/11/2026) : gabarit unique des pages connectées (en-tête, menu unique, fil d'Ariane, retour).
describe('GabaritEspace', () => {
  const suivi = {
    ouvrir: vi.fn<() => Observable<{ identifiant: string; expireDansSecondes: number }>>(),
    arreter: vi.fn(),
    deconnecter: vi.fn(),
    restant: vi.fn(() => 600) as unknown as () => number | null,
  };
  const profils = { lire: vi.fn() };
  let etats: BehaviorSubject<Record<string, boolean>>;

  beforeEach(() => {
    suivi.ouvrir.mockReset().mockReturnValue(of({ identifiant: 'ABC', expireDansSecondes: 600 }));
    suivi.arreter.mockReset();
    suivi.deconnecter.mockReset();
    etats = new BehaviorSubject<Record<string, boolean>>({});
    profils.lire.mockReset().mockReturnValue(of({ statut: 'VALIDE', profil: null, prenom: 'Marie' }));
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          {
            path: '',
            component: GabaritEspace,
            children: [
              { path: 'espace', component: PageTest },
              { path: 'versement', component: PageTest, data: { ariane: VIREMENT } },
              { path: 'souscrire', component: PageTest, data: { ariane: SOUSCRIRE } },
              { path: 'epargne/livret-a', component: PageTest, data: { ariane: LIVRET_A } },
              { path: 'livret-a', component: PageTest },
              { path: 'mon-livret-a', component: PageTest },
            ],
          },
        ]),
        { provide: SuiviSession, useValue: suivi },
        { provide: ProfilService, useValue: profils },
        { provide: FonctionnalitesService, useValue: { etats: () => etats } },
      ],
    });
  });

  async function ouvrir(adresse: string) {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(adresse);
    harness.detectChanges();
    return { harness, page: harness.routeNativeElement!.ownerDocument.querySelector('app-gabarit-espace') as HTMLElement };
  }

  it('en-tête : « Bonjour + prénom » (D8), minuterie, Messages et Me déconnecter ; la page dans le gabarit', async () => {
    const { page } = await ouvrir('/versement');
    expect(page.querySelector('.hello')?.textContent?.replace(/\s+/g, ' ').trim()).toBe('Bonjour Marie');
    expect(page.querySelector('.minuteur')?.textContent).toContain('10:00');
    expect(page.querySelector('.top')?.textContent).toContain('Messages');
    expect(page.querySelector('.contenu')).not.toBeNull();
    page.querySelector<HTMLButtonElement>('.deconnexion')!.click();
    expect(suivi.deconnecter).toHaveBeenCalled();
  });

  it('sans prénom en base : l’identifiant reste affiché (D8)', async () => {
    profils.lire.mockReturnValue(of({ statut: 'VALIDE', profil: null, prenom: null }));
    const { page } = await ouvrir('/versement');
    expect(page.querySelector('.hello')?.textContent?.replace(/\s+/g, ' ').trim()).toBe('Bonjour, identifiant ABC');
  });

  it('sans session : rien de l’espace n’est affiché (CU-18)', async () => {
    suivi.ouvrir.mockReturnValue(throwError(() => new Error('401')));
    const { page } = await ouvrir('/versement');
    expect(page.querySelector('.contenu')).toBeNull();
    expect(page.querySelector('.hello')?.textContent?.trim()).toBe('');
  });

  it('menu unique : les 8 rubriques du PO, toutes les entrées des deux anciens menus, la page courante marquée', async () => {
    expect(MENU.map((r) => r.titre)).toEqual([
      'Accueil', 'Mes comptes et contrats', 'Virements et bénéficiaires', 'Épargne et placements', 'Crédits', 'Simulateurs', 'Documents', 'Mon profil et sécurité',
    ]);
    const { page } = await ouvrir('/versement');
    const liens = [...page.querySelectorAll<HTMLAnchorElement>('aside nav a')].map((a) => a.getAttribute('href'));
    for (const attendu of ['/espace', '/espace#compte', '/comptes', '/espace#epargne', '/espace#credits', '/espace#patrimoine', '/espace#optimisation',
      '/espace#simulateurs', '/espace#documents', '/espace#infos', '/espace#bientot', '/versement', '/beneficiaires', '/profil',
      '/epargne/livret-a', '/supports', '/gestion?produit=PER', '/gestion?produit=AV']) {
      expect(liens, attendu).toContain(attendu);
    }
    const actifs = page.querySelectorAll('aside a[aria-current="page"]');
    expect(actifs).toHaveLength(1);
    expect(actifs[0].textContent).toContain('Faire un virement');
  });

  it('fil d’Ariane et retour ; le produit est gardé par le retour de « Souscrire »', async () => {
    const { page } = await ouvrir('/souscrire?produit=AV');
    expect([...page.querySelectorAll('.ariane li')].map((li) => li.textContent?.trim())).toEqual(['Accueil', 'Épargne et placements', 'Découvrir le produit', 'Souscrire']);
    expect(page.querySelector('.ariane [aria-current="page"]')?.textContent).toBe('Souscrire');
    expect(page.querySelector('.retour')?.getAttribute('href')).toBe('/decouvrir?produit=AV');
  });

  it('accueil : ni fil d’Ariane ni retour ; changer de page signale une action (CU-17) ; « Aller au contenu »', async () => {
    const { harness, page } = await ouvrir('/espace');
    expect(page.querySelector('.ariane')).toBeNull();
    expect(suivi.ouvrir).toHaveBeenCalledTimes(1);
    await harness.navigateByUrl('/versement');
    expect(suivi.ouvrir).toHaveBeenCalledTimes(2);
    expect(TestBed.inject(Router).url).toBe('/versement');
    const evitement = page.querySelector<HTMLAnchorElement>('.evitement')!;
    evitement.click();
    expect(document.activeElement?.id).toBe('contenu');
  });

  it('lot 3 : « Messages » est un bouton « Bientôt » ; « Outils de test » n’apparaît que si son interrupteur est activé', async () => {
    const { page } = await ouvrir('/espace');
    const messages = page.querySelector<HTMLButtonElement>('.top [data-fonctionnalite="messagerie"]')!;
    expect(messages.getAttribute('aria-disabled')).toBe('true');
    messages.click();
    expect(page.querySelector('.toast')).toBeNull();
    expect(page.querySelector('[data-test="outils-test"]')).toBeNull();
  });

  // Menu Livret A (PO, 16/12/2026).
  it('Menu Livret A : l’entrée « Livret A » remplace « Ouvrir mon Livret A » et mène à la présentation', async () => {
    const { page } = await ouvrir('/versement');
    const liens = [...page.querySelectorAll<HTMLAnchorElement>('aside nav a')];
    expect(liens.some((a) => a.textContent?.includes('Ouvrir mon Livret A'))).toBe(false);
    const livret = liens.filter((a) => a.textContent?.trim() === 'Livret A');
    expect(livret).toHaveLength(1);
    expect(livret[0].getAttribute('href')).toBe('/epargne/livret-a');
    expect(livret[0].classList.contains('actif')).toBe(false);
  });

  it.each(['/epargne/livret-a', '/livret-a?depuis=espace', '/mon-livret-a'])('Menu Livret A : l’entrée « Livret A » est active sur %s', async (adresse) => {
    const { page } = await ouvrir(adresse);
    const actifs = [...page.querySelectorAll('aside nav a.actif')].map((a) => a.textContent?.trim());
    expect(actifs).toEqual(['Livret A']);
    const courant = page.querySelector('aside a[aria-current="page"]');
    expect(courant?.textContent?.trim() ?? null).toBe(adresse === '/epargne/livret-a' ? 'Livret A' : null);
  });

  it('Menu Livret A : fil d’Ariane « Accueil › Épargne et placements › Livret A »', async () => {
    const { page } = await ouvrir('/epargne/livret-a');
    expect([...page.querySelectorAll('.ariane li')].map((li) => li.textContent?.trim())).toEqual(['Accueil', 'Épargne et placements', 'Livret A']);
  });

  it('« Outils de test » apparaît quand son interrupteur est activé (dev et qualif)', async () => {
    etats.next({ 'outils-test': true });
    const { page } = await ouvrir('/espace');
    expect(page.querySelector('[data-test="outils-test"]')?.getAttribute('href')).toBe('/test');
  });

  it('CU-354 : « Mon patrimoine » mène à /patrimoine si son interrupteur est activé, à la rubrique de l’accueil sinon', async () => {
    const lien = (page: HTMLElement) =>
      [...page.querySelectorAll<HTMLAnchorElement>('aside nav a')].find((a) => a.textContent?.includes('Mon patrimoine'))?.getAttribute('href');
    const { harness, page } = await ouvrir('/espace');
    expect(lien(page)).toBe('/espace#patrimoine');

    etats.next({ patrimoine: true });
    harness.detectChanges();
    expect(lien(page)).toBe('/patrimoine');
  });

  it('CU-359 règle 2 : page ouverte depuis Mon patrimoine → « ← Retour » et fil d’Ariane ramènent au produit dans /patrimoine', async () => {
    const { page: versement } = await ouvrir('/versement?patrimoine=produit-COMPTE_COURANT-42');
    expect(versement.querySelector('a.retour')?.getAttribute('href')).toBe('/patrimoine#produit-COMPTE_COURANT-42');
    expect([...versement.querySelectorAll('.ariane li')].map((li) => li.textContent?.trim())).toEqual([
      'Accueil', 'Virements et bénéficiaires', 'Mon patrimoine', 'Faire un virement',
    ]);
  });

  it('CU-359 : sans paramètre « patrimoine », le retour de la page est inchangé', () => {
    expect(depuisListe(VIREMENT, convertToParamMap({}))).toBe(VIREMENT);
    expect(depuisListe(null, convertToParamMap({ patrimoine: 'produit-PER-1' }))).toBeNull();
  });

  it('CU-709 : page ouverte depuis Mes comptes → « ← Retour » et fil d’Ariane ramènent à la carte dans /comptes', async () => {
    const { page: versement } = await ouvrir('/versement?comptes=produit-LIVRET_A-LA-1');
    expect(versement.querySelector('a.retour')?.getAttribute('href')).toBe('/comptes#produit-LIVRET_A-LA-1');
    expect([...versement.querySelectorAll('.ariane li')].map((li) => li.textContent?.trim())).toEqual([
      'Accueil', 'Virements et bénéficiaires', 'Mes comptes', 'Faire un virement',
    ]);
  });
});

// Défaut vu sur dev (24/12/2026) : le gabarit détruit suivait encore les navigations et renvoyait vers la connexion.
describe('GabaritEspace, après « Me déconnecter »', () => {
  it('une navigation vers l’accueil ne signale plus d’activité et l’accueil reste affiché', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: '', pathMatch: 'full', component: PageTest },
          { path: 'connexion', component: PageTest },
          { path: '', component: GabaritEspace, children: [{ path: 'espace', component: PageTest }] },
        ]),
        provideHttpClient(withInterceptors([sessionFermee])),
        provideHttpClientTesting(),
        { provide: ProfilService, useValue: { lire: () => of({ prenom: 'Marie' }) } },
        { provide: FonctionnalitesService, useValue: { etats: () => of({}) } },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const router = TestBed.inject(Router);
    const activite = '/api/backend/connexion/session/activite';
    const refuser = () => http.match(activite).map((a) => a.flush('', { status: 401, statusText: 'Unauthorized' })).length;
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/espace');
    http.expectOne(activite).flush({ identifiant: 'ABC', expireDansSecondes: 600 });
    TestBed.inject(SuiviSession).deconnecter();
    http.expectOne('/api/backend/connexion/deconnexion').flush(null);
    await vi.waitFor(() => expect(router.url).toBe('/connexion'));
    refuser();
    await harness.fixture.whenStable();
    await harness.navigateByUrl('/');
    expect(refuser()).toBe(0);
    await harness.fixture.whenStable();
    expect(router.url).toBe('/');
  });
});
