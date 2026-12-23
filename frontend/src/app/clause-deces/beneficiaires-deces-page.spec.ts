import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { BeneficiairesDecesPage } from './beneficiaires-deces-page';
import { ClauseASigner, ClauseContrat, ClauseVersion } from './clause';

// CU-343 (AV-14) / CU-620 (PER-33) : page « Bénéficiaires en cas de décès ». Le serveur fait tous les contrôles
// (ClausesDecesTest) ; l'écran guide la saisie et affiche les refus mot pour mot.
const URL = '/api/backend/clauses-deces';
const TEXTE = 'mon conjoint ou partenaire de Pacs, à défaut mes enfants, à défaut mes héritiers';
const ZOE = { nom: 'Martin', prenom: 'Zoé', dateNaissance: '2010-05-01', quotePartPct: 60, accepte: false };
const PAUL = { nom: 'Durand', prenom: 'Paul', dateNaissance: '2012-03-09', quotePartPct: 40, accepte: false };

const version = (modif: Partial<ClauseVersion> = {}): ClauseVersion =>
  ({ version: 1, type: 'NOMMEE', texte: null, beneficiaires: [ZOE, PAUL], debut: '2026-11-27T10:00:00+01:00', fin: null, ...modif });
const contrat = (modif: Partial<ClauseContrat> = {}): ClauseContrat => ({
  numeroContrat: 'AV-1', produit: 'AV', enVigueur: version(), historique: [], nonModifiable: null, serviceClient: null,
  clauseStandard: { version: '1', texte: TEXTE }, ...modif,
});
const demande = (modif: Partial<ClauseASigner> = {}): ClauseASigner => ({
  id: 'd1', numeroContrat: 'AV-1', type: 'STANDARD', texte: TEXTE, beneficiaires: [], statut: 'A_SIGNER', codeEnvoyeLe: null, signeLe: null, ...modif,
});

async function ouvrir(c: ClauseContrat | null = contrat()) {
  TestBed.configureTestingModule({
    imports: [BeneficiairesDecesPage],
    providers: [
      provideRouter([]), provideHttpClient(), provideHttpClientTesting(),
      { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap({ contrat: 'AV-1' }) } } },
    ],
  });
  const fixture = TestBed.createComponent(BeneficiairesDecesPage);
  const http = TestBed.inject(HttpTestingController);
  const page = fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  const el = <T extends HTMLElement>(test: string) => page.querySelector<T>(`[data-test="${test}"]`);
  const consultation = async (reponse: ClauseContrat | null) => {
    const appel = http.expectOne(`${URL}?contrat=AV-1`);
    expect(appel.request.withCredentials).toBe(true);
    if (reponse) {
      appel.flush(reponse);
    } else {
      appel.flush({ message: "Ce contrat n'est pas accessible." }, { status: 403, statusText: 'Refus' });
    }
    await rafraichir();
  };
  await consultation(c);
  const cliquer = async (test: string) => {
    el(test)!.click();
    await rafraichir();
  };
  const refuser = async (adresse: string, status: number, corps: object) => {
    http.expectOne(adresse).flush(corps, { status, statusText: 'Refus' });
    await rafraichir();
  };
  /** Clause standard choisie, code demandé ; renvoie l'identifiant de la demande. */
  const jusquAuCode = async (): Promise<string> => {
    await cliquer('modifier');
    await cliquer('clause-STANDARD');
    await cliquer('continuer');
    const envoi = http.expectOne(URL);
    envoi.flush(demande());
    await rafraichir();
    await cliquer('code');
    http.expectOne(`${URL}/${envoi.request.body.id}/code`).flush(demande({ codeEnvoyeLe: '2026-12-23T10:00:00+01:00' }));
    await rafraichir();
    return envoi.request.body.id;
  };
  const signer = async (code = '123456') => {
    const champ = page.querySelector<HTMLInputElement>('app-signature-sms input')!;
    champ.value = code;
    champ.dispatchEvent(new Event('input'));
    await rafraichir();
    el('formulaire-code')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await rafraichir();
  };
  return { http, page, el, rafraichir, consultation, cliquer, refuser, jusquAuCode, signer };
}

