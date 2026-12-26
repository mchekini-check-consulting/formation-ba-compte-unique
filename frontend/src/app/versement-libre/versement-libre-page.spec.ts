import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { EstimationFiscale } from '../fiscalite/fiscalite';
import { PreparationVersement, RepartitionLibre, VersementLibre } from './versement-libre';
import { VersementLibrePage } from './versement-libre-page';

const URL = '/api/backend/versements-libres';

function preparation(modif: Partial<PreparationVersement> = {}): PreparationVersement {
  return {
    numeroContrat: 'AV-1A2B3C4D', produit: 'AV', mode: 'PILOTEE', profil: 'DYNAMIQUE', minimum: 60,
    compte: 'FR76 **** 1234', soldeCentimes: 250000, nonDeductible: true, ...modif,
  };
}

function versement(modif: Partial<VersementLibre> = {}): VersementLibre {
  return {
    id: 'v1', numeroContrat: 'AV-1A2B3C4D', produit: 'AV', mode: 'PILOTEE', montant: 1000, compte: 'FR76 **** 1234',
    repartition: [
      { codeSupport: 'FONDS_EUROS', nom: 'Fonds en euros', montant: 600, nonCote: false },
      { codeSupport: 'QZ0000000306', nom: 'Patrimoine Dynamique', montant: 320, nonCote: false },
      { codeSupport: 'QZ0000000990', nom: 'Private Equity', montant: 80, nonCote: true },
    ],
    partNonCotee: 80, dateInvestissementPrevue: '2026-12-03', statut: 'A_SIGNER', codeEnvoyeLe: null, signeLe: null,
    dateEncaissement: null, nonDeductible: true, ...modif,
  };
}

const CONTRATS = '/api/backend/gestion/contrats';
const LIVRET = '/api/backend/livret-a/mon-livret';
const PER = { produit: 'PER', numeroContrat: 'PER-1E093D88', ouvertLe: '2026-11-27T22:30:00Z', mode: 'LIBRE', profil: 'EQUILIBRE' };
const AV = { produit: 'AV', numeroContrat: 'AV-1A2B3C4D', ouvertLe: '2026-11-27T22:30:00Z', mode: 'PILOTEE', profil: 'DYNAMIQUE' };

/** CU-710 : « Verser » sans contrat. contrats 'panne' ou livret 'panne' : erreur 500 ; livret null : 404, pas de Livret A. */
type Lectures = { contrats: object[] | 'panne'; livret: { numero: string; plafondAtteint: boolean } | null | 'panne' };
function repondreAuChoix(http: HttpTestingController, { contrats, livret }: Lectures) {
  const panne = { status: 500, statusText: 'Erreur' };
  http.expectOne(LIVRET).flush(livret === 'panne' ? null : livret, livret === 'panne' ? panne : livret ? undefined : { status: 404, statusText: 'Not Found' });
  http.expectOne(CONTRATS).flush(contrats === 'panne' ? null : contrats, contrats === 'panne' ? panne : undefined);
}
async function auChoix(lectures: Lectures) {
  const ouverte = await ouvrir({});
  repondreAuChoix(ouverte.http, lectures);
  await ouverte.rafraichir();
  const liens = () => [...ouverte.page.querySelectorAll('.contrats a')].map((a) => [a.textContent?.replace(/\s+/g, ' ').trim(), a.getAttribute('href')]);
  return { ...ouverte, liens };
}

async function ouvrir(parametres: Record<string, string>) {
  TestBed.configureTestingModule({
    imports: [VersementLibrePage],
    providers: [
      provideRouter([]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap(parametres) } } },
    ],
  });
  const fixture = TestBed.createComponent(VersementLibrePage);
  const http = TestBed.inject(HttpTestingController);
  const page = fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  return { http, page, rafraichir };
}

/** Page ouverte sur un contrat, étape « montant » affichée. */
async function surContrat(prep: PreparationVersement = preparation()) {
  const ouverte = await ouvrir({ contrat: prep.numeroContrat });
  const demande = ouverte.http.expectOne(`${URL}?contrat=${prep.numeroContrat}`);
  expect(demande.request.withCredentials).toBe(true);
  demande.flush(prep);
  await ouverte.rafraichir();
  return ouverte;
}

function saisir(champ: HTMLInputElement, valeur: string) {
  champ.value = valeur;
  champ.dispatchEvent(new Event('input'));
}

const element = (page: HTMLElement, test: string) => page.querySelector<HTMLElement>(`[data-test="${test}"]`);
const texte = (page: HTMLElement, test: string) => element(page, test)?.textContent?.replace(/[ \t\n]+/g, ' ').trim();

/** Montant saisi puis « Continuer » : récapitulatif renvoyé par le serveur. */
async function auRecapitulatif(recap: VersementLibre = versement()) {
  const ouverte = await surContrat();
  saisir(element(ouverte.page, 'montant') as HTMLInputElement, '1000');
  await ouverte.rafraichir();
  element(ouverte.page, 'etape-montant')!.dispatchEvent(new Event('submit'));
  const saisie = ouverte.http.expectOne(URL);
  saisie.flush(recap);
  await ouverte.rafraichir();
  return { ...ouverte, id: saisie.request.body.id as string, corps: saisie.request.body };
}

