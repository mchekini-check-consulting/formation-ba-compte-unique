import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import { ImportAvis } from './import-avis';
import { SituationFiscale } from './fiscalite';
import { PLAFOND_ELEVE, SituationFiscalePage } from './situation-fiscale-page';

const URL = '/api/backend/situation-fiscale';
const INFORMATION = 'Ces montants sont une estimation. La déduction n’est pas automatique : c’est vous qui la déclarez sur votre déclaration de revenus. Le plafond restant ne tient compte que de vos versements chez Hi-Tech Bank.';
const MESSAGE_PLAFOND = 'Saisissez le montant indiqué sur votre avis d\'imposition';

function situation(modif: Partial<SituationFiscale> = {}): SituationFiscale {
  return {
    enVigueur: { plafondEuros: 5000, anneePlafond: 2026, tmi: 11, saisieLe: '2026-12-04T14:00:00+01:00', origine: 'SAISIE' },
    historique: [
      { plafondEuros: 5000, anneePlafond: 2026, tmi: 11, saisieLe: '2026-12-04T14:00:00+01:00', origine: 'SAISIE' },
      { plafondEuros: 4000, anneePlafond: 2025, tmi: 11, saisieLe: '2026-01-10T09:00:00Z', origine: 'QUESTIONNAIRE' },
    ],
    annee: 2026,
    versements: [{ dateEncaissement: '2026-12-02', numeroContrat: 'PER-1', montant: 3000, partDeductible: 3000, partNonDeductible: 0 }],
    totalDeductible: 3000, plafondRestant: 2000, economieEstimee: 330, message: null, information: INFORMATION, ...modif,
  };
}

async function ouvrir() {
  TestBed.configureTestingModule({
    imports: [SituationFiscalePage],
    providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
  });
  const fixture = TestBed.createComponent(SituationFiscalePage);
  const http = TestBed.inject(HttpTestingController);
  const page = fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  await rafraichir();
  return { http, page, rafraichir, fixture };
}

async function chargee(s: SituationFiscale = situation()) {
  const o = await ouvrir();
  const demande = o.http.expectOne(URL);
  expect(demande.request.withCredentials).toBe(true);
  demande.flush(s);
  await o.rafraichir();
  return o;
}

const element = (page: HTMLElement, test: string) => page.querySelector<HTMLElement>(`[data-test="${test}"]`);
const texte = (page: HTMLElement, test: string) => element(page, test)?.textContent?.replace(/[ \t\n]+/g, ' ').trim();

function choisir(select: HTMLSelectElement, valeur: string) {
  select.value = valeur;
  select.dispatchEvent(new Event('change'));
}

function saisir(champ: HTMLInputElement, valeur: string) {
  champ.value = valeur;
  champ.dispatchEvent(new Event('input'));
}

