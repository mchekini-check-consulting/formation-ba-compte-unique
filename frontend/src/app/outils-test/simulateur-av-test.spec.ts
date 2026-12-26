import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { SECTIONS_PER, SimulateurAvTest, VersionsSimulateurAv } from './simulateur-av-test';

const URL = '/api/backend/test/simulateur-av';
const VERSIONS: VersionsSimulateurAv = {
  fiscalite: [{
    debutValidite: '2018-01-01', tauxForfaitairePct: 12.8, tauxReduitPct: 7.5, abattementSeul: 4600, abattementCouple: 9200,
    seuilVersements: 150000, tauxPrelevementsSociauxPct: 17.2, ancienneteAns: 8,
  }],
  simulateur: [{
    debutValidite: '2026-01-01', rendementUcPrudentPct: 3, rendementUcEquilibrePct: 4, rendementUcDynamiquePct: 5, rendementUcLibrePct: 4,
    fraisFondsEurosDefautPct: 0.65, versementInitialMin: 100, versementMax: 10000000, dureeMinAns: 1, dureeMaxAns: 30,
    rendementMaxPct: 8, fraisMaxPct: 5, fraisVersementMaxPct: 5, valideConformite: false,
  }],
};

async function ouvrir() {
  TestBed.configureTestingModule({ imports: [SimulateurAvTest], providers: [provideHttpClient(), provideHttpClientTesting()] });
  const fixture = TestBed.createComponent(SimulateurAvTest);
  const http = TestBed.inject(HttpTestingController);
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  await rafraichir();
  http.expectOne(URL).flush(VERSIONS);
  await rafraichir();
  return { http, rafraichir, page: fixture.nativeElement as HTMLElement };
}

// CU-548 / CU-549 : paramètres datés du simulateur d'assurance vie sur /test/parametres ; on ajoute, on ne modifie jamais.
describe('Paramètres du simulateur d’assurance vie (/test/parametres)', () => {
  it('liste les versions ; hypothèses provisoires signalées « à valider par la conformité »', async () => {
    const { page } = await ouvrir();
    expect(page.querySelector('[data-test="parametres-fiscalite"] tbody')!.textContent).toContain('01/01/2018');
    expect(page.querySelector('[data-test="parametres-fiscalite"] tbody')!.textContent).toContain('12,8');
    expect(page.querySelector('[data-test="statut-2026-01-01"]')!.textContent).toBe('Provisoire – à valider par la conformité');
  });

  it('ajoute une version datée, pré-remplie avec la plus récente, puis recharge la liste ; refus du serveur affiché', async () => {
    const { http, rafraichir, page } = await ouvrir();
    const formulaire = page.querySelector<HTMLFormElement>('[data-test="ajout-hypotheses"]')!;
    formulaire.querySelector<HTMLInputElement>('[name="debutValidite"]')!.value = '2027-01-01';
    formulaire.querySelector<HTMLInputElement>('[name="rendementUcPrudentPct"]')!.value = '2,5';
    formulaire.querySelector<HTMLInputElement>('[name="fraisVersementMaxPct"]')!.value = '4,5';
    formulaire.querySelector<HTMLInputElement>('[name="valideConformite"]')!.checked = true;
    formulaire.dispatchEvent(new Event('submit'));

    const ajout = http.expectOne(`${URL}/hypotheses`);
    expect(ajout.request.body).toMatchObject({ debutValidite: '2027-01-01', rendementUcPrudentPct: 2.5, rendementUcEquilibrePct: 4, fraisFondsEurosDefautPct: 0.65, fraisVersementMaxPct: 4.5, valideConformite: true });
    ajout.flush({});
    http.expectOne(URL).flush(VERSIONS);
    await rafraichir();
    expect(page.querySelector('[data-test="succes-simulateur-av"]')!.textContent).toContain('Version du 01/01/2027 ajoutée');

    page.querySelector<HTMLFormElement>('[data-test="ajout-fiscalite"]')!.dispatchEvent(new Event('submit'));
    http.expectOne(`${URL}/fiscalite`).flush({ message: 'Une version commence déjà le 2018-01-01.' }, { status: 409, statusText: 'Conflict' });
    await rafraichir();
    expect(page.querySelector('[data-test="erreur-simulateur-av"]')!.textContent).toBe('Une version commence déjà le 2018-01-01.');
  });
});

// CU-555 à CU-557 : la même section affiche les paramètres datés du simulateur PER (/test/simulateur-per).
describe('Paramètres du simulateur PER (/test/parametres)', () => {
  const URL_PER = '/api/backend/test/simulateur-per';
  const PER = {
    fiscalite: [{
      debutValidite: '2026-01-01', passParAnnee: '2025=47100;2026=48060', reportParAnneePlafond: '2000=3;2026=5', tauxPlafondPct: 10, passMax: 8,
      ageLimiteDeduction: 70, tauxForfaitairePct: 12.8, tauxPrelevementsSociauxPct: 18.6, abattementRentePct: 10, fractionRenteParAge: '0=70;50=50;60=40;70=30',
    }],
    simulateur: [{
      debutValidite: '2026-01-01', rendementUcPrudentPct: 3, rendementUcEquilibrePct: 4, rendementUcDynamiquePct: 5, rendementUcLibrePct: 4,
      tauxConversionParAge: '60=3.6;62=3.8;64=4.0', ageActuelMin: 18, ageActuelMax: 75, ageDepartMin: 62, ageDepartMax: 75, ageDepartDefaut: 64,
      versementMax: 10000000, rendementMaxPct: 8, fraisMaxPct: 5, fraisVersementMaxPct: 5, valideConformite: false,
    }],
  };

  it('listes « clé=valeur » affichées et renvoyées telles quelles ; provisoire signalé', async () => {
    TestBed.configureTestingModule({ imports: [SimulateurAvTest], providers: [provideHttpClient(), provideHttpClientTesting()] });
    const fixture = TestBed.createComponent(SimulateurAvTest);
    fixture.componentRef.setInput('chemin', 'simulateur-per');
    fixture.componentRef.setInput('sections', SECTIONS_PER);
    const http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
    await fixture.whenStable();
    http.expectOne(URL_PER).flush(PER);
    fixture.detectChanges();
    await fixture.whenStable();
    const page = fixture.nativeElement as HTMLElement;

    expect(page.querySelector('[data-test="parametres-per-fiscalite"] tbody')!.textContent).toContain('2025=47100;2026=48060');
    expect(page.querySelector('[data-test="parametres-per-fiscalite"] tbody')!.textContent).toContain('18,6');
    expect(page.querySelector('[data-test="statut-2026-01-01"]')!.textContent).toBe('Provisoire – à valider par la conformité');

    const formulaire = page.querySelector<HTMLFormElement>('[data-test="ajout-fiscalite"]')!;
    formulaire.querySelector<HTMLInputElement>('[name="debutValidite"]')!.value = '2027-01-01';
    formulaire.querySelector<HTMLInputElement>('[name="passParAnnee"]')!.value = '2026=48060;2027=49000';
    formulaire.dispatchEvent(new Event('submit'));

    const ajout = http.expectOne(`${URL_PER}/fiscalite`);
    expect(ajout.request.body).toMatchObject({ debutValidite: '2027-01-01', passParAnnee: '2026=48060;2027=49000', tauxPrelevementsSociauxPct: 18.6 });
  });
});
