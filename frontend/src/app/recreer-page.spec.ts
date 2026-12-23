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
  const CONTRATS = [{ numeroContrat: 'AV-1', produit: 'AV' }, { numeroContrat: 'PER-1', produit: 'PER' }];
  const preparation = (numeroContrat: string) => ({
    numeroContrat, produit: numeroContrat.split('-')[0], mode: 'PILOTEE', profil: 'EQUILIBRE', minimum: 60,
    compte: 'FR76 **** 1234', soldeCentimes: 250_000, nonDeductible: false,
  });

  async function auChoix() {
    const o = await ouvrir('versement-libre', '/versement-libre');
    const listeContrats = async () => {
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