describe('SituationFiscalePage (PER-08, CU-315)', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('situation en vigueur datée, versements PER de l’année, plafond restant et économie estimée libellés « estimation »', async () => {
    const { page } = await chargee();
    expect(texte(page, 'plafond')).toBe('5 000,00 €');
    expect(texte(page, 'annee-plafond')).toBe('2026');
    expect(texte(page, 'tmi')).toBe('11 %');
    expect(texte(page, 'date-saisie')).toBe('04/12/2026');
    const cellules = [...page.querySelectorAll('[data-test="versements"] tbody td')].map((c) => c.textContent?.trim());
    expect(cellules).toEqual(['02/12/2026', 'PER-1', '3 000,00 €', '3 000,00 €', '0,00 €']);
    expect(texte(page, 'total-deductible')).toBe('3 000,00 €');
    expect(texte(page, 'plafond-restant')).toBe('2 000,00 €');
    expect(texte(page, 'economie')).toBe('330,00 €');
    expect(page.textContent).toContain('Économie d\'impôt estimée (estimation)');
    expect(texte(page, 'information-fiscale')).toBe(INFORMATION);
  });

  it('CU-569 : versement remboursé : montant d’origine, mention sous le montant, parts après remboursement ; pas de colonne en plus', async () => {
    const versement = { dateEncaissement: '2026-12-02', numeroContrat: 'PER-1', montant: 3000, partDeductible: 0, partNonDeductible: 0 };
    const { page } = await chargee(situation({ versements: [
      { ...versement, montantRembourse: 3000 },
      { ...versement, montantRembourse: 400, partDeductible: 2600 },
      { ...versement, montantRembourse: 0, partDeductible: 3000 },
    ] }));
    const lignes = [...page.querySelectorAll('[data-test="versements"] tbody tr')].map((l) =>
      [...l.querySelectorAll('td')].map((c) => c.textContent?.replace(/\s+/g, ' ').trim()));
    expect(lignes.map((l) => l.slice(2))).toEqual([
      ['3 000,00 € Remboursé', '0,00 €', '0,00 €'],
      ['3 000,00 € Remboursé en partie : 400,00 €', '2 600,00 €', '0,00 €'],
      ['3 000,00 €', '3 000,00 €', '0,00 €'],
    ]);
  });

  it('décision C : libellé du champ année ; années proposées : celle de l’avis en cours et la précédente', async () => {
    const { page } = await chargee();
    expect(page.querySelector('label[for="annee"]')?.textContent).toContain(
      'Année des versements concernés (sur votre avis : « plafond pour les cotisations versées en … »)');
    const annees = [...page.querySelectorAll<HTMLOptionElement>('#annee option')].map((o) => o.value);
    expect(annees).toEqual(['', '2026', '2025']);
    expect(page.querySelector('label[for="plafond"]')?.textContent).toContain('il peut dépasser 37 680 €');
  });

  it('critère 4 : la TMI passe de 11 % à 30 % → économie recalculée, ancienne TMI conservée dans l’historique', async () => {
    const { page, http, rafraichir } = await chargee();
    choisir(page.querySelector<HTMLSelectElement>('#tmi')!, '30');
    element(page, 'formulaire')!.dispatchEvent(new Event('submit'));
    const envoi = http.expectOne({ method: 'POST', url: URL });
    expect(envoi.request.body).toEqual({ plafondEuros: '5000', anneePlafond: 2026, tmi: 30 });
    const apres = situation({ economieEstimee: 900 });
    apres.enVigueur = { ...apres.enVigueur!, tmi: 30 };
    apres.historique = [apres.enVigueur, ...apres.historique];
    envoi.flush(apres);
    await rafraichir();
    expect(texte(page, 'economie')).toBe('900,00 €');
    expect(texte(page, 'tmi')).toBe('30 %');
    expect(texte(page, 'historique')).toContain('30 %');
    expect(texte(page, 'historique')).toContain('11 %');
    expect(texte(page, 'historique')).toContain('Questionnaire investisseur');
    expect(texte(page, 'enregistre')).toContain('L’ancienne valeur est conservée dans l’historique.');
  });

  it('critère 5 : plafond de 52 000 € envoyé tel que saisi', async () => {
    const { page, http, rafraichir } = await chargee();
    saisir(page.querySelector<HTMLInputElement>('#plafond')!, '52 000');
    await rafraichir();
    element(page, 'formulaire')!.dispatchEvent(new Event('submit'));
    const envoi = http.expectOne({ method: 'POST', url: URL });
    expect(envoi.request.body.plafondEuros).toBe('52 000');
    envoi.flush(situation({ enVigueur: { plafondEuros: 52000, anneePlafond: 2026, tmi: 11, saisieLe: '2026-12-04T15:00:00+01:00', origine: 'SAISIE' } }));
    await rafraichir();
    expect(texte(page, 'plafond')).toBe('52 000,00 €');
  });

  it('recette PO 04/12 : au-dessus de 100 000 €, avertissement non bloquant ; 100 000 € ou moins, aucun message', async () => {
    const { page, http, rafraichir } = await chargee();
    expect(element(page, 'avertissement-plafond')).toBeNull();
    saisir(page.querySelector<HTMLInputElement>('#plafond')!, '100 000');
    await rafraichir();
    expect(element(page, 'avertissement-plafond')).toBeNull();
    expect(page.querySelector('#plafond')?.getAttribute('aria-describedby')).toBeNull();
    saisir(page.querySelector<HTMLInputElement>('#plafond')!, '150 000');
    await rafraichir();
    expect(page.querySelector('#plafond')?.getAttribute('aria-describedby')).toBe('plafond-eleve');
    expect(element(page, 'avertissement-plafond')?.id).toBe('plafond-eleve');
    expect(texte(page, 'avertissement-plafond')).toBe("Ce montant semble élevé. Vérifiez le plafond indiqué sur votre avis d'imposition.");
    expect(PLAFOND_ELEVE).toBe("Ce montant semble élevé. Vérifiez le plafond indiqué sur votre avis d'imposition.");
    // Non bloquant : l'enregistrement part et réussit.
    expect((element(page, 'enregistrer') as HTMLButtonElement).disabled).toBe(false);
    element(page, 'formulaire')!.dispatchEvent(new Event('submit'));
    const envoi = http.expectOne({ method: 'POST', url: URL });
    expect(envoi.request.body.plafondEuros).toBe('150 000');
    envoi.flush(situation({ enVigueur: { plafondEuros: 150000, anneePlafond: 2026, tmi: 11, saisieLe: '2026-12-04T17:00:00+01:00', origine: 'SAISIE' } }));
    await rafraichir();
    expect(texte(page, 'plafond')).toBe('150 000,00 €');
    expect(texte(page, 'avertissement-plafond')).toContain('Ce montant semble élevé.');
    saisir(page.querySelector<HTMLInputElement>('#plafond')!, '100 000');
    await rafraichir();
    expect(element(page, 'avertissement-plafond')).toBeNull();
    expect(page.querySelector('#plafond')?.getAttribute('aria-describedby')).toBeNull();
    saisir(page.querySelector<HTMLInputElement>('#plafond')!, 'abc');
    await rafraichir();
    expect(element(page, 'avertissement-plafond')).toBeNull();
  });

  it('critère 6 : plafond négatif ou non numérique → message du serveur sous le champ, champ signalé invalide', async () => {
    const { page, http, rafraichir } = await chargee();
    saisir(page.querySelector<HTMLInputElement>('#plafond')!, 'abc');
    await rafraichir();
    element(page, 'formulaire')!.dispatchEvent(new Event('submit'));
    http.expectOne({ method: 'POST', url: URL }).flush(
      { message: MESSAGE_PLAFOND, champs: { plafondEuros: MESSAGE_PLAFOND } }, { status: 400, statusText: 'Bad Request' });
    await rafraichir();
    expect(element(page, 'erreur-plafond')?.textContent?.trim()).toBe(MESSAGE_PLAFOND);
    expect(page.querySelector('#plafond')?.getAttribute('aria-invalid')).toBe('true');
    expect(page.querySelector('#plafond')?.getAttribute('aria-describedby')).toBe('plafond-erreur');
    expect(texte(page, 'plafond')).toBe('5 000,00 €');
  });

  it('critère 7 : rien de saisi → invitation et message du serveur ; aucun historique', async () => {
    const { page } = await chargee(situation({
      enVigueur: null, historique: [], versements: [], totalDeductible: 0, plafondRestant: null, economieEstimee: 0,
      message: 'Vous n\'avez pas saisi votre plafond d\'épargne retraite : la part déductible est nulle.',
    }));
    expect(element(page, 'sans-situation')).not.toBeNull();
    expect(texte(page, 'message-fiscal')).toContain('la part déductible est nulle');
    expect(element(page, 'aucun-versement')).not.toBeNull();
    expect(element(page, 'plafond-restant')).toBeNull();
    expect(element(page, 'historique')).toBeNull();
  });

  it('erreur au chargement ou interrupteur désactivé (409) : message et « Réessayer » seulement', async () => {
    const { page, http, rafraichir } = await ouvrir();
    http.expectOne(URL).flush({ message: 'La situation fiscale sera bientôt disponible.' }, { status: 409, statusText: 'Conflict' });
    await rafraichir();
    expect(texte(page, 'erreur-page')).toBe('La situation fiscale sera bientôt disponible.');
    expect(element(page, 'formulaire')).toBeNull();
    element(page, 'reessayer')!.click();
    http.expectOne(URL).flush(situation());
    await rafraichir();
    expect(element(page, 'formulaire')).not.toBeNull();
  });

  it('CU-576 : situation illisible (erreur du serveur) : message, aucun historique, puis tout l’historique après « Réessayer »', async () => {
    const { page, http, rafraichir } = await ouvrir();
    http.expectOne(URL).flush(null, { status: 500, statusText: 'Erreur' });
    await rafraichir();
    expect(texte(page, 'erreur-page')).toBe('Votre situation fiscale n’a pas pu être chargée. Réessayez.');
    expect(element(page, 'historique')).toBeNull();
    element(page, 'reessayer')!.click();
    http.expectOne(URL).flush(situation());
    await rafraichir();
    expect(element(page, 'historique')).not.toBeNull();
    expect(element(page, 'erreur-page')).toBeNull();
  });

  it('erreur sans message à l’enregistrement : message général en haut du formulaire', async () => {
    const { page, http, rafraichir } = await chargee();
    element(page, 'formulaire')!.dispatchEvent(new Event('submit'));
    http.expectOne({ method: 'POST', url: URL }).flush(null, { status: 500, statusText: 'Server Error' });
    await rafraichir();
    expect(texte(page, 'erreur-page')).toBe('Votre situation fiscale n’a pas pu être enregistrée. Réessayez.');
  });

  it('CU-545 : ouverte depuis « Mon profil » (?import=avis) : le choix du fichier reçoit le curseur', async () => {
    const ouvrirImport = vi.spyOn(ImportAvis.prototype, 'ouvrir');
    TestBed.overrideProvider(ActivatedRoute, { useValue: { snapshot: { queryParamMap: convertToParamMap({ import: 'avis' }) } } });
    await chargee();
    await new Promise((r) => setTimeout(r));
    expect(ouvrirImport).toHaveBeenCalledTimes(1);
    ouvrirImport.mockRestore();
  });

  it.each([[{ import: 'avis' }, '/profil'], [{ import: 'avis', produit: 'PER' }, '/profil?produit=PER'], [{ import: 'avis', produit: 'AV' }, '/profil?produit=AV'],
    [{ import: 'avis', produit: 'AUTRE' }, '/profil'], [{}, null]])('CU-570 : « Revenir à mon profil » après un import lancé depuis le profil (%o)', async (parametres, lien) => {
    TestBed.overrideProvider(ActivatedRoute, { useValue: { snapshot: { queryParamMap: convertToParamMap(parametres) } } });
    const { page, fixture, rafraichir } = await chargee();
    expect(element(page, 'retour-profil')).toBeNull();
    fixture.debugElement.query(By.directive(ImportAvis)).componentInstance.enregistre.emit(situation());
    await rafraichir();
    expect(element(page, 'retour-profil')?.getAttribute('href') ?? null).toBe(lien);
  });

  it('CU-576 : « En vigueur » sur la ligne de l’avis, même après un questionnaire plus récent ; valeur manquante : « — »', async () => {
    const avis = { id: 3, plafondEuros: 4710, anneePlafond: 2026, tmi: 30, saisieLe: '2026-12-11T10:00:00+01:00', origine: 'AVIS_IMPOSITION' as const };
    const questionnaire = { ...avis, id: null, origine: 'QUESTIONNAIRE' as const };
    const { page } = await chargee(situation({
      enVigueur: avis,
      historique: [{ ...questionnaire, plafondEuros: 9000, saisieLe: '2026-12-12T10:00:00+01:00' }, avis, { ...questionnaire, anneePlafond: null, tmi: null }],
    }));
    const lignes = [...page.querySelectorAll('[data-test="historique"] tbody tr')].map((l) => l.textContent!);
    expect(lignes.map((l) => l.includes('En vigueur'))).toEqual([false, true, false]);
    expect(lignes[2]).not.toMatch(/null|%/);
    expect(lignes[2]).toContain('—');
  });

  it('CU-576 : questionnaires seuls, le plus récent est « En vigueur » ; sans valeur en vigueur, aucune mention', async () => {
    const q = (plafondEuros: number, saisieLe: string) => ({ id: null, plafondEuros, anneePlafond: 2026, tmi: 30, saisieLe, origine: 'QUESTIONNAIRE' as const });
    // Versions identiques regroupées : la ligne porte la date la plus ancienne, pas celle de la valeur en vigueur.
    const historique = [q(5000, '2026-11-25T10:00:00+01:00'), q(4000, '2026-11-20T10:00:00+01:00')];
    for (const [enVigueur, attendu] of [[q(5000, '2026-11-29T10:00:00+01:00'), [true, false]], [null, [false, false]]] as const) {
      TestBed.resetTestingModule();
      const { page } = await chargee(situation({ enVigueur, historique }));
      expect([...page.querySelectorAll('[data-test="historique"] tbody tr')].map((l) => l.textContent!.includes('En vigueur'))).toEqual(attendu);
    }
  });

  it('CU-545 : carte d’import en haut de la page ; origine « avis d’imposition » (texte ou image) dans l’historique', async () => {
    const avis = { plafondEuros: 4710, anneePlafond: 2026, tmi: 30, saisieLe: '2026-12-11T10:00:00+01:00', origine: 'AVIS_IMPOSITION' as const };
    const { page } = await chargee(situation({
      enVigueur: { ...avis, methode: 'TEXTE' },
      historique: [{ ...avis, methode: 'TEXTE' }, { ...avis, methode: 'OCR' }, situation().historique[0]],
    }));
    expect(element(page, 'import-avis')).not.toBeNull();
    expect(texte(page, 'date-saisie')).toBe('11/12/2026 (avis d’imposition)');
    const origines = [...page.querySelectorAll('[data-test="historique"] tbody tr td:last-child')].map((c) => c.textContent?.trim());
    expect(origines).toEqual(['Avis d’imposition (texte)', 'Avis d’imposition (image)', 'Saisie']);
  });
});