describe('BeneficiairesDecesPage', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('clause en vigueur avec sa date, et historique', async () => {
    const { el } = await ouvrir(contrat({
      enVigueur: version({ version: 2, debut: '2026-12-20T10:00:00+01:00' }),
      historique: [version({ type: 'STANDARD', texte: TEXTE, beneficiaires: [], fin: '2026-12-20T10:00:00+01:00' })],
    }));
    expect(el('contrat')?.textContent).toBe('Assurance vie · contrat AV-1');
    expect(el('depuis')?.textContent).toBe('20/12/2026');
    expect(el('en-vigueur')?.textContent).toContain('Zoé Martin, date de naissance : 01/05/2010, quote-part : 60 %');
    expect(el('historique')?.textContent).toContain('Du 27/11/2026 au 20/12/2026');
    expect(el('historique')?.textContent).toContain(TEXTE);
  });

  it('PER sans clause : message sur la succession et bouton pour désigner', async () => {
    const { el } = await ouvrir(contrat({ produit: 'PER', enVigueur: version({ type: 'AUCUN', beneficiaires: [] }) }));
    expect(el('contrat')?.textContent).toContain('PER');
    expect(el('en-vigueur')?.textContent).toContain('Aucun bénéficiaire désigné : le capital entrera dans votre succession');
    expect(el('modifier')?.textContent?.trim()).toBe('Désigner mes bénéficiaires');
    expect(el('historique')).toBeNull();
  });

  it('modification : clause envoyée avec la version vue, texte complet avant la signature, puis confirmation', async () => {
    const { http, el, jusquAuCode, signer, rafraichir, cliquer, consultation } = await ouvrir();
    const id = await jusquAuCode();
    expect(el('recapitulatif')?.textContent).toContain(TEXTE);
    expect(el('message')?.textContent).toContain('code vous a été envoyé');
    await signer();
    const signature = http.expectOne(`${URL}/${id}/signature`);
    expect(signature.request.body).toEqual({ code: '123456' });
    signature.flush(demande({ statut: 'SIGNE', signeLe: '2026-12-23T10:01:00+01:00' }));
    await rafraichir();
    expect(el('confirmation')?.textContent).toContain('en vigueur depuis le 23/12/2026');
    await cliquer('voir');
    await consultation(contrat());
    expect(el('en-vigueur')).not.toBeNull();
  });

  it('personnes nommées : 100 % exigés, 10 au plus, corps envoyé', async () => {
    const { http, page, el, cliquer, rafraichir, refuser } = await ouvrir();
    await cliquer('modifier');
    const parts = () => [...page.querySelectorAll<HTMLInputElement>('[data-test="beneficiaire"] input[inputmode="decimal"]')];
    parts()[1].value = '30';
    parts()[1].dispatchEvent(new Event('input'));
    await rafraichir();
    expect(el('quotes-parts')?.textContent).toBe('Les quotes-parts doivent totaliser 100 %');
    expect(el<HTMLButtonElement>('continuer')!.disabled).toBe(true);
    parts()[0].value = '70';
    parts()[0].dispatchEvent(new Event('input'));
    await rafraichir();
    await cliquer('continuer');
    const envoi = http.expectOne(URL);
    expect(envoi.request.body).toMatchObject({ numeroContrat: 'AV-1', versionVue: 1, type: 'NOMMEE', beneficiaires: [
      { nom: 'Martin', prenom: 'Zoé', dateNaissance: '2010-05-01', quotePartPct: 70 },
      { nom: 'Durand', prenom: 'Paul', dateNaissance: '2012-03-09', quotePartPct: 30 },
    ] });
    envoi.flush({ message: 'Une même personne est désignée deux fois.' }, { status: 400, statusText: 'Refus' });
    await rafraichir();
    expect(el('erreur-saisie')?.textContent).toContain('désignée deux fois');
    await cliquer('continuer');
    await refuser(URL, 500, {});
    expect(el('erreur-saisie')?.textContent).toContain('n’a pas pu être enregistrée');

    for (let i = 0; i < 9; i++) {
      await cliquer('ajouter');
    }
    expect(parts()).toHaveLength(10);
    expect(el('maximum')).not.toBeNull();
    await cliquer('annuler');
    expect(el('en-vigueur')).not.toBeNull();
  });

  it('un refus du serveur disparaît dès que la cliente change son choix, une personne, ou le nombre de personnes', async () => {
    const { page, el, cliquer, refuser, rafraichir } = await ouvrir();
    await cliquer('modifier');
    const saisirNom = async () => {
      const nom = page.querySelector<HTMLInputElement>('[data-test="beneficiaire"] input')!;
      nom.value = 'Lefèvre';
      nom.dispatchEvent(new Event('input'));
      await rafraichir();
    };
    const retirer = async () => {
      page.querySelector<HTMLButtonElement>('[data-test="beneficiaire"] button')!.click();
      await rafraichir();
    };
    for (const changement of [saisirNom, () => cliquer('ajouter'), retirer, () => cliquer('clause-AUCUN')]) {
      await cliquer('annuler');
      await cliquer('modifier');
      await cliquer('continuer');
      await refuser(URL, 409, { message: 'Cette clause est déjà celle de votre contrat' });
      expect(el('erreur-saisie')?.textContent).toContain('déjà celle de votre contrat');
      await changement();
      expect(el('erreur-saisie')).toBeNull();
    }
  });

  it('message d’un code expiré ou faux : effacé à la modification suivante', async () => {
    const { page, el, cliquer, jusquAuCode, signer, refuser, rafraichir } = await ouvrir();
    const id = await jusquAuCode();
    await signer('000000');
    await refuser(`${URL}/${id}/signature`, 400, { message: 'Code incorrect' });
    page.querySelector('app-signature-sms input')!.dispatchEvent(new Event('input', { bubbles: true }));
    await rafraichir();
    expect(page.textContent).not.toContain('Code incorrect');
    await signer();
    await refuser(`${URL}/${id}/signature`, 410, { message: 'Code expiré' });
    expect(el('erreur')?.textContent).toBe('Code expiré');
    await cliquer('clause-AUCUN');
    expect(el('erreur')).toBeNull();
  });

  it('code faux : message sous le code, même demande', async () => {
    const { jusquAuCode, signer, refuser, page, el } = await ouvrir();
    const id = await jusquAuCode();
    await signer('000000');
    await refuser(`${URL}/${id}/signature`, 400, { message: 'Code incorrect' });
    expect(page.querySelector('app-signature-sms')?.textContent).toContain('Code incorrect');
    expect(el('recapitulatif')).not.toBeNull();
  });

  for (const [cas, statut] of [['code expiré', 410], ['trois codes faux', 423]] as const) {
    it(`Précision 1, ${cas} : la saisie reste affichée, nouvelle demande, rien dans le navigateur`, async () => {
      const { http, el, cliquer, page, jusquAuCode, signer, refuser, rafraichir } = await ouvrir();
      await cliquer('modifier');
      const nom = page.querySelector<HTMLInputElement>('[data-test="beneficiaire"] input')!;
      nom.value = 'Lefèvre';
      nom.dispatchEvent(new Event('input'));
      await rafraichir();
      await cliquer('annuler');
      const id = await jusquAuCode();
      await signer();
      await refuser(`${URL}/${id}/signature`, statut, { message: 'Refus du serveur' });
      expect(el('erreur')?.textContent).toBe('Refus du serveur');
      expect(el<HTMLInputElement>('clause-STANDARD')!.checked).toBe(true);
      await cliquer('continuer');
      const envoi = http.expectOne(URL);
      expect(envoi.request.body.id).not.toBe(id);
      envoi.flush(demande());
      expect(JSON.stringify({ ...localStorage, ...sessionStorage })).not.toMatch(/Martin|Lefèvre|2010-05-01/);
    });
  }

  it('Précision 1 : les personnes nommées ne sont pas à ressaisir après un code expiré', async () => {
    const { http, el, cliquer, page, refuser, rafraichir } = await ouvrir();
    await cliquer('modifier');
    const nom = page.querySelector<HTMLInputElement>('[data-test="beneficiaire"] input')!;
    nom.value = 'Lefèvre';
    nom.dispatchEvent(new Event('input'));
    await rafraichir();
    await cliquer('continuer');
    const envoi = http.expectOne(URL);
    envoi.flush(demande({ type: 'NOMMEE', texte: null, beneficiaires: envoi.request.body.beneficiaires }));
    await rafraichir();
    expect(el('recapitulatif')?.textContent).toContain('Zoé Lefèvre');
    await cliquer('code');
    await refuser(`${URL}/${envoi.request.body.id}/code`, 410, { message: 'Code expiré' });
    expect(page.querySelector<HTMLInputElement>('[data-test="beneficiaire"] input')!.value).toBe('Lefèvre');
  });

  it('Règle 12, deux onglets : signature refusée, clause à jour réaffichée avec le message', async () => {
    const { el, jusquAuCode, signer, refuser, consultation } = await ouvrir();
    const id = await jusquAuCode();
    await signer();
    await refuser(`${URL}/${id}/signature`, 409, { message: 'La clause de votre contrat a changé', termine: true });
    await consultation(contrat({ enVigueur: version({ version: 2, type: 'AUCUN', beneficiaires: [] }) }));
    expect(el('erreur')?.textContent).toContain('a changé');
    expect(el('en-vigueur')?.textContent).toContain('Aucun bénéficiaire désigné');
  });

  it('clause acceptée : visible, motif et service client, sans bouton pour modifier', async () => {
    const { el } = await ouvrir(contrat({
      enVigueur: version({ beneficiaires: [{ ...ZOE, quotePartPct: 100, accepte: true }] }),
      nonModifiable: 'Un bénéficiaire a accepté cette clause', serviceClient: '01 23 45 67 89',
    }));
    expect(el('en-vigueur')?.textContent).toContain('a accepté');
    expect(el('non-modifiable')?.textContent).toContain('Un bénéficiaire a accepté cette clause');
    expect(el('non-modifiable')?.textContent).toContain('01 23 45 67 89');
    expect(el('modifier')).toBeNull();
  });

  it('contrat refusé : message du serveur et « Réessayer »', async () => {
    const { el, cliquer, consultation } = await ouvrir(null);
    expect(el('erreur')?.textContent).toBe("Ce contrat n'est pas accessible.");
    await cliquer('reessayer');
    await consultation(contrat());
    expect(el('erreur')).toBeNull();
    expect(el('en-vigueur')).not.toBeNull();
  });
});
