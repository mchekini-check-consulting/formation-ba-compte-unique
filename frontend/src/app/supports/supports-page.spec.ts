import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { ParametresPublics, SupportEligible, SupportsDisponibles } from './supports';
import { SupportsPage } from './supports-page';
import { of } from 'rxjs';
import { FonctionnalitesService } from '../fonctionnalites/fonctionnalites';

const URL = '/api/backend/catalogue/supports';
const PARAMETRES = '/api/backend/catalogue/parametres-publics';
const VIDE = { tauxBrutVisePct: null, dateMiseAJour: null, fraisGestionPct: null, tauxServiPct: null };
const PARAMS: ParametresPublics = {
  fraisUcPct: { PER: 0.5, AV: 0.65 },
  fondsEurosAv: { ...VIDE, tauxBrutVisePct: 2.9, dateMiseAJour: '2026-01-01' },
  fondsEurosPer: { ...VIDE, tauxBrutVisePct: 2.9, dateMiseAJour: '2026-01-01', fraisGestionPct: 0.65 },
  famillesCategories: {},
  mentions: {
    'taux-non-garanti': 'Taux non garanti.',
    'capital-garanti-fonds-euros': 'Le capital net investi sur le fonds en euros est garanti par l’assureur.',
    'perte-capital-uc': 'Les unités de compte présentent un risque de perte en capital.',
  },
};

function support(nom: string, categorie: string, niveauRisque: number, autres: Partial<SupportEligible> = {}): SupportEligible {
  return {
    codeIsin: `QZ${nom.length}${niveauRisque}`,
    nom,
    categorie,
    niveauRisque,
    fraisSupportPct: 0.8,
    valeurLiquidative: 102.35,
    dateVl: '2026-11-20',
    nonCote: false,
    label: null,
    periodiciteVl: null,
    ...autres,
  };
}

const SCPI = support('SCPI Bureaux Europe', 'SCPI', 3, {
  fraisSupportPct: 1.6,
  valeurLiquidative: 773.32,
  dateVl: '2026-11-01',
  nonCote: true,
});
const MONETAIRE = support('Monétaire Euro', 'Monétaire euro', 1, { label: 'ISR' });
const ACTIONS = support('Actions Europe', 'Actions Europe', 3);

function reponse(supports: SupportEligible[], autres: Partial<SupportsDisponibles> = {}): SupportsDisponibles {
  return {
    produit: 'AV',
    profilValide: true,
    profilInvestisseur: 'PRUDENT',
    fraisContratPct: 0.65,
    supports,
    message: null,
    ...autres,
  };
}

function creer(produit: string | null = null, autres: Record<string, string> = {}) {
  TestBed.configureTestingModule({
    imports: [SupportsPage],
    providers: [
      provideRouter([]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: FonctionnalitesService, useValue: { etats: () => of({}) } },
      { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap({ ...(produit ? { produit } : {}), ...autres }) } } },
    ],
  });
  return TestBed.createComponent(SupportsPage);
}

async function pagePrete(donnees: SupportsDisponibles, produit: string | null = null, parametres = PARAMS) {
  const fixture = creer(produit);
  const http = TestBed.inject(HttpTestingController);
  http.expectOne(PARAMETRES).flush(parametres);
  const requete = http.expectOne(`${URL}?produit=${donnees.produit}`);
  // CU-417 : sans le cookie de session, le backend répond 401 et l'application revient sur l'espace.
  expect(requete.request.withCredentials).toBe(true);
  requete.flush(donnees);
  await fixture.whenStable();
  return { fixture, http, page: fixture.nativeElement as HTMLElement };
}

function cartes(page: HTMLElement): HTMLElement[] {
  return Array.from(page.querySelectorAll<HTMLElement>('[data-test="support"]'));
}

function choisir(page: HTMLElement, id: string, valeur: string) {
  const champ = page.querySelector<HTMLSelectElement>(`#${id}`)!;
  champ.value = valeur;
  champ.dispatchEvent(new Event('change'));
}

