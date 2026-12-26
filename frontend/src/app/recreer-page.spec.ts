import { Location } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { RouteReuseStrategy, Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of } from 'rxjs';
import { ESPACE } from './app.routes';
import { FonctionnalitesService } from './fonctionnalites/fonctionnalites';
import { RecreerPage } from './recreer-page';

/** Page réelle de l'espace (sa route, avec ses données), sans le contrôle de session. */
async function ouvrir(chemin: string, adresse: string) {
  const route = ESPACE.children!.find((r) => r.path === chemin)!;
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ ...route, canActivate: [] }]),
      { provide: RouteReuseStrategy, useClass: RecreerPage },
      { provide: FonctionnalitesService, useValue: { etats: () => of({}) } },
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  TestBed.inject(Router).setUpLocationChangeListener(); // retour du navigateur
  const harnais = await RouterTestingHarness.create(adresse);
  const http = TestBed.inject(HttpTestingController);
  const page = harnais.fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    await harnais.fixture.whenStable();
    harnais.detectChanges();
  };
  const element = <T extends HTMLElement>(test: string) => page.querySelector<T>(`[data-test="${test}"]`);
  return { harnais, http, page, rafraichir, element };
}

describe('CU-579 : « Verser », la page suit le contrat de l’adresse', () => {
  const URL = '/api/backend/versements-libres';
  const CONTRATS = [{ numeroContrat: 'AV-1', produit: 'AV', ouvertLe: '2026-12-03T10:00:00Z' }, { numeroContrat: 'PER-1', produit: 'PER', ouvertLe: '2026-12-03T10:00:00Z' }];
  const preparation = (numeroContrat: string) => ({
    numeroContrat, produit: numeroContrat.split('-')[0], mode: 'PILOTEE', profil: 'EQUILIBRE', minimum: 60,
    compte: 'FR76 **** 1234', soldeCentimes: 250_000, nonDeductible: false,
  });

  async function auChoix() {
    const o = await ouvrir('versement-libre', '/versement-libre');
    const listeContrats = async () => {
      o.http.expectOne('/api/backend/livret-a/mon-livret').flush(null, { status: 404, statusText: 'Not Found' });
      o.http.expectOne('/api/backend/gestion/contrats').flush(CONTRATS);
      await o.rafraichir();
    };
    const cliquer = async (numero: string) => {
      [...o.page.querySelectorAll<HTMLAnchorElement>('.contrats a')].find((a) => a.textContent?.includes(numero))!.click();
      await o.rafraichir();
    };
    const charger = async (numero: string) => {
      o.http.expectOne(`${URL}?contrat=${numero}`).flush(preparation(numero));
      await o.rafraichir();
    };
    const revenir = async () => {
      TestBed.inject(Location).back();
      await new Promise((r) => setTimeout(r));
      await o.rafraichir();
      await listeContrats();
    };
    await listeContrats();
    return { ...o, cliquer, charger, revenir };
  }

  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it.each([['AV-1', 'Assurance vie · AV-1'], ['PER-1', 'PER · PER-1']])('clic sur %s : son versement libre s’affiche ; retour du navigateur : choix du contrat', async (numero, titre) => {
    const { cliquer, charger, revenir, element } = await auChoix();
    await cliquer(numero);
    await charger(numero);
    expect(element('etape-montant')?.querySelector('h2')?.textContent).toBe(titre);
    expect(element('choix-contrat')).toBeNull();
    await revenir();
    expect(element('choix-contrat')).not.toBeNull();
    expect(element('etape-montant')).toBeNull();
  });

  it('autre contrat après un récapitulatif : rien n’est repris, nouvel identifiant de versement', async () => {
    const { http, cliquer, charger, revenir, element, rafraichir } = await auChoix();
    const saisir = async () => {
      const champ = element<HTMLInputElement>('montant')!;
      champ.value = '100';
      champ.dispatchEvent(new Event('input'));
      await rafraichir();
      element('continuer')!.click();
      return http.expectOne({ method: 'POST', url: URL });
    };
    await cliquer('AV-1');
    await charger('AV-1');
    const premier = await saisir();
    premier.flush({
      id: premier.request.body.id, numeroContrat: 'AV-1', produit: 'AV', mode: 'PILOTEE', montant: 100, compte: 'FR76 **** 1234', repartition: [],
      partNonCotee: 0, dateInvestissementPrevue: '2026-12-28', statut: 'A_SIGNER', codeEnvoyeLe: '2026-12-23T10:00:00+01:00', signeLe: null, dateEncaissement: null, nonDeductible: false,
    });
    await rafraichir();
    expect(element('recapitulatif')).not.toBeNull();

    await revenir();
    await cliquer('PER-1');
    await charger('PER-1');
    expect(element('recapitulatif')).toBeNull();
    expect(element('signature')).toBeNull();
    expect(element<HTMLInputElement>('montant')!.value).toBe('');
    const second = await saisir();
    expect(second.request.body.numeroContrat).toBe('PER-1');
    expect(second.request.body.id).not.toBe(premier.request.body.id);
  });

  it('réponse en retard d’un contrat quitté : jamais affichée sur l’autre', async () => {
    const { http, cliquer, charger, revenir, element, rafraichir } = await auChoix();
    await cliquer('AV-1');
    const enRetard = http.expectOne(`${URL}?contrat=AV-1`);
    await revenir();
    await cliquer('PER-1');
    await charger('PER-1');
    enRetard.flush(preparation('AV-1'));
    await rafraichir();
    expect(element('etape-montant')?.querySelector('h2')?.textContent).toBe('PER · PER-1');
  });

  it('contrat choisi illisible : « Réessayer » recharge ce contrat', async () => {
    const { http, cliquer, charger, element, rafraichir } = await auChoix();
    await cliquer('PER-1');
    http.expectOne(`${URL}?contrat=PER-1`).flush(null, { status: 503, statusText: 'Indisponible' });
    await rafraichir();
    element('reessayer')!.click();
    await charger('PER-1');
    expect(element('etape-montant')?.querySelector('h2')?.textContent).toBe('PER · PER-1');
  });

  it('un autre paramètre de l’adresse change : la saisie reste', async () => {
    const { harnais, cliquer, charger, element } = await auChoix();
    await cliquer('AV-1');
    await charger('AV-1');
    element<HTMLInputElement>('montant')!.value = '100';
    await harnais.navigateByUrl('/versement-libre?contrat=AV-1&autre=1');
    expect(element<HTMLInputElement>('montant')!.value).toBe('100');
  });
});

