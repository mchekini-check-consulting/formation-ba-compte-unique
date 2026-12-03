import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { PreparationVersement, VersementLibre } from './versement-libre';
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
    expect(corps).toEqual({ id: expect.any(String), numeroContrat: 'AV-1A2B3C4D', montant: 1000 });
    expect(texte(page, 'recap-montant')).toContain('1\u00A0000,00\u00A0€');
    expect(texte(page, 'recap-compte')).toBe('Compte courant Hi-Tech Bank FR76 **** 1234');
    expect(texte(page, 'recap-date')).toBe('03/12/2026');
    expect(texte(page, 'sans-frais')).toBe('Sans frais');
    expect(texte(page, 'non-deductible')).toBe('Non déductible du revenu');
    const lignes = [...page.querySelectorAll('[data-test="repartition"] tbody tr')].map((tr) => [...tr.querySelectorAll('td')].map((td) => td.textContent!.replace(/[ \t\n]+/g, ' ').trim()));
    expect(lignes).toEqual([['Fonds en euros', '600,00\u00A0€'], ['Patrimoine Dynamique', '320,00\u00A0€'], ['Private Equity non coté', '80,00\u00A0€']]);
    expect(page.querySelector('[data-test="formulaire-code"]')).toBeNull();
  });

  it('PER : aucune mention de déductibilité (PER-08 et PER-25 à venir), « Sans frais » affiché', async () => {
    const { page } = await auRecapitulatif(versement({ produit: 'PER', numeroContrat: 'PER-1', nonDeductible: false }));
    expect(element(page, 'non-deductible')).toBeNull();
    expect(page.textContent).not.toContain('déductible');
    expect(texte(page, 'sans-frais')).toBe('Sans frais');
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
    expect(saisie.request.body).toEqual({ id, numeroContrat: 'AV-1A2B3C4D', montant: 500 });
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

  it('Action rapide « Verser » (sans contrat) : choix parmi les contrats de la cliente ; aucun contrat : message', async () => {
    const { page, http, rafraichir } = await ouvrir({});
    http.expectOne('/api/backend/gestion/contrats').flush([
      { produit: 'PER', numeroContrat: 'PER-1E093D88', ouvertLe: '2026-11-27T22:30:00Z', mode: 'LIBRE', profil: 'EQUILIBRE' },
      { produit: 'AV', numeroContrat: 'AV-1A2B3C4D', ouvertLe: '2026-11-27T22:30:00Z', mode: 'PILOTEE', profil: 'DYNAMIQUE' },
    ]);
    await rafraichir();
    const liens = [...page.querySelectorAll('[data-test="choix-contrat"] a')];
    expect(liens.map((a) => a.textContent?.trim())).toEqual(['PER · PER-1E093D88', 'Assurance vie · AV-1A2B3C4D']);
    expect(liens[1].getAttribute('href')).toBe('/versement-libre?contrat=AV-1A2B3C4D');
    TestBed.resetTestingModule();

    const vide = await ouvrir({});
    vide.http.expectOne('/api/backend/gestion/contrats').flush([]);
    await vide.rafraichir();
    expect(texte(vide.page, 'aucun-contrat')).toBe('Vous n\'avez pas encore de PER ni d\'assurance vie.');
    TestBed.resetTestingModule();

    const erreur = await ouvrir({});
    erreur.http.expectOne('/api/backend/gestion/contrats').flush(null, { status: 500, statusText: 'Erreur' });
    await erreur.rafraichir();
    expect(texte(erreur.page, 'erreur-page')).toBe('Votre demande n’a pas pu être enregistrée. Réessayez.');
  });

  it('Gestion libre : récapitulatif « gestion libre », 100 % fonds en euros', async () => {
    const { page } = await auRecapitulatif(versement({
      mode: 'LIBRE', repartition: [{ codeSupport: 'FONDS_EUROS', nom: 'Fonds en euros', montant: 1000, nonCote: false }], partNonCotee: 0,
    }));
    expect(texte(page, 'recapitulatif')).toContain('gestion libre');
    expect(page.querySelectorAll('[data-test="repartition"] tbody tr')).toHaveLength(1);
  });
});