describe('SupportsPage (CU-412)', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('affiche les supports dans l’ordre du service, avec leurs caractéristiques et les frais séparés', async () => {
    const { page } = await pagePrete(reponse([MONETAIRE, SCPI]));

    expect(cartes(page).length).toBe(2);
    const scpi = cartes(page)[1].textContent!;
    expect(scpi).toContain('SCPI Bureaux Europe');
    expect(scpi).toContain('SCPI');
    expect(scpi).toContain('Risque 3/7');
    expect(scpi).toContain('Non coté');
    expect(scpi).toContain('773,32 €');
    expect(scpi).toContain('01/11/2026');
    expect(page.querySelector('[data-test="frais-contrat"]')!.textContent).toContain('0,65 % par an');
    expect(cartes(page)[1].querySelector('[data-test="frais-support"]')!.textContent).toContain('1,60 % par an');
    expect(cartes(page)[0].textContent).toContain('ISR');
    expect(cartes(page)[0].textContent).not.toContain('Non coté');
  });

  it('affiche toujours le fonds en euros', async () => {
    const { page } = await pagePrete(reponse([SCPI]));
    expect(page.querySelector('[data-test="fonds-euros"]')!.textContent).toContain('Fonds en euros');
  });

  it('Critère 10 : filtre sur la catégorie « SCPI » : seuls les supports de cette catégorie sont affichés', async () => {
    const { fixture, page } = await pagePrete(reponse([MONETAIRE, SCPI, ACTIONS]));

    choisir(page, 'categorie', 'SCPI');
    await fixture.whenStable();

    expect(cartes(page).map((c) => c.querySelector('[data-test="nom"]')!.textContent)).toEqual(['SCPI Bureaux Europe']);
    choisir(page, 'categorie', '');
    choisir(page, 'risque', '1');
    await fixture.whenStable();
    expect(cartes(page).map((c) => c.querySelector('[data-test="nom"]')!.textContent)).toEqual(['Monétaire Euro']);
    choisir(page, 'categorie', 'SCPI');
    await fixture.whenStable();
    expect(page.textContent).toContain('Aucun support ne correspond à ces filtres.');
  });

  it('propose les catégories présentes, sans doublon, triées', async () => {
    const { page } = await pagePrete(reponse([SCPI, MONETAIRE, support('SCPI 2', 'SCPI', 2)]));
    const options = Array.from(page.querySelectorAll('#categorie option')).map((o) => o.textContent!.trim());
    expect(options).toEqual(['Toutes', 'Monétaire euro', 'SCPI']);
  });

  it('Critère 9 : profil à revalider : aucune UC, message avec le lien vers le questionnaire, fonds en euros affiché', async () => {
    const { page } = await pagePrete(
      reponse([], {
        profilValide: false,
        message: 'Votre profil doit être validé pour investir en unités de compte',
      }),
    );

    expect(cartes(page).length).toBe(0);
    const avis = page.querySelector('[data-test="profil-a-valider"]')!;
    expect(avis.textContent).toContain('Votre profil doit être validé pour investir en unités de compte');
    expect(avis.querySelector('a')!.getAttribute('href')).toBe('/profil');
    expect(page.querySelector('[data-test="fonds-euros"]')).not.toBeNull();
    expect(page.querySelector('#categorie')).toBeNull();
  });

  it('Critère 11 : service indisponible : message, aucune liste incomplète', async () => {
    const fixture = creer();
    const http = TestBed.inject(HttpTestingController);
    http.expectOne(PARAMETRES).flush(PARAMS);
    http.expectOne(`${URL}?produit=AV`).flush(null, { status: 503, statusText: 'Service Unavailable' });
    await fixture.whenStable();
    const page = fixture.nativeElement as HTMLElement;

    expect(page.querySelector('[role="alert"]')!.textContent).toContain(
      'La liste des supports est momentanément indisponible',
    );
    expect(cartes(page).length).toBe(0);
  });

  it('ouvre les supports du PER depuis l’adresse, et passe de l’un à l’autre', async () => {
    const { fixture, http, page } = await pagePrete(reponse([SCPI], { produit: 'PER', fraisContratPct: 0.5 }), 'PER');
    expect(page.querySelector('[data-test="frais-contrat"]')!.textContent).toContain('0,50 % par an');
    expect(page.querySelector('h1')!.textContent).toContain('PER');

    page.querySelector<HTMLButtonElement>('[data-test="produit-AV"]')!.click();
    http.expectOne(`${URL}?produit=AV`).flush(reponse([]));
    await fixture.whenStable();
    expect(page.querySelector('h1')!.textContent).toContain('assurance vie');
    expect(page.textContent).toContain('Aucun support disponible pour votre profil.');
  });

  describe('lot 6 : fonds en euros, liste et fiche', () => {
    it('PO 28/11 : PER avec frais du fonds en euros à 0,65 % : taux net 2,25 %, « Taux non garanti. » sur la ligne du taux, garantie du capital dessous', async () => {
      const { page } = await pagePrete(reponse([SCPI], { produit: 'PER', fraisContratPct: 0.5 }), 'PER');
      const bloc = page.querySelector('[data-test="fonds-euros"]')!;
      expect(bloc.querySelector('[data-test="taux-vise"]')!.textContent?.replace(/\s+/g, ' ').trim()).toBe(
        'Taux brut visé en 2026 : 2,90 % (mis à jour le 01/01/2026), soit 2,25 % net de frais de gestion. Taux non garanti.',
      );
      const garantie = bloc.querySelector('[data-test="garantie"]')!;
      expect(garantie.textContent).toBe('Le capital net investi sur le fonds en euros est garanti par l’assureur.');
      expect(garantie.previousElementSibling?.getAttribute('data-test')).toBe('taux-vise');
      expect(bloc.querySelector('[data-test="frais-fonds-euros"]')!.textContent).toContain('0,65 % par an');
      expect(bloc.querySelector('[data-test="taux-servi"]')).toBeNull();
      // La perte en capital reste réservée aux unités de compte, jamais dans le bloc du fonds en euros.
      expect(bloc.textContent).not.toContain('perte en capital');
      expect(page.querySelector('[data-mention="perte-capital-uc"]')?.closest('[data-test="fonds-euros"]')).toBeNull();
    });

    it('PO 28/11 : assurance vie avec frais du fonds en euros vides (CU-530) : taux et garantie, aucun taux net', async () => {
      const { page } = await pagePrete(reponse([SCPI]));
      const bloc = page.querySelector('[data-test="fonds-euros"]')!;
      expect(bloc.querySelector('[data-test="taux-vise"]')!.textContent?.replace(/\s+/g, ' ').trim()).toBe(
        'Taux brut visé en 2026 : 2,90 % (mis à jour le 01/01/2026). Taux non garanti.',
      );
      expect(bloc.textContent).not.toContain('net de frais');
      expect(bloc.querySelector('[data-test="garantie"]')).not.toBeNull();
      expect(bloc.querySelector('[data-test="frais-fonds-euros"]')).toBeNull();
    });

    it('PO 28/11 : taux brut visé et date changés dans les paramètres : l’affichage suit, sans modification du code', async () => {
      const parametres = { ...PARAMS, fondsEurosPer: { ...PARAMS.fondsEurosPer, tauxBrutVisePct: 3.1, dateMiseAJour: '2027-01-01' } };
      const { page } = await pagePrete(reponse([SCPI], { produit: 'PER', fraisContratPct: 0.5 }), 'PER', parametres);
      expect(page.querySelector('[data-test="taux-vise"]')!.textContent?.replace(/\s+/g, ' ').trim()).toBe(
        'Taux brut visé en 2027 : 3,10 % (mis à jour le 01/01/2027), soit 2,45 % net de frais de gestion. Taux non garanti.',
      );
    });

    it('recherche par nom ou code ISIN, tri par colonne, total annuel des frais', async () => {
      const { fixture, page } = await pagePrete(reponse([MONETAIRE, SCPI, ACTIONS]));
      const recherche = page.querySelector<HTMLInputElement>('#recherche')!;
      recherche.value = SCPI.codeIsin.toLowerCase();
      recherche.dispatchEvent(new Event('input'));
      await fixture.whenStable();
      expect(cartes(page).map((c) => c.querySelector('[data-test="nom"]')!.textContent)).toEqual(['SCPI Bureaux Europe']);
      expect(cartes(page)[0].textContent).toContain('2,25 %');

      recherche.value = '';
      recherche.dispatchEvent(new Event('input'));
      const triNom = Array.from(page.querySelectorAll<HTMLButtonElement>('.ls-tri')).find((b) => b.textContent === 'Nom')!;
      triNom.click();
      await fixture.whenStable();
      expect(cartes(page).map((c) => c.querySelector('[data-test="nom"]')!.textContent)).toEqual(['Actions Europe', 'Monétaire Euro', 'SCPI Bureaux Europe']);
      expect(triNom.closest('th')!.getAttribute('aria-sort')).toBe('ascending');
      triNom.click();
      await fixture.whenStable();
      expect(cartes(page)[0].querySelector('[data-test="nom"]')!.textContent).toBe('SCPI Bureaux Europe');
    });

    it('affichage en cartes, et échelle de risque expliquée au survol', async () => {
      const { fixture, page } = await pagePrete(reponse([SCPI]));
      expect(page.querySelector('table')).not.toBeNull();
      page.querySelector<HTMLButtonElement>('[data-test="vue-cartes"]')!.click();
      await fixture.whenStable();
      expect(page.querySelector('.ls-tableau')).toBeNull();
      expect(page.querySelector('li[data-test="support"]')).not.toBeNull();
      expect(page.querySelector('.ls-risque')!.getAttribute('title')).toContain('de 1 (le plus faible) à 7 (le plus élevé)');
    });

    it('familles renseignées : le filtre porte sur la famille, sinon sur la catégorie d’origine (D7)', async () => {
      const { page } = await pagePrete(reponse([SCPI, MONETAIRE]), null, { ...PARAMS, famillesCategories: { SCPI: 'Immobilier' } });
      expect(page.querySelector('.ls-filtres label:nth-of-type(2)')!.textContent).toContain('Famille');
      const options = Array.from(page.querySelectorAll('#categorie option')).map((o) => o.textContent!.trim());
      expect(options).toEqual(['Toutes', 'Immobilier', 'Monétaire euro']);
    });

    it('fiche : informations, fréquence du prix, mention non coté, courbe lue dans l’historique, document en Bientôt', async () => {
      const scpi = { ...SCPI, periodiciteVl: 'Hebdomadaire' };
      const { fixture, http, page } = await pagePrete(reponse([scpi]));
      page.querySelector<HTMLButtonElement>('[data-test="nom"]')!.click();
      const requete = http.expectOne(`${URL}/${scpi.codeIsin}/historique`);
      expect(requete.request.withCredentials).toBe(true);
      requete.flush([{ dateVl: '2026-10-30', valeur: 770 }, { dateVl: '2026-11-01', valeur: 773.32 }]);
      await fixture.whenStable();
      const fiche = page.querySelector('[data-test="fiche"]')!;
      expect(fiche.querySelector('h2')!.textContent).toBe('SCPI Bureaux Europe');
      expect(fiche.querySelector('[data-test="periodicite"]')!.textContent).toContain('Hebdomadaire');
      expect(fiche.querySelector('[data-test="avertissement-non-cote"]')!.textContent).toContain('Non coté');
      expect(fiche.querySelector('[data-test="courbe"] polyline')).not.toBeNull();
      expect(fiche.querySelector('[data-test="courbe"] figcaption')!.textContent).toContain('30/10/2026');
      expect(fiche.querySelector('[data-fonctionnalite="document-support"]')!.getAttribute('aria-disabled')).toBe('true');
      page.querySelector<HTMLButtonElement>('[data-test="fermer"]')!.click();
      await fixture.whenStable();
      expect(page.querySelector('[data-test="fiche"]')).toBeNull();
    });

    it('fiche : historique indisponible, message ; un seul point, pas de courbe', async () => {
      const { fixture, http, page } = await pagePrete(reponse([MONETAIRE, SCPI]));
      page.querySelectorAll<HTMLButtonElement>('[data-test="nom"]')[0].click();
      http.expectOne(`${URL}/${MONETAIRE.codeIsin}/historique`).flush(null, { status: 500, statusText: 'Erreur' });
      await fixture.whenStable();
      expect(page.querySelector('[data-test="fiche"] [role="alert"]')!.textContent).toContain('momentanément indisponible');
      page.querySelectorAll<HTMLButtonElement>('[data-test="nom"]')[1].click();
      http.expectOne(`${URL}/${SCPI.codeIsin}/historique`).flush([{ dateVl: '2026-11-01', valeur: 773.32 }]);
      await fixture.whenStable();
      expect(page.querySelector('[data-test="courbe-vide"]')).not.toBeNull();
    });
  });

  it('PO 28/11 : ouverte depuis le tunnel (gestion libre), la page est l’étape « Mes supports » avec « Ma répartition » en Bientôt (CU-525)', async () => {
    const fixture = creer('AV', { tunnel: '1' });
    const http = TestBed.inject(HttpTestingController);
    http.expectOne(PARAMETRES).flush(PARAMS);
    http.expectOne(`${URL}?produit=AV`).flush(reponse([SCPI]));
    await fixture.whenStable();
    http.expectOne('/api/backend/souscriptions/av').flush(null, { status: 404, statusText: 'Non trouvé' });
    await fixture.whenStable();
    const page = fixture.nativeElement as HTMLElement;
    expect(page.querySelector('[data-test="etape"]')?.textContent).toContain('Ma gestion et mes supports');
    const panneau = page.querySelector('[data-test="ma-repartition"]')!;
    expect(panneau.querySelector('[data-fonctionnalite="repartition-gestion-libre"]')?.getAttribute('aria-disabled')).toBe('true');
    expect(page.querySelector('input[type="number"], [data-test="valider"]')).toBeNull();
  });

  it('CU-494 : cliente PPE : aucune proposition, message « en cours de validation »', async () => {
    const { page } = await pagePrete({ ...reponse([]), message: 'Votre demande est en cours de validation. Vous serez informée de la décision.' });
    expect(page.querySelector('[data-test="sans-proposition"]')!.textContent).toContain('en cours de validation');
    expect(cartes(page).length).toBe(0);
    expect(page.querySelector('[data-test="profil-a-valider"]')).toBeNull();
  });
});