describe('CU-580 : mode de gestion, la page suit le produit de l’adresse', () => {
  const URL = '/api/backend/gestion';
  type Code = 'PER' | 'AV';
  const etat = (produit: Code, avecContrat = true, numeroContrat = `${produit}-1`) => ({
    produit, profilInvestisseur: 'EQUILIBRE', contratsDeTest: false, mandat: { tauxToutComprisPct: 1.5, montantMinimum: 50_000 },
    contrat: avecContrat ? {
      numeroContrat, ouvertLe: '2026-11-26T15:30:00+01:00', mode: produit === 'PER' ? 'LIBRE' : 'PILOTEE', profil: 'EQUILIBRE', changeLe: '2026-11-26T15:30:00+01:00', encours: 1000, encoursNonCote: 0,
      contraintes: { partMinNonCotePct: 4, partMinFaibleRisquePct: 0, horizonAnnees: null, grilleAValider: false }, allocation: [], allocationIndisponible: null,
      historique: [{ mode: produit === 'PER' ? 'LIBRE' : 'PILOTEE', profil: 'EQUILIBRE', horizonAnnees: null, frais: 0, changeLe: '2026-11-26T15:30:00+01:00' }], reequilibrages: [],
    } : null,
  });

  async function surProduit(produit: Code) {
    const o = await ouvrir('gestion', `/gestion?produit=${produit}`);
    /** Un seul contrat du produit : il s'ouvre directement, lu par son numéro. */
    const demande = (p: Code, avecContrat = true) => {
      o.http.expectOne(`${URL}/contrats`).flush(avecContrat ? [{ produit: p, numeroContrat: `${p}-1`, ouvertLe: '2026-11-26T15:30:00+01:00' }] : []);
      return o.http.expectOne(avecContrat ? `${URL}?contrat=${p}-1` : `${URL}?produit=${p}`);
    };
    const repondre = async (p: Code, avecContrat = true) => {
      demande(p, avecContrat).flush(etat(p, avecContrat));
      await o.rafraichir();
    };
    /** Le menu change seulement l'adresse ; les clics sur ses liens sont faits dans e2e/gestion-menu.e2e.ts. */
    const versProduit = (p: Code) => o.harnais.navigateByUrl(`/gestion?produit=${p}`);
    return { ...o, demande, repondre, versProduit };
  }

  it.each<[Code, Code, string, string]>([['PER', 'AV', 'Assurance vie', 'Pilotée'], ['AV', 'PER', 'Plan d’épargne retraite', 'Libre']])(
    '%s vers %s : textes, numéro, gestion actuelle et historique du produit demandé', async (depart, arrivee, texte, mode) => {
      const { page, repondre, versProduit, element } = await surProduit(depart);
      await repondre(depart);
      await versProduit(arrivee);
      await repondre(arrivee);
      expect(page.querySelector('.lead')?.textContent).toContain(texte);
      expect(element('actuelle')?.textContent).toContain(`${arrivee}-1`);
      expect(element('actuelle')?.textContent).toContain(mode);
      expect(element('historique')?.textContent).toContain(mode);
      expect(page.textContent).not.toContain(`${depart}-1`);
    });

  it('choix non validé et message effacés ; « Valider mon choix » ne modifie que le contrat affiché', async () => {
    const { http, page, repondre, versProduit, element, rafraichir } = await surProduit('PER');
    const choisir = async (mode: string) => {
      page.querySelector<HTMLInputElement>(`input[name="mode"][value="${mode}"]`)!.click();
      await rafraichir();
    };
    const valider = () => {
      element('valider')!.click();
      return http.expectOne({ method: 'POST', url: `${URL}/choix` });
    };
    await repondre('PER');
    await choisir('MANDAT');
    valider().flush({ message: 'Encours insuffisant' }, { status: 409, statusText: 'Conflit' });
    await rafraichir();
    expect(page.querySelector('.erreur')?.textContent).toContain('Encours insuffisant');

    await versProduit('AV');
    await repondre('AV');
    expect(page.querySelector('.erreur')).toBeNull();
    expect(page.querySelector<HTMLInputElement>('input[name="mode"]:checked')?.value).toBe('PILOTEE');
    await choisir('LIBRE');
    expect(valider().request.body.numeroContrat).toBe('AV-1');
  });

  it('réponses dans le désordre : seule celle du dernier produit demandé s’affiche', async () => {
    const { page, demande, versProduit, repondre, rafraichir, element } = await surProduit('PER');
    const per = demande('PER');
    await versProduit('AV');
    await repondre('AV');
    per.flush(etat('PER'));
    await rafraichir();
    expect(element('actuelle')?.textContent).toContain('AV-1');
    expect(page.textContent).not.toContain('PER-1');
  });

  it('CU-706 : contrat A vers contrat B du même produit : le choix non validé de A n’est pas repris, seul B est modifié', async () => {
    const { harnais, http, page, element, rafraichir } = await ouvrir('gestion', '/gestion?produit=AV&contrat=AV-1');
    http.expectOne(`${URL}?contrat=AV-1`).flush(etat('AV'));
    await rafraichir();
    page.querySelector<HTMLInputElement>('input[name="mode"][value="MANDAT"]')!.click();
    await rafraichir();

    await harnais.navigateByUrl('/gestion?produit=AV&contrat=AV-2');
    http.expectOne(`${URL}?contrat=AV-2`).flush(etat('AV', true, 'AV-2'));
    await rafraichir();
    expect(element('contrat')?.textContent).toContain('AV-2');
    expect(page.textContent).not.toContain('AV-1');
    expect(page.querySelector<HTMLInputElement>('input[name="mode"]:checked')?.value).toBe('PILOTEE');
    page.querySelector<HTMLInputElement>('input[name="mode"][value="LIBRE"]')!.click();
    await rafraichir();
    element('valider')!.click();
    expect(http.expectOne(`${URL}/choix`).request.body.numeroContrat).toBe('AV-2');
  });

  it('aucun contrat pour le produit demandé : même écran qu’en accès direct, sans le PER', async () => {
    const { page, repondre, versProduit, element } = await surProduit('PER');
    await repondre('PER');
    await versProduit('AV');
    await repondre('AV', false);
    expect(element('sans-contrat')?.textContent).toContain('Vous n’avez pas encore de contrat d’assurance vie.');
    expect(element('actuelle')).toBeNull();
    expect(page.textContent).not.toContain('PER-1');
  });
});

describe('CU-706 : suivi, arbitrage et rachat, une page neuve par contrat', () => {
  it.each(['suivi', 'arbitrage', 'rachat'])('/%s : passer de AV-1 à AV-2 relit AV-2, sans rien garder de AV-1', async (chemin) => {
    const { harnais, http, page, rafraichir } = await ouvrir(chemin, `/${chemin}?contrat=AV-1`);
    const pour = (numero: string) => http.match((r) => r.urlWithParams.includes(numero));
    expect(pour('AV-1').length).toBeGreaterThan(0);
    const ancienne = page.querySelector('.page');
    await harnais.navigateByUrl(`/${chemin}?contrat=AV-2`);
    await rafraichir();
    expect(pour('AV-2').length).toBeGreaterThan(0);
    expect(page.querySelector('.page')).not.toBe(ancienne);
  });
});