describe('VersementLibrePage', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('V3 : étape montant : compte courant Hi-Tech Bank débité et son solde', async () => {
    const { page } = await surContrat();
    expect(page.querySelector('h2')?.textContent).toBe('Assurance vie · AV-1A2B3C4D');
    expect(texte(page, 'etape-montant')).toContain('Prélevé sur votre compte courant Hi-Tech Bank FR76 **** 1234');
    expect(texte(page, 'etape-montant')).toContain('2\u00A0500,00\u00A0€');
  });

  it('V2 : sous 60 € → « Le versement minimum est de 60 € » sous le champ, « Continuer » désactivé, rien envoyé', async () => {
    const { page, http, rafraichir } = await surContrat();
    const montant = element(page, 'montant') as HTMLInputElement;
    saisir(montant, '59,99');
    await rafraichir();
    expect(element(page, 'erreur-montant')?.textContent).toBe('Le versement minimum est de 60 €');
    expect(montant.getAttribute('aria-describedby')).toBe('montant-erreur');
    expect((element(page, 'continuer') as HTMLButtonElement).disabled).toBe(true);
    element(page, 'etape-montant')!.dispatchEvent(new Event('submit'));
    http.expectNone(URL);

    saisir(montant, 'abc');
    await rafraichir();
    expect(element(page, 'erreur-montant')?.textContent).toBe('Saisissez un montant en euros et centimes.');

    saisir(montant, '60');
    await rafraichir();
    expect(element(page, 'erreur-montant')?.textContent).toBe('');
    expect((element(page, 'continuer') as HTMLButtonElement).disabled).toBe(false);
  });

  it('V1 : récapitulatif : montant, compte débité, répartition (non coté signalé), date prévue, « Sans frais », « Non déductible du revenu »', async () => {
    const { page, corps } = await auRecapitulatif();
    expect(corps).toEqual({ id: expect.any(String), numeroContrat: 'AV-1A2B3C4D', montant: 1000, repartition: null });
    expect(texte(page, 'recap-montant')).toContain('1\u00A0000,00\u00A0€');
    expect(texte(page, 'recap-compte')).toBe('Compte courant Hi-Tech Bank FR76 **** 1234');
    expect(texte(page, 'recap-date')).toBe('03/12/2026');
    expect(texte(page, 'sans-frais')).toBe('Sans frais');
    expect(texte(page, 'non-deductible')).toBe('Non déductible du revenu');
    const lignes = [...page.querySelectorAll('[data-test="repartition"] tbody tr')].map((tr) => [...tr.querySelectorAll('td')].map((td) => td.textContent!.replace(/[ \t\n]+/g, ' ').trim()));
    expect(lignes).toEqual([['Fonds en euros', '600,00\u00A0€'], ['Patrimoine Dynamique', '320,00\u00A0€'], ['Private Equity non coté', '80,00\u00A0€']]);
    expect(page.querySelector('[data-test="formulaire-code"]')).toBeNull();
  });

  it('PER, interrupteur « situation-fiscale » désactivé : aucune mention de déductibilité, « Sans frais » affiché', async () => {
    const { page } = await auRecapitulatif(versement({ produit: 'PER', numeroContrat: 'PER-1', nonDeductible: false }));
    expect(element(page, 'non-deductible')).toBeNull();
    expect(page.textContent).not.toContain('déductible');
    expect(texte(page, 'sans-frais')).toBe('Sans frais');
  });

  describe('PER-08 (CU-315) : estimation fiscale', () => {
    const INFORMATION = 'Ces montants sont une estimation. La déduction n’est pas automatique.';
    function estimation(modif: Partial<EstimationFiscale> = {}): EstimationFiscale {
      return {
        montant: 30000, dateEncaissement: '2026-12-04', annee: 2026, partDeductible: 5000, partNonDeductible: 25000, tmi: 30,
        plafond: 5000, anneePlafond: 2026, plafondRestant: 5000, economieEstimee: 1500, motif: null, message: null,
        information: INFORMATION, ...modif,
      };
    }
    const per = (modif: Partial<VersementLibre> = {}) =>
      versement({ produit: 'PER', numeroContrat: 'PER-1', nonDeductible: false, montant: 30000, estimationFiscale: estimation(), ...modif });

    it('critère 1 : récapitulatif PER : part déductible, part non déductible et économie estimée, libellées « estimation »', async () => {
      const { page } = await auRecapitulatif(per());
      const bloc = texte(page, 'estimation-fiscale')!;
      expect(bloc).toContain('Part déductible (estimation)');
      expect(bloc).toContain('Part non déductible');
      expect(bloc).toContain("Économie d'impôt estimée (estimation)");
      expect(texte(page, 'part-deductible')).toBe('5 000,00 €');
      expect(texte(page, 'part-non-deductible')).toBe('25 000,00 €');
      expect(texte(page, 'economie')).toBe('1 500,00 € (TMI 30 %)');
      expect(texte(page, 'annee')).toBe('2026');
      expect(texte(page, 'information-fiscale')).toBe(INFORMATION);
      expect(element(page, 'message-fiscal')).toBeNull();
    });

    it('critère 7 et décision C : plafond non saisi ou de l’année précédente → message et lien vers « Ma situation fiscale » ; 70 ans : message sans lien', async () => {
      const nonSaisi = await auRecapitulatif(per({ estimationFiscale: estimation({ partDeductible: 0, partNonDeductible: 30000, economieEstimee: 0, tmi: null, motif: 'PLAFOND_NON_SAISI', message: 'Vous n’avez pas saisi votre plafond.' }) }));
      expect(texte(nonSaisi.page, 'message-fiscal')).toContain('Vous n’avez pas saisi votre plafond.');
      expect(element(nonSaisi.page, 'saisir-plafond')?.getAttribute('href')).toBe('/situation-fiscale');
      expect(texte(nonSaisi.page, 'economie')).toBe('0,00 €');
      TestBed.resetTestingModule();

      const age = await auRecapitulatif(per({ estimationFiscale: estimation({ partDeductible: 0, motif: 'APRES_70_ANS', message: 'À partir de 70 ans, vos versements sur le PER ne sont plus déductibles de votre revenu imposable.' }) }));
      expect(texte(age.page, 'message-fiscal')).toBe('À partir de 70 ans, vos versements sur le PER ne sont plus déductibles de votre revenu imposable.');
      expect(element(age.page, 'saisir-plafond')).toBeNull();
    });

    it('PO 04/12 : plafond d’une année future → message dédié et lien vers « Ma situation fiscale »', async () => {
      const message = 'Le plafond saisi concerne l’année 2027. Saisissez le plafond indiqué sur votre avis pour les versements de 2026.';
      const { page } = await auRecapitulatif(per({ estimationFiscale: estimation({ partDeductible: 0, partNonDeductible: 30000, economieEstimee: 0, tmi: null, anneePlafond: 2027, motif: 'PLAFOND_ANNEE_FUTURE', message }) }));
      expect(texte(page, 'message-fiscal')).toContain(message);
      expect(element(page, 'saisir-plafond')?.getAttribute('href')).toBe('/situation-fiscale');
      expect(texte(page, 'part-deductible')).toBe('0,00 €');
    });

    it('confirmation : l’estimation enregistrée à la signature reste affichée', async () => {
      const { page, http, rafraichir, id } = await auRecapitulatif(per({ codeEnvoyeLe: '2026-12-04T10:00:00+01:00' }));
      saisir(page.querySelector<HTMLInputElement>('[data-test="formulaire-code"] input')!, '123456');
      await rafraichir();
      page.querySelector<HTMLFormElement>('[data-test="formulaire-code"]')!.dispatchEvent(new Event('submit'));
      http.expectOne(`${URL}/${id}/signature`).flush(per({ statut: 'SIGNE', dateEncaissement: '2026-12-04' }));
      await rafraichir();
      expect(element(page, 'confirmation')).not.toBeNull();
      expect(texte(page, 'part-deductible')).toBe('5 000,00 €');
    });

    it('décision F : estimation changée avant la signature (409) → message du serveur, récapitulatif rechargé avec la nouvelle estimation', async () => {
      const { page, http, rafraichir, id } = await auRecapitulatif(per({ codeEnvoyeLe: '2026-12-04T10:00:00+01:00' }));
      saisir(page.querySelector<HTMLInputElement>('[data-test="formulaire-code"] input')!, '123456');
      await rafraichir();
      page.querySelector<HTMLFormElement>('[data-test="formulaire-code"]')!.dispatchEvent(new Event('submit'));
      const changee = 'Votre versement a changé depuis le récapitulatif (estimation fiscale) : vérifiez le nouveau récapitulatif avant de signer.';
      http.expectOne(`${URL}/${id}/signature`).flush({ message: changee }, { status: 409, statusText: 'Conflict' });
      const recharge = http.expectOne(`${URL}/${id}`);
      expect(recharge.request.method).toBe('GET');
      recharge.flush(per({ estimationFiscale: estimation({ partDeductible: 6000, partNonDeductible: 24000, economieEstimee: 1800 }) }));
      await rafraichir();
      expect(element(page, 'erreur-code')?.textContent).toBe(changee);
      expect(texte(page, 'part-deductible')).toBe('6 000,00 €');
      expect(element(page, 'confirmation')).toBeNull();
    });
  });

  it('V1 : code SMS demandé puis signé → confirmation avec « Suivre mon contrat » ; même identifiant à chaque étape', async () => {
    const { page, http, rafraichir, id } = await auRecapitulatif();
    (element(page, 'code') as HTMLButtonElement).click();
    http.expectOne(`${URL}/${id}/code`).flush(versement({ codeEnvoyeLe: '2026-12-02T10:00:00+01:00' }));
    await rafraichir();
    expect(texte(page, 'message')).toBe('Un code vous a été envoyé par SMS.');

    saisir(page.querySelector<HTMLInputElement>('[data-test="formulaire-code"] input')!, '123456');
    await rafraichir();
    page.querySelector<HTMLFormElement>('[data-test="formulaire-code"]')!.dispatchEvent(new Event('submit'));
    const signature = http.expectOne(`${URL}/${id}/signature`);
    expect(signature.request.body).toEqual({ code: '123456' });
    signature.flush(versement({ statut: 'SIGNE', signeLe: '2026-12-02T10:01:00+01:00', dateEncaissement: '2026-12-02' }));
    await rafraichir();
    expect(texte(page, 'confirmation')).toContain('Versement de 1\u00A0000,00\u00A0€ sur votre Assurance vie AV-1A2B3C4D');
    expect(texte(page, 'confirmation')).toContain('Investissement prévu le 03/12/2026');
    expect(element(page, 'suivre')?.getAttribute('href')).toBe('/suivi?contrat=AV-1A2B3C4D');
  });

  it('Double clic sur la validation du code : une seule demande envoyée tant que la première est en cours', async () => {
    const { page, http, rafraichir, id } = await auRecapitulatif(versement({ codeEnvoyeLe: '2026-12-02T10:00:00+01:00' }));
    saisir(page.querySelector<HTMLInputElement>('[data-test="formulaire-code"] input')!, '123456');
    await rafraichir();
    const formulaire = page.querySelector<HTMLFormElement>('[data-test="formulaire-code"]')!;
    formulaire.dispatchEvent(new Event('submit'));
    await rafraichir();
    formulaire.dispatchEvent(new Event('submit'));
    expect(http.match(`${URL}/${id}/signature`)).toHaveLength(1);
  });

  it('Code faux, expiré ou blocage : refus du serveur mot pour mot sous le code ; rien n’est confirmé', async () => {
    const { page, http, rafraichir, id } = await auRecapitulatif(versement({ codeEnvoyeLe: '2026-12-02T10:00:00+01:00' }));
    saisir(page.querySelector<HTMLInputElement>('[data-test="formulaire-code"] input')!, '000000');
    await rafraichir();
    page.querySelector<HTMLFormElement>('[data-test="formulaire-code"]')!.dispatchEvent(new Event('submit'));
    http.expectOne(`${URL}/${id}/signature`).flush(
      { message: 'Trois codes erronés : la signature est bloquée jusqu\'à 10 h 30.' }, { status: 423, statusText: 'Locked' });
    await rafraichir();
    expect(element(page, 'erreur-code')?.textContent).toBe('Trois codes erronés : la signature est bloquée jusqu\'à 10 h 30.');
    expect(element(page, 'confirmation')).toBeNull();
    expect(element(page, 'recapitulatif')).not.toBeNull();
  });

  it('PO 03/12/2026 : code expiré, versement abandonné (410) : retour au montant avec le message, montant gardé ; « Continuer » crée un nouveau versement', async () => {
    const { page, http, rafraichir, id } = await auRecapitulatif(versement({ codeEnvoyeLe: '2026-12-02T10:00:00+01:00' }));
    saisir(page.querySelector<HTMLInputElement>('[data-test="formulaire-code"] input')!, '123456');
    await rafraichir();
    page.querySelector<HTMLFormElement>('[data-test="formulaire-code"]')!.dispatchEvent(new Event('submit'));
    const abandon = 'Code expiré sans signature : ce versement est abandonné. Recommencez votre versement.';
    http.expectOne(`${URL}/${id}/signature`).flush({ message: abandon }, { status: 410, statusText: 'Gone' });
    await rafraichir();

    expect(texte(page, 'erreur-page')).toBe(abandon);
    expect(element(page, 'recapitulatif')).toBeNull();
    expect(element(page, 'confirmation')).toBeNull();
    expect((element(page, 'montant') as HTMLInputElement).value).toBe('1000');

    element(page, 'etape-montant')!.dispatchEvent(new Event('submit'));
    const saisie = http.expectOne(URL);
    expect(saisie.request.body.id).not.toBe(id);
    expect(saisie.request.body).toEqual(expect.objectContaining({ numeroContrat: 'AV-1A2B3C4D', montant: 1000 }));
  });

  it('« Modifier » revient au montant ; une nouvelle saisie garde le même identifiant (le code déjà envoyé est annulé)', async () => {
    const { page, http, rafraichir, id } = await auRecapitulatif();
    (element(page, 'modifier') as HTMLButtonElement).click();
    await rafraichir();
    const montant = element(page, 'montant') as HTMLInputElement;
    expect(montant.value).toBe('1000');
    saisir(montant, '500');
    await rafraichir();
    element(page, 'etape-montant')!.dispatchEvent(new Event('submit'));
    const saisie = http.expectOne(URL);
    expect(saisie.request.body).toEqual({ id, numeroContrat: 'AV-1A2B3C4D', montant: 500, repartition: null });
  });

  it('Solde insuffisant ou profil non validé (409) : message du serveur en haut ; minimum refusé par le serveur : sous le champ', async () => {
    const { page, http, rafraichir } = await surContrat();
    saisir(element(page, 'montant') as HTMLInputElement, '5000');
    await rafraichir();
    element(page, 'etape-montant')!.dispatchEvent(new Event('submit'));
    http.expectOne(URL).flush({ message: 'Solde de votre compte courant insuffisant' }, { status: 409, statusText: 'Conflict' });
    await rafraichir();
    expect(texte(page, 'erreur-page')).toBe('Solde de votre compte courant insuffisant');

    element(page, 'etape-montant')!.dispatchEvent(new Event('submit'));
    http.expectOne(URL).flush({ message: 'Le versement minimum est de 60 €' }, { status: 400, statusText: 'Bad Request' });
    await rafraichir();
    expect(element(page, 'erreur-montant')?.textContent).toBe('Le versement minimum est de 60 €');
    expect(element(page, 'erreur-page')).toBeNull();

    element(page, 'etape-montant')!.dispatchEvent(new Event('submit'));
    http.expectOne(URL).flush(null, { status: 500, statusText: 'Erreur' });
    await rafraichir();
    expect(element(page, 'erreur-montant')?.textContent).toBe('Votre demande n’a pas pu être enregistrée. Réessayez.');
  });

  it('Contrat inaccessible ou interrupteur fermé : message du serveur, pas de formulaire', async () => {
    const { page, http, rafraichir } = await ouvrir({ contrat: 'AV-AUTRE' });
    http.expectOne(`${URL}?contrat=AV-AUTRE`).flush({ message: 'Ce contrat n\'est pas accessible.' }, { status: 403, statusText: 'Forbidden' });
    await rafraichir();
    expect(texte(page, 'erreur-page')).toBe('Ce contrat n\'est pas accessible.');
    expect(element(page, 'etape-montant')).toBeNull();
  });

  const LIEN_PER = ['PER · PER-1E093D88, ouvert le 27/11/2026', '/versement-libre?contrat=PER-1E093D88'];
  const LIEN_AV = ['Assurance vie · AV-1A2B3C4D, ouverte le 27/11/2026', '/versement-libre?contrat=AV-1A2B3C4D'];

  it('CU-710 : « Où voulez-vous verser ? », Livret A puis tous les contrats, chacun avec son lien', async () => {
    const { page, liens } = await auChoix({ contrats: [PER, AV], livret: { numero: 'LA-1', plafondAtteint: false } });
    expect(page.querySelector('h1')?.textContent).toBe('Verser');
    expect(page.querySelector('#choix')?.textContent).toBe('Où voulez-vous verser ?');
    expect(liens()).toEqual([['Livret A · LA-1', '/mon-livret-a'], LIEN_PER, LIEN_AV]);
    expect(page.querySelector('[role="alert"]')).toBeNull();
    expect(element(page, 'reessayer')).toBeNull();
  });

  it('CU-710 : pas de Livret A (404) : seulement les contrats, sans message d’erreur', async () => {
    const { page, liens } = await auChoix({ contrats: [PER], livret: null });
    expect(liens()).toEqual([LIEN_PER]);
    expect(page.querySelector('[role="alert"]')).toBeNull();
  });

  it('CU-710 : Livret A seul, plafond atteint : visible avec « Plafond atteint », le lien ouvre toujours Mon Livret A', async () => {
    const { page, liens } = await auChoix({ contrats: [], livret: { numero: 'LA-1', plafondAtteint: true } });
    expect(liens()).toEqual([['Livret A · LA-1 · Plafond atteint', '/mon-livret-a']]);
    expect(element(page, 'aucun-produit')).toBeNull();
  });

  it('CU-710 : aucun produit d’épargne : message et lien vers les produits à souscrire', async () => {
    const { page } = await auChoix({ contrats: [], livret: null });
    expect(texte(page, 'aucun-produit')).toBe("Vous n'avez pas encore de produit d'épargne.");
    const lien = page.querySelector('[data-test="choix-contrat"] a');
    expect(lien?.textContent).toBe('Voir les produits à souscrire');
    expect(lien?.getAttribute('href')).toBe('/espace#epargne');
    expect(page.textContent).not.toContain("Vous n'avez pas encore de PER ni d'assurance vie.");
  });

  it('CU-710 : Livret A illisible : contrats proposés, message ; « Réessayer » relit les deux et garde le focus', async () => {
    const { page, http, liens, rafraichir } = await auChoix({ contrats: [PER], livret: 'panne' });
    document.body.appendChild(page);
    expect(texte(page, 'livret-indisponible')).toBe('Les informations du Livret A sont momentanément indisponibles.');
    expect(element(page, 'contrats-indisponibles')).toBeNull();
    expect(liens()).toEqual([LIEN_PER]);
    element(page, 'reessayer')!.click();
    repondreAuChoix(http, { contrats: [PER], livret: { numero: 'LA-1', plafondAtteint: false } });
    await rafraichir();
    await new Promise((r) => setTimeout(r));
    expect(liens()).toEqual([['Livret A · LA-1', '/mon-livret-a'], LIEN_PER]);
    expect(element(page, 'livret-indisponible')).toBeNull();
    expect(document.activeElement?.id).toBe('choix');
    page.remove();
  });

  it('CU-710 : contrats illisibles : Livret A proposé, message et « Réessayer » ; les deux illisibles : jamais « aucun produit »', async () => {
    const { page, liens } = await auChoix({ contrats: 'panne', livret: { numero: 'LA-1', plafondAtteint: false } });
    expect(texte(page, 'contrats-indisponibles')).toBe('Vos contrats sont momentanément indisponibles.');
    expect(liens()).toEqual([['Livret A · LA-1', '/mon-livret-a']]);
    expect(element(page, 'reessayer')).not.toBeNull();
    TestBed.resetTestingModule();

    for (const lectures of [{ contrats: 'panne', livret: 'panne' }, { contrats: 'panne', livret: null }, { contrats: [], livret: 'panne' }] as Lectures[]) {
      const autre = await auChoix(lectures);
      expect(element(autre.page, 'aucun-produit')).toBeNull();
      expect(element(autre.page, 'reessayer')).not.toBeNull();
      expect(autre.page.querySelectorAll('[role="alert"]')).toHaveLength(lectures.contrats === 'panne' && lectures.livret === 'panne' ? 2 : 1);
      TestBed.resetTestingModule();
    }
  });

  it('CU-710 règle 7 : avec un contrat, titre inchangé et Livret A jamais lu', async () => {
    const { page, http } = await surContrat();
    expect(page.querySelector('h1')?.textContent).toBe('Verser sur mon contrat');
    http.expectNone(LIVRET);
    http.expectNone(CONTRATS);
  });

  it('Recette PO 04/12 (critère 10) : erreur au chargement du contrat → message et « Réessayer » seulement, puis page chargée', async () => {
    const { page, http, rafraichir } = await ouvrir({ contrat: 'AV-TEST-7D1F67DA' });
    http.expectOne(`${URL}?contrat=AV-TEST-7D1F67DA`).flush(null, { status: 500, statusText: 'Erreur' });
    await rafraichir();
    expect(texte(page, 'erreur-page')).toBe('Votre demande n’a pas pu être enregistrée. Réessayez.');
    expect(element(page, 'aucun-contrat')).toBeNull();
    expect(element(page, 'choix-contrat')).toBeNull();
    expect(element(page, 'etape-montant')).toBeNull();
    element(page, 'reessayer')!.click();
    await rafraichir();
    expect(texte(page, 'chargement')).toBe('Chargement…');
    http.expectOne(`${URL}?contrat=AV-TEST-7D1F67DA`).flush(preparation({ numeroContrat: 'AV-TEST-7D1F67DA' }));
    await rafraichir();
    expect(element(page, 'echec-chargement')).toBeNull();
    expect(element(page, 'etape-montant')).not.toBeNull();
  });

  it('Gestion libre : récapitulatif « gestion libre », 100 % fonds en euros', async () => {
    const { page } = await auRecapitulatif(versement({
      mode: 'LIBRE', repartition: [{ codeSupport: 'FONDS_EUROS', nom: 'Fonds en euros', montant: 1000, nonCote: false }], partNonCotee: 0,
    }));
    expect(texte(page, 'recapitulatif')).toContain('gestion libre');
    expect(page.querySelectorAll('[data-test="repartition"] tbody tr')).toHaveLength(1);
  });

  // GL-01 (CU-525), décisions PO du 03/12/2026 : répartition d'un versement libre en gestion libre.
  describe('GL-01 : répartition en gestion libre', () => {
    const SUPPORTS = '/api/backend/catalogue/supports?produit=PER';
    const libre = (modif: Partial<RepartitionLibre> = {}): PreparationVersement => preparation({
      numeroContrat: 'PER-1E093D88', produit: 'PER', mode: 'LIBRE', profil: 'EQUILIBRE', nonDeductible: false,
      repartitionLibre: { active: true, profilValide: true, minimumParSupport: 50, actuelle: [], actuelleIndisponible: null, ...modif },
    });
    const support = (codeIsin: string, nom: string, nonCote = false) => ({
      codeIsin, nom, categorie: 'Actions', niveauRisque: 3, fraisSupportPct: 0.5, valeurLiquidative: 100, dateVl: '2026-12-03',
      nonCote, label: null, periodiciteVl: null,
    });

    async function enLibre(prep: PreparationVersement = libre()) {
      const ouverte = await surContrat(prep);
      if (prep.repartitionLibre?.profilValide) {
        ouverte.http.expectOne(SUPPORTS).flush({
          produit: 'PER', profilValide: true, profilInvestisseur: 'EQUILIBRE', fraisContratPct: 0.7, message: null,
          supports: [support('QZ0000000215', 'Crédit Euro ISR'), support('QZ0000000990', 'Private Equity', true)],
        });
        await ouverte.rafraichir();
      }
      return ouverte;
    }

    const continuer = (page: HTMLElement) => element(page, 'continuer') as HTMLButtonElement;
    async function choisir(o: Awaited<ReturnType<typeof enLibre>>, test: string, valeur: string) {
      const champ = element(o.page, test) as HTMLInputElement | HTMLSelectElement;
      champ.value = valeur;
      champ.dispatchEvent(new Event(champ.tagName === 'SELECT' ? 'change' : 'input'));
      await o.rafraichir();
    }

    it('critère 9 : aucune répartition (cas PER-1E093D88) : « Fonds en euros » par défaut avec le message de la story', async () => {
      const o = await enLibre();
      await choisir(o, 'montant', '500');
      expect((element(o.page, 'choix-FONDS_EUROS') as HTMLInputElement).checked).toBe(true);
      expect(element(o.page, 'choix-ACTUELLE')).toBeNull();
      expect(texte(o.page, 'message-fonds-euros')).toBe('Votre versement est placé sur le fonds en euros. Vous pouvez choisir vos supports à tout moment.');
      element(o.page, 'etape-montant')!.dispatchEvent(new Event('submit'));
      expect(o.http.expectOne(URL).request.body.repartition).toEqual({ choix: 'FONDS_EUROS', saisie: null, lignes: null });
    });

    it('critères 1 et 2 : nouvelle répartition 60 / 40 sur 1 000 € ; total ≠ 100 % → message, « Continuer » désactivé', async () => {
      const o = await enLibre();
      await choisir(o, 'montant', '1000');
      (element(o.page, 'choix-NOUVELLE') as HTMLInputElement).dispatchEvent(new Event('change'));
      await o.rafraichir();
      element(o.page, 'ajouter-ligne')!.click();
      await o.rafraichir();
      await choisir(o, 'valeur-0', '60');
      await choisir(o, 'support-1', 'QZ0000000990');
      expect(element(o.page, 'non-cote-1')?.textContent).toBe('non coté');
      expect(element(o.page, 'erreur-repartition')).toBeNull();
      await choisir(o, 'valeur-1', '30');
      expect(texte(o.page, 'erreur-repartition')).toBe('La répartition doit totaliser 100 %');
      expect(continuer(o.page).disabled).toBe(true);
      await choisir(o, 'valeur-1', '40');
      expect(texte(o.page, 'calcule-0')).toBe('600,00\u00A0€');
      expect(texte(o.page, 'calcule-1')).toBe('400,00\u00A0€');
      expect(continuer(o.page).disabled).toBe(false);
      element(o.page, 'etape-montant')!.dispatchEvent(new Event('submit'));
      const saisie = o.http.expectOne(URL);
      expect(saisie.request.body.repartition).toEqual({
        choix: 'NOUVELLE', saisie: 'POURCENTAGE',
        lignes: [{ codeSupport: 'FONDS_EUROS', valeur: 60 }, { codeSupport: 'QZ0000000990', valeur: 40 }],
      });
      saisie.flush(versement({
        numeroContrat: 'PER-1E093D88', produit: 'PER', mode: 'LIBRE', choixRepartition: 'NOUVELLE', repartition: [
          { codeSupport: 'FONDS_EUROS', nom: 'Fonds en euros', montant: 600, nonCote: false, partPct: 60 },
          { codeSupport: 'QZ0000000990', nom: 'Private Equity', montant: 400, nonCote: true, partPct: 40 },
        ],
      }));
      await o.rafraichir();
      expect([...o.page.querySelectorAll('[data-test="recap-part"]')].map((c) => c.textContent)).toEqual(['60\u00A0%', '40\u00A0%']);
      expect(texte(o.page, 'repartition')).toContain('Private Equity non coté');
    });

    it('critère 3 et paramètre : ligne sous le minimum (75 €) → « Le montant minimum par support est de 75 € »', async () => {
      const o = await enLibre(libre({ minimumParSupport: 75 }));
      await choisir(o, 'montant', '500');
      (element(o.page, 'choix-NOUVELLE') as HTMLInputElement).dispatchEvent(new Event('change'));
      await o.rafraichir();
      element(o.page, 'saisie-montant')!.click();
      await o.rafraichir();
      element(o.page, 'ajouter-ligne')!.click();
      await o.rafraichir();
      await choisir(o, 'valeur-0', '440');
      await choisir(o, 'support-1', 'QZ0000000215');
      await choisir(o, 'valeur-1', '60');
      expect(texte(o.page, 'erreur-repartition')).toBe('Le montant minimum par support est de 75 €');
      expect(continuer(o.page).disabled).toBe(true);
      element(o.page, 'retirer-1')!.click();
      await o.rafraichir();
      await choisir(o, 'valeur-0', '500');
      expect(texte(o.page, 'calcule-0')).toBe('100\u00A0%');
      expect(continuer(o.page).disabled).toBe(false);
    });

    it('PO : bascule % ↔ € : valeurs converties pour le montant versé, 33,33 / 33,33 / 33,34 % sur 100 €', async () => {
      const o = await enLibre(libre({ minimumParSupport: 0 }));
      await choisir(o, 'montant', '100');
      (element(o.page, 'choix-NOUVELLE') as HTMLInputElement).dispatchEvent(new Event('change'));
      await o.rafraichir();
      element(o.page, 'ajouter-ligne')!.click();
      element(o.page, 'ajouter-ligne')!.click();
      await o.rafraichir();
      await choisir(o, 'support-0', 'QZ0000000215');
      await choisir(o, 'support-1', 'FONDS_EUROS');
      await choisir(o, 'support-2', 'QZ0000000990');
      await choisir(o, 'valeur-0', '33,33');
      await choisir(o, 'valeur-1', '33,33');
      await choisir(o, 'valeur-2', '33,34');
      element(o.page, 'saisie-montant')!.click();
      await o.rafraichir();
      expect([0, 1, 2].map((i) => (element(o.page, `valeur-${i}`) as HTMLInputElement).value)).toEqual(['33,33', '33,33', '33,34']);
      expect(element(o.page, 'saisie-montant')!.getAttribute('aria-pressed')).toBe('true');
      element(o.page, 'saisie-montant')!.click();
      element(o.page, 'saisie-pourcentage')!.click();
      await o.rafraichir();
      expect(texte(o.page, 'calcule-2')).toBe('33,34\u00A0€');
    });

    it('recette PO 04/12 : la bascule ne complète jamais une répartition ; « Retirer » nommé avec la ligne et le support', async () => {
      const o = await enLibre();
      await choisir(o, 'montant', '500');
      (element(o.page, 'choix-NOUVELLE') as HTMLInputElement).dispatchEvent(new Event('change'));
      await o.rafraichir();
      element(o.page, 'ajouter-ligne')!.click();
      await o.rafraichir();
      await choisir(o, 'support-1', 'QZ0000000990');
      expect(element(o.page, 'retirer-0')!.getAttribute('aria-label')).toBe('Retirer la ligne 1, Fonds en euros');
      expect(element(o.page, 'retirer-1')!.getAttribute('aria-label')).toBe('Retirer la ligne 2, Private Equity');
      await choisir(o, 'valeur-0', '60');
      await choisir(o, 'valeur-1', '30');
      element(o.page, 'saisie-montant')!.click();
      await o.rafraichir();
      expect([0, 1].map((i) => (element(o.page, `valeur-${i}`) as HTMLInputElement).value)).toEqual(['300,00', '150,00']);
      expect(texte(o.page, 'erreur-repartition')).toBe('La répartition doit totaliser 100 %');
      expect(continuer(o.page).disabled).toBe(true);
      await choisir(o, 'montant', '1000');
      await choisir(o, 'valeur-0', '470');
      await choisir(o, 'valeur-1', '30');
      element(o.page, 'saisie-pourcentage')!.click();
      await o.rafraichir();
      expect([0, 1].map((i) => (element(o.page, `valeur-${i}`) as HTMLInputElement).value)).toEqual(['47,00', '3,00']);
      expect(texte(o.page, 'erreur-repartition')).toBe('La répartition doit totaliser 100 %');
      expect(continuer(o.page).disabled).toBe(true);
      element(o.page, 'ajouter-ligne')!.click();
      await o.rafraichir();
      expect(element(o.page, 'retirer-2')!.getAttribute('aria-label')).toBe('Retirer la ligne 3');
    });

    it('critères 5 et 6 : répartition actuelle proposée par défaut avec ses montants ; sous le minimum : non proposée', async () => {
      const actuelle = [
        { codeSupport: 'FONDS_EUROS', nom: 'Fonds en euros', partPct: 60, nonCote: false },
        { codeSupport: 'QZ0000000990', nom: 'Private Equity', partPct: 40, nonCote: true },
      ];
      const o = await enLibre(libre({ actuelle }));
      await choisir(o, 'montant', '500');
      expect((element(o.page, 'choix-ACTUELLE') as HTMLInputElement).checked).toBe(true);
      expect(element(o.page, 'choix-FONDS_EUROS')).toBeNull();
      expect(texte(o.page, 'lignes-actuelles')).toContain('Private Equity non coté : 40\u00A0% · 200,00\u00A0€');
      await choisir(o, 'montant', '100');
      expect(element(o.page, 'choix-ACTUELLE')).toBeNull();
      expect(texte(o.page, 'actuelle-indisponible')).toBe('Avec ce montant, votre répartition actuelle placerait moins de 50 € sur un support. Choisissez une nouvelle répartition ou augmentez le montant.');
      expect(continuer(o.page).disabled).toBe(true);
      await choisir(o, 'montant', '500');
      element(o.page, 'etape-montant')!.dispatchEvent(new Event('submit'));
      expect(o.http.expectOne(URL).request.body.repartition).toEqual({ choix: 'ACTUELLE', saisie: null, lignes: null });
    });

    it('critère 8 et CU-567 : support de la répartition actuelle retiré → message, « Nouvelle répartition » ou « Fonds en euros »', async () => {
      const message = 'Un support de votre répartition n\'est plus disponible. Choisissez une nouvelle répartition.';
      const o = await enLibre(libre({
        actuelle: [{ codeSupport: 'QZ0000000215', nom: 'Crédit Euro ISR', partPct: 100, nonCote: false }], actuelleIndisponible: message,
      }));
      expect(texte(o.page, 'actuelle-indisponible')).toBe(message);
      expect(o.page.querySelectorAll('input[type=radio]')).toHaveLength(2);
      expect((element(o.page, 'choix-NOUVELLE') as HTMLInputElement).checked).toBe(true);
      await choisir(o, 'montant', '500');
      element(o.page, 'choix-FONDS_EUROS')!.dispatchEvent(new Event('change'));
      await o.rafraichir();
      expect(continuer(o.page).disabled).toBe(false);
    });

    describe('CU-567 : support retiré ou inadapté à la signature (410)', () => {
      const RETIRE = 'Un support de votre répartition n\'est plus disponible. Choisissez une nouvelle répartition.';
      const actuelle = [
        { codeSupport: 'FONDS_EUROS', nom: 'Fonds en euros', partPct: 60, nonCote: false },
        { codeSupport: 'QZ0000000215', nom: 'Crédit Euro ISR', partPct: 40, nonCote: false },
      ];

      /** Du montant à la signature refusée, puis contrat et catalogue relus sans le support QZ0000000215. */
      async function signatureRefusee(o: Awaited<ReturnType<typeof enLibre>>, relu: PreparationVersement) {
        element(o.page, 'etape-montant')!.dispatchEvent(new Event('submit'));
        const saisie = o.http.expectOne(URL);
        const id = saisie.request.body.id as string;
        saisie.flush(versement({ numeroContrat: 'PER-1E093D88', produit: 'PER', mode: 'LIBRE', codeEnvoyeLe: '2026-12-22T10:00:00+01:00' }));
        await o.rafraichir();
        saisir(o.page.querySelector<HTMLInputElement>('[data-test="formulaire-code"] input')!, '123456');
        await o.rafraichir();
        o.page.querySelector<HTMLFormElement>('[data-test="formulaire-code"]')!.dispatchEvent(new Event('submit'));
        o.http.expectOne(`${URL}/${id}/signature`).flush({ message: RETIRE }, { status: 410, statusText: 'Gone' });
        o.http.expectOne(`${URL}?contrat=PER-1E093D88`).flush(relu);
        o.http.expectOne(SUPPORTS).flush({
          produit: 'PER', profilValide: true, profilInvestisseur: 'EQUILIBRE', fraisContratPct: 0.7, message: null,
          supports: [support('QZ0000000990', 'Private Equity', true)],
        });
        await o.rafraichir();
        expect(texte(o.page, 'erreur-page')).toBe(RETIRE);
        expect((element(o.page, 'montant') as HTMLInputElement).value).toBe('500');
        return id;
      }

      it('« Nouvelle répartition » : montant et parts gardés, support retiré vidé et plus proposé, nouveau versement possible', async () => {
        const o = await enLibre();
        await choisir(o, 'montant', '500');
        element(o.page, 'choix-NOUVELLE')!.dispatchEvent(new Event('change'));
        await o.rafraichir();
        element(o.page, 'ajouter-ligne')!.click();
        await o.rafraichir();
        await choisir(o, 'valeur-0', '60');
        await choisir(o, 'support-1', 'QZ0000000215');
        await choisir(o, 'valeur-1', '40');
        const abandonne = await signatureRefusee(o, libre());

        const liste = element(o.page, 'support-1') as HTMLSelectElement;
        expect([...liste.options].map((option) => option.value)).toEqual(['', 'FONDS_EUROS', 'QZ0000000990']);
        expect(liste.value).toBe('');
        expect((element(o.page, 'support-0') as HTMLSelectElement).value).toBe('FONDS_EUROS');
        expect((element(o.page, 'valeur-0') as HTMLInputElement).value).toBe('60');
        expect((element(o.page, 'valeur-1') as HTMLInputElement).value).toBe('40');
        expect(continuer(o.page).disabled).toBe(true);

        await choisir(o, 'support-1', 'QZ0000000990');
        element(o.page, 'etape-montant')!.dispatchEvent(new Event('submit'));
        const suivant = o.http.expectOne(URL).request.body;
        expect(suivant.id).not.toBe(abandonne);
        expect(suivant.repartition.lignes).toEqual([{ codeSupport: 'FONDS_EUROS', valeur: 60 }, { codeSupport: 'QZ0000000990', valeur: 40 }]);
      });

      it('« Selon ma répartition actuelle » : plus proposée, avec la raison ; fonds en euros ou nouvelle répartition', async () => {
        const o = await enLibre(libre({ actuelle }));
        await choisir(o, 'montant', '500');
        await signatureRefusee(o, libre({ actuelle, actuelleIndisponible: RETIRE }));

        expect(texte(o.page, 'actuelle-indisponible')).toBe(RETIRE);
        expect(element(o.page, 'choix-ACTUELLE')).toBeNull();
        expect(element(o.page, 'choix-NOUVELLE')).not.toBeNull();
        element(o.page, 'choix-FONDS_EUROS')!.dispatchEvent(new Event('change'));
        await o.rafraichir();
        element(o.page, 'etape-montant')!.dispatchEvent(new Event('submit'));
        expect(o.http.expectOne(URL).request.body.repartition).toEqual({ choix: 'FONDS_EUROS', saisie: null, lignes: null });
      });
    });

    it('critère 10 : profil à revalider → fonds en euros seulement, catalogue non demandé', async () => {
      const o = await enLibre(libre({ profilValide: false }));
      expect(texte(o.page, 'profil-a-revalider')).toBe('Votre profil investisseur est à revalider : votre versement est placé sur le fonds en euros. Mettez à jour votre profil pour choisir vos supports.');
      expect(element(o.page, 'mettre-a-jour-profil')!.getAttribute('href')).toBe('/profil');
      expect(o.page.querySelectorAll('input[type=radio]')).toHaveLength(0);
      o.http.verify();
    });

    it('interrupteur fermé (preprod, prod) ou catalogue indisponible : pas d’étape de répartition, ou fonds en euros seul', async () => {
      const fermee = await surContrat(libre({ active: false }));
      expect(element(fermee.page, 'repartition-libre')).toBeNull();
      TestBed.resetTestingModule();
      const o = await surContrat(libre());
      o.http.expectOne(SUPPORTS).flush({}, { status: 503, statusText: 'Indisponible' });
      await o.rafraichir();
      (element(o.page, 'choix-NOUVELLE') as HTMLInputElement).dispatchEvent(new Event('change'));
      await o.rafraichir();
      expect((element(o.page, 'support-0') as HTMLSelectElement).options).toHaveLength(2);
    });
  });
});
