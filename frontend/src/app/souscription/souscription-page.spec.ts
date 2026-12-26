import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import { EstimationFiscale } from '../fiscalite/fiscalite';
import { DOCUMENTS_NON_LUS, ESTIMATION_CHANGEE, EtatSouscription, GESTION_CHANGEE, GestionChoisie, Produit } from './souscription';
import { SouscriptionPage, lireMontant } from './souscription-page';
import { SaisiesEnCours } from '../session/saisies-en-cours';
import { BrouillonSouscription } from '../tunnel/brouillon';
import { effacerSimulation, garderSimulation, lireSimulation } from '../simulateur-av/simulateur-av';
import { effacerSimulationPer, garderSimulationPer, lireSimulationPer } from '../simulateur-per/simulateur-per';

const URL = '/api/backend/souscriptions';

function etat(modif: Partial<EtatSouscription> = {}): EtatSouscription {
  return {
    produit: 'PER',
    profil: 'VALIDE',
    etape: 'VERSEMENT',
    minimum: 100,
    montant: null,
    origineFonds: null,
    originePrecision: null,
    beneficiaires: [],
    codeEnvoyeLe: null,
    bloqueeJusquAu: null,
    numeroContrat: null,
    documentsLus: true,
    profilGestionParDefaut: null,
    ...modif,
  };
}

const enSignature = (modif: Partial<EtatSouscription> = {}) =>
  etat({ etape: 'SIGNATURE', montant: 500, origineFonds: 'REVENUS', ...modif });

async function ouvrirPage(reponse: EtatSouscription | null, produit: Produit = 'PER', cliente = 'CLIENTE1') {
  TestBed.configureTestingModule({
    imports: [SouscriptionPage],
    providers: [
      provideRouter([]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap({ produit }) } } },
    ],
  });
  TestBed.inject(SaisiesEnCours).sessionOuverte(cliente);
  const fixture = TestBed.createComponent(SouscriptionPage);
  const http = TestBed.inject(HttpTestingController);
  const base = `${URL}/${produit.toLowerCase()}`;
  const demande = http.expectOne(base);
  expect(demande.request.withCredentials).toBe(true);
  if (reponse) {
    demande.flush(reponse);
  } else {
    demande.flush(null, { status: 503, statusText: 'Indisponible' });
  }
  fixture.detectChanges();
  await fixture.whenStable();
  // Lot 3 / lot 5 : interrupteurs des boutons « Bientôt » du tunnel (conseiller, versements programmés).
  const interrupteurs = () => http.match('/api/backend/fonctionnalites').forEach((r) => r.flush({}));
  interrupteurs();
  const page = fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
    interrupteurs();
  };
  return { http, page, rafraichir, base };
}

function saisir(champ: HTMLInputElement, valeur: string) {
  champ.value = valeur;
  champ.dispatchEvent(new Event('input'));
}

const bouton = (page: HTMLElement, test: string) => page.querySelector<HTMLButtonElement>(`[data-test="${test}"]`)!;
const champ = (page: HTMLElement, test: string) => page.querySelector<HTMLInputElement>(`[data-test="${test}"]`)!;

const STANDARD = { version: '1', texte: 'mon conjoint ou partenaire de Pacs, à défaut mes enfants, à défaut mes héritiers' };

describe('lireMontant', () => {
  it('lit les montants en euros (virgule, espaces) et refuse le reste', () => {
    expect(lireMontant('1 000,50')).toBe(1000.5);
    expect(lireMontant('100')).toBe(100);
    expect(lireMontant('12,345')).toBeNaN();
    expect(lireMontant('abc')).toBeNaN();
  });
});

describe('SouscriptionPage (CU-312, CU-330)', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('backend indisponible : message compréhensible', async () => {
    const { page } = await ouvrirPage(null);
    expect(page.querySelector('[role="alert"]')?.textContent).toContain('momentanément indisponible');
  });

  it('profil à revalider (adresse tapée) : redirigée vers le questionnaire (CU-10), sans formulaire', async () => {
    const navigate = vi.spyOn(Router.prototype, 'navigate').mockResolvedValue(true);
    const { page } = await ouvrirPage(etat({ profil: 'A_REVALIDER', documentsLus: false }));
    expect(navigate).toHaveBeenCalledWith(['/profil'], { replaceUrl: true });
    expect(page.querySelector('[data-test="versement"]')).toBeNull();
    navigate.mockRestore();
  });

  it('documents pas lus (adresse tapée) : retour à Découvrir du même produit (PER-02, AV-02)', async () => {
    const navigate = vi.spyOn(Router.prototype, 'navigate').mockResolvedValue(true);
    const { page } = await ouvrirPage(etat({ produit: 'AV', documentsLus: false }), 'AV');
    expect(navigate).toHaveBeenCalledWith(['/decouvrir'], { queryParams: { produit: 'AV' }, replaceUrl: true });
    expect(page.querySelector('[data-test="versement"]')).toBeNull();
    navigate.mockRestore();
  });

  it('PER : « Continuer » désactivé sous 100 € (avec le message), sans origine, ou « autre » sans précision ; pas de clause', async () => {
    const { http, page, rafraichir, base } = await ouvrirPage(etat());
    expect(page.querySelector('h1')?.textContent).toBe('Souscrire mon PER');
    expect(page.querySelector('[data-test="clause"]')).toBeNull();
    saisir(champ(page, 'montant'), '99,99');
    await rafraichir();
    expect(page.querySelector('[data-test="minimum"]')?.textContent).toBe('Le premier versement minimum est de 100 €');
    expect(bouton(page, 'continuer').disabled).toBe(true);

    saisir(champ(page, 'montant'), '500');
    await rafraichir();
    expect(page.querySelector('[data-test="minimum"]')).toBeNull();
    expect(bouton(page, 'continuer').disabled).toBe(true);

    page.querySelector<HTMLInputElement>('input[name="origine"][value="AUTRE"]')!.click();
    await rafraichir();
    expect(bouton(page, 'continuer').disabled).toBe(true);
    saisir(champ(page, 'precision'), 'Prime');
    await rafraichir();
    expect(bouton(page, 'continuer').disabled).toBe(false);

    page.querySelector<HTMLFormElement>('[data-test="versement"]')!.dispatchEvent(new Event('submit'));
    const envoi = http.expectOne(`${base}/versement`);
    expect(envoi.request.body).toEqual({ montant: 500, origineFonds: 'AUTRE', originePrecision: 'Prime', typeClause: null, beneficiaires: [] });
    envoi.flush(enSignature({ origineFonds: 'AUTRE', originePrecision: 'Prime' }));
    await rafraichir();
    expect(page.querySelector('[data-test="signature"]')?.textContent).toContain('Autre : Prime');
  });

  it('AV : message du versement initial sous 100 €, quotes-parts à 100 % obligatoires, clause envoyée', async () => {
    const { http, page, rafraichir, base } = await ouvrirPage(etat({ produit: 'AV' }), 'AV');
    expect(page.querySelector('h1')?.textContent).toBe('Souscrire mon assurance vie');
    expect(page.querySelector('[data-test="clause"]')?.textContent).toContain('entrera dans votre succession');
    saisir(champ(page, 'montant'), '50');
    await rafraichir();
    expect(page.querySelector('[data-test="minimum"]')?.textContent).toBe('Le versement initial minimum est de 100 €');
    saisir(champ(page, 'montant'), '1 000');
    page.querySelector<HTMLInputElement>('input[name="origine"][value="EPARGNE"]')!.click();

    bouton(page, 'ajouter').click();
    bouton(page, 'ajouter').click();
    await rafraichir();
    const lignes = page.querySelectorAll<HTMLElement>('[data-test="beneficiaire"]');
    const remplir = (ligne: HTMLElement, nom: string, date: string, part: string) => {
      const [n, p, d, q] = Array.from(ligne.querySelectorAll<HTMLInputElement>('input'));
      saisir(n, nom);
      saisir(p, 'Léa');
      saisir(d, date);
      saisir(q, part);
    };
    remplir(lignes[0], 'Martin', '2010-05-01', '60');
    remplir(lignes[1], 'Durand', '2012-03-09', '30');
    await rafraichir();
    expect(page.querySelector('[data-test="quotes-parts"]')?.textContent).toBe('Les quotes-parts doivent totaliser 100 %');
    expect(bouton(page, 'continuer').disabled).toBe(true);

    saisir(lignes[1].querySelectorAll<HTMLInputElement>('input')[3], '40');
    await rafraichir();
    expect(page.querySelector('[data-test="quotes-parts"]')).toBeNull();
    expect(bouton(page, 'continuer').disabled).toBe(false);

    page.querySelector<HTMLFormElement>('[data-test="versement"]')!.dispatchEvent(new Event('submit'));
    const envoi = http.expectOne(`${base}/versement`);
    expect(envoi.request.body.montant).toBe(1000);
    expect(envoi.request.body.beneficiaires).toEqual([
      { nom: 'Martin', prenom: 'Léa', dateNaissance: '2010-05-01', quotePartPct: 60 },
      { nom: 'Durand', prenom: 'Léa', dateNaissance: '2012-03-09', quotePartPct: 40 },
    ]);
    envoi.flush(enSignature({ produit: 'AV', montant: 1000, beneficiaires: envoi.request.body.beneficiaires }));
    await rafraichir();
    expect(page.querySelector('[data-test="recap-clause"]')?.textContent).toContain('Léa Martin (60 %)');
  });

  it('CU-343, AV : trois choix ; clause standard envoyée puis rappelée en entier avant la signature', async () => {
    const { http, page, rafraichir, base } = await ouvrirPage(etat({ produit: 'AV', clauseStandard: STANDARD }), 'AV');
    const choix = (type: string) => page.querySelector<HTMLInputElement>(`[data-test="clause-${type}"]`)!;
    expect(choix('AUCUN').checked).toBe(true);
    expect(page.querySelector('[data-test="succession"]')?.textContent).toContain('entrera dans votre succession');
    saisir(champ(page, 'montant'), '1000');
    page.querySelector<HTMLInputElement>('input[name="origine"][value="EPARGNE"]')!.click();
    choix('NOMMEE').click();
    await rafraichir();
    expect(page.querySelectorAll('[data-test="beneficiaire"]')).toHaveLength(1);
    expect(bouton(page, 'continuer').disabled).toBe(true);
    choix('STANDARD').click();
    await rafraichir();
    expect(page.querySelectorAll('[data-test="beneficiaire"]')).toHaveLength(0);
    bouton(page, 'continuer').click();
    const envoi = http.expectOne(`${base}/versement`);
    expect(envoi.request.body).toMatchObject({ typeClause: 'STANDARD', beneficiaires: [] });
    envoi.flush(enSignature({ produit: 'AV', typeClause: 'STANDARD', texteClause: STANDARD.texte, clauseStandard: STANDARD }));
    await rafraichir();
    expect(page.querySelector('[data-test="recap-clause"]')?.textContent).toContain(STANDARD.texte);
  });

  it('CU-343, précision 5 : interrupteur désactivé avant la signature : retour au versement, message du serveur, choix perdu annoncé', async () => {
    const signee = enSignature({ produit: 'AV', codeEnvoyeLe: '2026-12-23T10:00:00+01:00', typeClause: 'STANDARD', texteClause: STANDARD.texte, clauseStandard: STANDARD });
    const { http, page, rafraichir, base } = await ouvrirPage(signee, 'AV');
    const code = page.querySelector<HTMLInputElement>('app-signature-sms input')!;
    saisir(code, '123456');
    await rafraichir();
    page.querySelector('[data-test="formulaire-code"]')!.dispatchEvent(new Event('submit', { cancelable: true }));
    http.expectOne(`${base}/signature`).flush({ message: 'Clause indisponible', etape: 'VERSEMENT' }, { status: 409, statusText: 'Refus' });
    http.expectOne(base).flush({ ...signee, codeEnvoyeLe: null, clauseStandard: null });
    await rafraichir();
    expect(page.querySelector('[data-test="erreur-versement"]')?.textContent).toContain('Clause indisponible');
    expect(page.querySelector('[data-test="clause-perdue"]')?.textContent).toContain('n’est plus disponible');
    expect(page.querySelector('[data-test="clause-STANDARD"]')).toBeNull();
    bouton(page, 'continuer').click();
    const envoi = http.expectOne(`${base}/versement`);
    expect(envoi.request.body).toMatchObject({ typeClause: null, beneficiaires: [] });
    envoi.flush({ message: 'Clause indisponible', etape: 'VERSEMENT' }, { status: 409, statusText: 'Refus' });
    http.expectOne(base).flush({ ...signee, clauseStandard: STANDARD });
    await rafraichir();
    expect(page.querySelector<HTMLInputElement>('[data-test="clause-STANDARD"]')!.checked).toBe(true);
  });

  it('CU-620, PER : mêmes trois choix ; deux personnes et leurs quotes-parts rappelées avant la signature', async () => {
    const { http, page, rafraichir, base } = await ouvrirPage(etat({ clauseStandard: STANDARD }));
    expect(page.querySelector<HTMLInputElement>('[data-test="clause-AUCUN"]')!.checked).toBe(true);
    saisir(champ(page, 'montant'), '500');
    page.querySelector<HTMLInputElement>('input[name="origine"][value="EPARGNE"]')!.click();
    page.querySelector<HTMLInputElement>('[data-test="clause-NOMMEE"]')!.click();
    await rafraichir();
    bouton(page, 'ajouter').click();
    await rafraichir();
    [['Martin', 'Zoé', '2010-05-01', '60'], ['Durand', 'Paul', '2012-03-09', '40']].forEach((valeurs, i) =>
      page.querySelectorAll('[data-test="beneficiaire"]')[i].querySelectorAll<HTMLInputElement>('input').forEach((c, j) => saisir(c, valeurs[j])));
    await rafraichir();
    bouton(page, 'continuer').click();
    const envoi = http.expectOne(`${base}/versement`);
    expect(envoi.request.body.typeClause).toBe('NOMMEE');
    envoi.flush(enSignature({ clauseStandard: STANDARD, typeClause: 'NOMMEE', beneficiaires: envoi.request.body.beneficiaires }));
    await rafraichir();
    expect(page.querySelector('[data-test="recap-clause"]')?.textContent).toContain('Zoé Martin (60 %), Paul Durand (40 %)');
  });

  it('CU-620, précision 5 : PER avec personnes, interrupteur désactivé : choix perdu annoncé, plus aucune personne envoyée', async () => {
    const { http, page, rafraichir, base } = await ouvrirPage(enSignature({ typeClause: 'NOMMEE',
      beneficiaires: [{ nom: 'Martin', prenom: 'Zoé', dateNaissance: '2010-05-01', quotePartPct: 100 }] }));
    expect(page.querySelector('[data-test="recap-clause"]')?.textContent).toContain('Zoé Martin');
    bouton(page, 'modifier-clause').click();
    await rafraichir();
    expect(page.querySelector('[data-test="clause-perdue"]')?.textContent).toContain('n’est plus disponible');
    expect(page.querySelector('[data-test="clause"]')).toBeNull();
    bouton(page, 'continuer').click();
    const envoi = http.expectOne(`${base}/versement`);
    expect(envoi.request.body).toMatchObject({ typeClause: null, beneficiaires: [] });
    envoi.flush(enSignature());
    await rafraichir();
    expect(page.querySelector('[data-test="recap-clause"]')).toBeNull();
  });

  it('CU-343 : le refus du versement disparaît dès que la cliente change un montant, une origine ou sa clause', async () => {
    const { http, page, rafraichir, base } = await ouvrirPage(etat({ produit: 'AV', clauseStandard: STANDARD }), 'AV');
    const montant = champ(page, 'montant');
    const changer = (el: Element, type: string) => el.dispatchEvent(new Event(type, { bubbles: true }));
    saisir(montant, '1000');
    page.querySelector<HTMLInputElement>('input[name="origine"][value="EPARGNE"]')!.click();
    await rafraichir();
    const clic = (selecteur: string) => () => page.querySelector<HTMLElement>(selecteur)!.click();
    for (const changement of [() => changer(montant, 'input'), clic('input[name="origine"][value="REVENUS"]'), clic('[data-test="clause-STANDARD"]')]) {
      bouton(page, 'continuer').click();
      http.expectOne(`${base}/versement`).flush({ message: 'Refus du serveur' }, { status: 400, statusText: 'Refus' });
      await rafraichir();
      expect(page.querySelector('[data-test="erreur-versement"]')?.textContent).toContain('Refus du serveur');
      changement();
      await rafraichir();
      expect(page.querySelector('[data-test="erreur-versement"]')).toBeNull();
    }
  });

  it('AV : ligne retirée ; clause vide rappelée au moment de signer', async () => {
    const { page, rafraichir } = await ouvrirPage(etat({ produit: 'AV' }), 'AV');
    bouton(page, 'ajouter').click();
    await rafraichir();
    page.querySelector<HTMLButtonElement>('[data-test="beneficiaire"] button')!.click();
    await rafraichir();
    expect(page.querySelectorAll('[data-test="beneficiaire"]').length).toBe(0);
    TestBed.resetTestingModule();

    const signature = await ouvrirPage(enSignature({ produit: 'AV' }), 'AV');
    expect(signature.page.querySelector('[data-test="recap-clause"]')?.textContent)
      .toContain('Aucun bénéficiaire désigné');
  });

  it('CU-539 : récapitulatif avant le code SMS : frais du contrat reçus du serveur, sans fonds en euros s’il n’est pas renseigné (AV) ; PER : fonds en euros affiché', async () => {
    const av = await ouvrirPage(enSignature({ produit: 'AV', frais: [
      { type: 'UNITES_DE_COMPTE', tauxPct: 0.7 }, { type: 'GESTION_PILOTEE', tauxPct: 0.2 },
    ] }), 'AV');
    const lignesAv = [...av.page.querySelectorAll('[data-test="recap-frais"] li')].map((li) => li.textContent!.replace(/\s+/g, ' ').trim());
    expect(lignesAv).toEqual([
      'Frais de gestion sur les unités de compte : 0,70 % par an',
      'Surcoût de la gestion pilotée : 0,20 % par an',
    ]);
    expect(av.page.querySelector('[data-test="recap-frais"]')!.compareDocumentPosition(
      av.page.querySelector('app-signature-sms')!) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    TestBed.resetTestingModule();

    const per = await ouvrirPage(enSignature({ frais: [
      { type: 'UNITES_DE_COMPTE', tauxPct: 0.5 }, { type: 'FONDS_EUROS', tauxPct: 0.65 }, { type: 'GESTION_PILOTEE', tauxPct: 0.2 },
    ] }));
    expect(per.page.querySelectorAll('[data-test="recap-frais"] li')).toHaveLength(3);
    expect(per.page.querySelector('[data-test="recap-frais"]')?.textContent).toContain('Frais de gestion sur le fonds en euros : 0,65 % par an');
    TestBed.resetTestingModule();

    const sansFrais = await ouvrirPage(enSignature());
    expect(sansFrais.page.querySelector('[data-test="recap-frais"]')).toBeNull();
  });

  it('code reçu puis signé : le contrat est ouvert, avec un lien vers la gestion du produit', async () => {
    const { http, page, rafraichir, base } = await ouvrirPage(enSignature({ produit: 'AV', souscriptionId: 7 }), 'AV');
    expect(page.querySelector('[data-test="formulaire-code"]')).toBeNull();
    bouton(page, 'code').click();
    http.expectOne(`${base}/code`).flush(enSignature({ produit: 'AV', souscriptionId: 7, codeEnvoyeLe: '2026-11-27T10:00:00+01:00' }));
    await rafraichir();
    expect(page.querySelector('.succes')?.textContent).toContain('envoyé par SMS');
    expect(bouton(page, 'code').textContent).toContain('nouveau code');

    saisir(page.querySelector<HTMLInputElement>('[data-test="formulaire-code"] input')!, '123456');
    await rafraichir();
    page.querySelector<HTMLFormElement>('[data-test="formulaire-code"]')!.dispatchEvent(new Event('submit'));
    const signature = http.expectOne(`${base}/signature`);
    expect(signature.request.body).toEqual({ souscriptionId: 7, code: '123456', versionConditions: undefined, versionGestion: undefined });
    signature.flush(etat({ produit: 'AV', etape: 'SIGNEE', numeroContrat: 'AV-1A2B3C4D' }));
    await rafraichir();
    expect(page.querySelector('[data-test="signee"]')?.textContent).toContain('AV-1A2B3C4D');
    // CU-528 : la gestion est choisie avant la signature, plus d'étape après la confirmation.
    expect(page.querySelector('[data-test="choisir-gestion"]')).toBeNull();
    // CU-540 : « Voir mon contrat » ouvre le suivi du contrat souscrit.
    expect(page.querySelector('[data-test="voir-contrat"]')?.getAttribute('href')).toBe('/suivi?contrat=AV-1A2B3C4D');
    expect(page.querySelector('[data-test="etape"]')?.textContent).toContain('Étape 6 sur 6 : Confirmation');
  });

  describe('PER-08 (CU-315) : estimation fiscale du versement initial PER', () => {
    const estimation = (modif: Partial<EstimationFiscale> = {}): EstimationFiscale => ({
      montant: 500, dateEncaissement: '2026-12-04', annee: 2026, partDeductible: 500, partNonDeductible: 0, tmi: 30, plafond: 5000,
      anneePlafond: 2025, plafondRestant: 5000, economieEstimee: 150, motif: 'PLAFOND_ANNEE_PRECEDENTE',
      message: 'Estimation calculée avec votre plafond 2025. Mettez-le à jour dès réception de votre nouvel avis d’imposition.',
      information: 'Ces montants sont une estimation.', ...modif,
    });

    it('récapitulatif avant signature : parts, économie estimée et message (plafond de l’année précédente) avec le lien vers la page', async () => {
      const { page } = await ouvrirPage(enSignature({ estimationFiscale: estimation() }));
      expect(page.querySelector('[data-test="part-deductible"]')?.textContent).toBe('500,00 €');
      expect(page.querySelector('[data-test="part-non-deductible"]')?.textContent).toBe('0,00 €');
      expect(page.querySelector('[data-test="economie"]')?.textContent?.replace(/\s+/g, ' ')).toBe('150,00 € (TMI 30 %)');
      expect(page.querySelector('[data-test="message-fiscal"]')?.textContent).toContain('Estimation calculée avec votre plafond 2025.');
      expect(page.querySelector('[data-test="saisir-plafond"]')?.getAttribute('href')).toBe('/situation-fiscale');
      expect(page.querySelector('[data-test="information-fiscale"]')?.textContent).toBe('Ces montants sont une estimation.');
    });

    it('confirmation : estimation enregistrée affichée ; assurance vie : aucun bloc', async () => {
      const per = await ouvrirPage(etat({ etape: 'SIGNEE', numeroContrat: 'PER-1', montant: 500, estimationFiscale: estimation({ motif: null, message: null }) }));
      expect(per.page.querySelector('[data-test="signee"] [data-test="estimation-fiscale"]')).not.toBeNull();
      TestBed.inject(HttpTestingController).verify();
      TestBed.resetTestingModule();
      const av = await ouvrirPage(enSignature({ produit: 'AV', estimationFiscale: null }), 'AV');
      expect(av.page.querySelector('[data-test="estimation-fiscale"]')).toBeNull();
    });

    it('décision F : estimation changée avant la signature → message sous le code, récapitulatif relu avec la nouvelle estimation', async () => {
      const { http, page, rafraichir, base } = await ouvrirPage(enSignature({ codeEnvoyeLe: '2026-12-04T16:00:00+01:00', estimationFiscale: estimation() }));
      saisir(page.querySelector<HTMLInputElement>('[data-test="formulaire-code"] input')!, '123456');
      await rafraichir();
      page.querySelector<HTMLFormElement>('[data-test="formulaire-code"]')!.dispatchEvent(new Event('submit'));
      http.expectOne(`${base}/signature`).flush({ message: ESTIMATION_CHANGEE }, { status: 409, statusText: 'Conflict' });
      http.expectOne(base).flush(enSignature({ codeEnvoyeLe: '2026-12-04T16:00:00+01:00',
        estimationFiscale: estimation({ partDeductible: 200, partNonDeductible: 300, economieEstimee: 60 }) }));
      await rafraichir();
      expect(page.querySelector('[data-test="erreur-code"]')?.textContent).toBe(ESTIMATION_CHANGEE);
      expect(page.querySelector('[data-test="part-deductible"]')?.textContent).toBe('200,00 €');
      expect(page.querySelector('[data-test="signee"]')).toBeNull();
    });
  });

  it('CU-539 (PO 03/12/2026) : frais changés depuis l’affichage → refus, message au-dessus des nouveaux taux relus, pas de contrat ; la signature suivante envoie la nouvelle version', async () => {
    const affichee = { produit: 'AV' as const, codeEnvoyeLe: '2026-12-03T16:00:00+01:00', versionConditions: 'AV-2026-12-03-2',
      frais: [{ type: 'UNITES_DE_COMPTE' as const, tauxPct: 0.65 }, { type: 'GESTION_PILOTEE' as const, tauxPct: 0.2 }] };
    const { http, page, rafraichir, base } = await ouvrirPage(enSignature(affichee), 'AV');
    saisir(page.querySelector<HTMLInputElement>('[data-test="formulaire-code"] input')!, '123456');
    await rafraichir();
    page.querySelector<HTMLFormElement>('[data-test="formulaire-code"]')!.dispatchEvent(new Event('submit'));
    const refus = http.expectOne(`${base}/signature`);
    expect(refus.request.body).toEqual({ code: '123456', versionConditions: 'AV-2026-12-03-2', versionGestion: undefined });
    refus.flush({ message: 'Les frais de votre contrat ont été mis à jour. Vérifiez-les avant de signer.' }, { status: 409, statusText: 'Conflict' });
    http.expectOne(base).flush(enSignature({ ...affichee, versionConditions: 'AV-2026-12-04',
      frais: [{ type: 'UNITES_DE_COMPTE', tauxPct: 0.7 }, { type: 'GESTION_PILOTEE', tauxPct: 0.2 }] }));
    await rafraichir();

    expect(page.querySelector('[data-test="frais-mis-a-jour"]')?.textContent).toBe('Les frais de votre contrat ont été mis à jour. Vérifiez-les avant de signer.');
    expect(page.querySelector('[data-test="recap-frais"]')?.textContent).toContain('0,70 % par an');
    expect(page.querySelector('[data-test="signee"]')).toBeNull();

    saisir(page.querySelector<HTMLInputElement>('[data-test="formulaire-code"] input')!, '123456');
    await rafraichir();
    page.querySelector<HTMLFormElement>('[data-test="formulaire-code"]')!.dispatchEvent(new Event('submit'));
    expect(http.expectOne(`${base}/signature`).request.body).toEqual({ code: '123456', versionConditions: 'AV-2026-12-04', versionGestion: undefined });
    await rafraichir();
    expect(page.querySelector('[data-test="frais-mis-a-jour"]')).toBeNull();
  });

  it('code erroné, expiré ou signature bloquée : le message du backend est affiché', async () => {
    const { http, page, rafraichir, base } = await ouvrirPage(enSignature({ codeEnvoyeLe: '2026-11-27T10:00:00+01:00' }));
    saisir(page.querySelector<HTMLInputElement>('[data-test="formulaire-code"] input')!, '000000');
    await rafraichir();
    page.querySelector<HTMLFormElement>('[data-test="formulaire-code"]')!.dispatchEvent(new Event('submit'));
    http.expectOne(`${base}/signature`).flush(
      { message: 'Trois codes erronés : la signature est bloquée jusqu\'à 10 h 30.' },
      { status: 423, statusText: 'Locked' },
    );
    await rafraichir();
    expect(page.querySelector('[role="alert"]')?.textContent).toContain('bloquée jusqu\'à 10 h 30');
    // Lot 7 : le refus, mot pour mot, s'affiche sous le code SMS et lui est relié.
    expect(page.querySelector('[data-test="erreur-code"]')?.textContent).toBe('Trois codes erronés : la signature est bloquée jusqu\'à 10 h 30.');
    expect(page.querySelector('[data-test="formulaire-code"] input')?.getAttribute('aria-describedby')).toBe('code-sms-erreur');
  });

  it('PO 28/11 : refus du serveur « documents non lus » : retour à l’étape « Mes documents » avec le message (PER-02, AV-02)', async () => {
    const navigate = vi.spyOn(Router.prototype, 'navigate').mockResolvedValue(true);
    const { http, page, rafraichir, base } = await ouvrirPage(enSignature({ codeEnvoyeLe: '2026-11-27T10:00:00+01:00' }));
    saisir(page.querySelector<HTMLInputElement>('[data-test="formulaire-code"] input')!, '111111');
    await rafraichir();
    page.querySelector<HTMLFormElement>('[data-test="formulaire-code"]')!.dispatchEvent(new Event('submit'));
    http.expectOne(`${base}/signature`).flush({ message: DOCUMENTS_NON_LUS }, { status: 409, statusText: 'Conflict' });
    await rafraichir();
    expect(navigate).toHaveBeenCalledWith(['/decouvrir'], { queryParams: { produit: 'PER' }, state: { refus: DOCUMENTS_NON_LUS } });
    expect(DOCUMENTS_NON_LUS).toBe("Vous devez ouvrir et lire les documents d'information avant de souscrire.");
    navigate.mockRestore();
  });

  it('« Modifier » revient au versement, pré-rempli avec la clause ; refus sans message : texte par défaut', async () => {
    const { http, page, rafraichir, base } = await ouvrirPage(enSignature({
      produit: 'AV',
      beneficiaires: [{ nom: 'Martin', prenom: 'Léa', dateNaissance: '2010-05-01', quotePartPct: 100 }],
    }), 'AV');
    bouton(page, 'modifier').click();
    await rafraichir();
    expect(champ(page, 'montant').value).toBe('500');
    expect(page.querySelectorAll('[data-test="beneficiaire"]').length).toBe(1);
    page.querySelector<HTMLFormElement>('[data-test="versement"]')!.dispatchEvent(new Event('submit'));
    http.expectOne(`${base}/versement`).flush(null, { status: 500, statusText: 'Erreur' });
    await rafraichir();
    expect(page.querySelector('[role="alert"]')?.textContent).toContain('n’a pas pu être enregistrée');
  });

  it('CU-503 / CU-515 : cliente PPE : aucun code envoyé, message « en cours de validation », plus de bouton', async () => {
    const { http, page, rafraichir, base } = await ouvrirPage(etat({ etape: 'SIGNATURE', montant: 500, origineFonds: 'REVENUS' }));
    bouton(page, 'code').click();
    await rafraichir();
    http.expectOne(`${base}/code`).flush(etat({ etape: 'SIGNATURE', montant: 500, origineFonds: 'REVENUS', statutControle: 'ATTENTE_RESPONSABLE', messageControle: 'Votre demande est en cours de validation. Vous serez informée de la décision.' }));
    await rafraichir();
    expect(page.querySelector('[data-test="controle"]')!.textContent).toContain('Votre demande est en cours de validation. Vous serez informée de la décision.');
    expect(page.querySelector('[data-test="code"]')).toBeNull();
    expect(page.textContent).not.toContain('Un code vous a été envoyé');
    expect(page.querySelector('[data-test="nouvelle-demande"]')).toBeNull();
  });

  it('CU-10 : refus du responsable : message, aucun contrat, nouvelle demande possible', async () => {
    const { page, rafraichir } = await ouvrirPage(etat({ etape: 'SIGNATURE', montant: 500, origineFonds: 'REVENUS', statutControle: 'REFUSE', messageControle: 'Votre demande n’a pas été acceptée.' }));
    expect(page.querySelector('[data-test="controle"]')!.textContent).toContain('Aucun contrat n’a été créé.');
    bouton(page, 'nouvelle-demande').click();
    await rafraichir();
    expect(page.querySelector('[data-test="versement"]')).not.toBeNull();
  });
});

// CU-548 scénario 6 (BA, 17/12/2026) : simulation d'assurance vie retrouvée à la souscription, puis effacée.
describe('SouscriptionPage : simulation d’assurance vie gardée dans le navigateur (CU-548)', () => {
  afterEach(() => effacerSimulation());

  it('AV : encadré « Votre simulation », versement initial pré-rempli et modifiable, versement programmé rappelé', async () => {
    garderSimulation({ versementInitial: 10000, versementProgramme: 100, frequence: 'MENSUELLE', dureeAns: 8 });
    const { page, http, rafraichir, base } = await ouvrirPage(etat({ produit: 'AV' }), 'AV');
    const estimation = http.expectOne(`${base}/estimation`);
    // CU-708 : ni frais, ni rendement, ni capital envoyés.
    expect(estimation.request.body).toEqual({ versementInitial: 10000, versementProgramme: 100, frequence: 'MENSUELLE', dureeAns: 8 });
    estimation.flush({ capital: 22800, profil: 'EQUILIBRE', age: null });
    await rafraichir();

    const encadre = page.querySelector('[data-test="votre-simulation"]')!.textContent!.replace(/\s+/g, ' ');
    expect(encadre).toContain('Capital estimé dans 8 ans : 22 800 €, avec un versement initial de 10 000 € et 100 € par mois. Ce capital est recalculé avec les frais et les hypothèses de Hi-Tech Bank, en gestion pilotée, profil équilibré. Les frais et rendements saisis dans le simulateur ne sont pas repris.');
    expect(page.querySelector('[data-test="programme-indisponible"]')?.textContent).toContain(
      'Le versement programmé n’est pas encore disponible : le capital estimé suppose qu’il sera mis en place.');
    expect(champ(page, 'montant').value).toBe('10000');

    // CU-708 : l'encadré décrit la simulation, même si le montant du contrat change.
    champ(page, 'montant').value = '300';
    champ(page, 'montant').dispatchEvent(new Event('input', { bubbles: true }));
    await rafraichir();
    expect(page.querySelector('[data-test="votre-simulation"]')!.textContent!.replace(/\s+/g, ' ')).toBe(encadre);
  });

  it('CU-708 : recalcul impossible → encadré sans capital, la souscription continue', async () => {
    garderSimulation({ versementInitial: 10000, versementProgramme: 300, frequence: 'TRIMESTRIELLE', dureeAns: 1 });
    const { page, http, rafraichir, base } = await ouvrirPage(etat({ produit: 'AV' }), 'AV');
    http.expectOne(`${base}/estimation`).flush({ message: 'Vérifiez.' }, { status: 400, statusText: 'Bad Request' });
    await rafraichir();

    const encadre = page.querySelector('[data-test="votre-simulation"]')!.textContent!.replace(/\s+/g, ' ');
    expect(encadre).toContain('Vous avez simulé un versement initial de 10 000 € et 300 € par trimestre, pendant 1 an. Le capital estimé n’a pas pu être recalculé.');
    expect(encadre).toContain('Le versement programmé n’est pas encore disponible.');
    expect(champ(page, 'montant').value).toBe('10000');
  });

  it('sans simulation (perdue, expirée) ou pour le PER : la souscription s’affiche normalement', async () => {
    const { page } = await ouvrirPage(etat({ produit: 'AV' }), 'AV');
    expect(page.querySelector('[data-test="votre-simulation"]')).toBeNull();
    expect(champ(page, 'montant').value).toBe('');
    TestBed.resetTestingModule();

    garderSimulation({ versementInitial: 10000, versementProgramme: 0, frequence: 'AUCUNE', dureeAns: 8 });
    const per = await ouvrirPage(etat());
    // La simulation d’assurance vie ne s’affiche pas à la souscription PER.
    expect(per.page.querySelector('[data-test="votre-simulation"]')).toBeNull();
  });

  it('contrat d’assurance vie souscrit : la simulation est effacée du navigateur', async () => {
    garderSimulation({ versementInitial: 10000, versementProgramme: 0, frequence: 'AUCUNE', dureeAns: 8 });
    await ouvrirPage(etat({ produit: 'AV', etape: 'SIGNEE', numeroContrat: 'AV-1A2B3C4D', montant: 10000 }), 'AV');
    expect(lireSimulation()).toBeNull();
  });
});

// CU-555 (BA, 17/12/2026) : simulation PER retrouvée à la souscription PER, montants sans centimes, puis effacée.
describe('SouscriptionPage : simulation PER gardée dans le navigateur (CU-555)', () => {
  afterEach(() => effacerSimulationPer());

  it('PER : encadré « Votre simulation », versement initial pré-rempli, versement mensuel rappelé', async () => {
    garderSimulationPer({ versementInitial: 5000, versementMensuel: 100, versementAnnuel: 1000, ageDepart: 64 });
    const { page, http, rafraichir, base } = await ouvrirPage(etat());
    http.expectOne(`${base}/estimation`).flush({ capital: 52300, profil: 'PRUDENT', age: 47 });
    await rafraichir();

    const encadre = page.querySelector('[data-test="votre-simulation"]')!.textContent!.replace(/\s+/g, ' ');
    expect(encadre).toContain('Capital estimé à 64 ans : 52 300 €, avec un versement initial de 5 000 €, 100 € par mois et 1 000 € par an. Ce capital est recalculé avec les frais et les hypothèses de Hi-Tech Bank et votre âge (47 ans), en gestion pilotée, profil prudent.');
    expect(page.querySelector('[data-test="programme-indisponible"]')).not.toBeNull();
    expect(champ(page, 'montant').value).toBe('5000');
  });

  it('montant déjà saisi (brouillon) : il n’est pas écrasé ; pas de simulation PER à la souscription AV', async () => {
    garderSimulationPer({ versementInitial: 5000, versementMensuel: 0, versementAnnuel: 0, ageDepart: 64 });
    const { page } = await ouvrirPage(etat({ montant: 1200 }));
    expect(champ(page, 'montant').value).not.toBe('5000');
    expect(page.querySelector('[data-test="programme-indisponible"]')).toBeNull();
    TestBed.resetTestingModule();

    const av = await ouvrirPage(etat({ produit: 'AV' }), 'AV');
    expect(av.page.querySelector('[data-test="votre-simulation"]')).toBeNull();
  });

  it('contrat PER souscrit : la simulation PER est effacée du navigateur', async () => {
    garderSimulationPer({ versementInitial: 5000, versementMensuel: 0, versementAnnuel: 0, ageDepart: 64 });
    await ouvrirPage(etat({ etape: 'SIGNEE', numeroContrat: 'PER-1A2B3C4D', montant: 5000 }));
    expect(lireSimulationPer()).toBeNull();
  });
});

// CU-571 : la saisie non envoyée n'est rendue qu'à la cliente qui l'a tapée ; effacée après la signature.
describe('SouscriptionPage : saisie en cours liée à la cliente (CU-571)', () => {
  const connecter = (identifiant: string) => TestBed.inject(SaisiesEnCours).sessionOuverte(identifiant);

  async function rouvrir(reponse: EtatSouscription) {
    const fixture = TestBed.createComponent(SouscriptionPage);
    TestBed.inject(HttpTestingController).expectOne(`${URL}/${reponse.produit.toLowerCase()}`).flush(reponse);
    fixture.detectChanges();
    await fixture.whenStable();
    TestBed.inject(HttpTestingController).match('/api/backend/fonctionnalites').forEach((r) => r.flush({}));
    return fixture.nativeElement as HTMLElement;
  }

  async function saisirEnTantQue(identifiant: string, produit: Produit) {
    const ouverte = await ouvrirPage(etat({ produit }), produit, identifiant);
    saisir(champ(ouverte.page, 'montant'), '777');
    ouverte.page.querySelector<HTMLInputElement>('input[value="REVENUS"]')!.click();
    await ouverte.rafraichir();
  }

  it.each<Produit>(['PER', 'AV'])('CU-708, %s : montant simulé non modifié → la simulation suivante le remplace ; montant tapé → gardé', async (produit) => {
    const simuler = (versementInitial: number) => produit === 'AV'
      ? garderSimulation({ versementInitial, versementProgramme: 0, frequence: 'AUCUNE', dureeAns: 8 })
      : garderSimulationPer({ versementInitial, versementMensuel: 0, versementAnnuel: 0, ageDepart: 64 });
    simuler(5000);
    const ouverte = await ouvrirPage(etat({ produit }), produit, 'CLIENTE1');
    expect(champ(ouverte.page, 'montant').value).toBe('5000');
    ouverte.page.querySelector<HTMLInputElement>('input[value="REVENUS"]')!.click();
    await ouverte.rafraichir();

    simuler(3000);
    let page = await rouvrir(etat({ produit }));
    expect(champ(page, 'montant').value).toBe('3000');
    expect(page.querySelector<HTMLInputElement>('input[name="origine"]:checked')?.value).toBe('REVENUS');

    saisir(champ(page, 'montant'), '777');
    TestBed.tick();
    simuler(4000);
    page = await rouvrir(etat({ produit }));
    expect(champ(page, 'montant').value).toBe('777');
    effacerSimulation();
    effacerSimulationPer();
  });

  it.each<Produit>(['PER', 'AV'])('%s : retour en arrière, la même cliente retrouve sa saisie ; une autre, rien', async (produit) => {
    await saisirEnTantQue('CLIENTE1', produit);
    let page = await rouvrir(etat({ produit }));
    expect(champ(page, 'montant').value).toBe('777');
    expect(page.querySelector<HTMLInputElement>('input[name="origine"]:checked')?.value).toBe('REVENUS');

    connecter('CLIENTE2'); // sans effacement : la saisie reste liée à la cliente 1
    page = await rouvrir(etat({ produit }));
    expect(champ(page, 'montant').value).toBe('');
    expect(page.querySelector('input[name="origine"]:checked')).toBeNull();
  });

  it('même cliente reconnectée : sa saisie non envoyée est vide, les valeurs enregistrées en base sont reprises', async () => {
    await saisirEnTantQue('CLIENTE1', 'PER');
    TestBed.inject(SaisiesEnCours).sessionFermee();
    connecter('CLIENTE1');
    expect(champ(await rouvrir(etat()), 'montant').value).toBe('');
    expect((await rouvrir(enSignature())).textContent).toContain('500');
  });

  it.each<Produit>(['PER', 'AV'])('%s : signature du contrat : la saisie gardée en mémoire est effacée', async (produit) => {
    const saisie = () => TestBed.inject(BrouillonSouscription).lire('CLIENTE1', produit);
    const { http, page, rafraichir, base } = await ouvrirPage(enSignature({ produit, codeEnvoyeLe: '2026-12-23T10:00:00+01:00' }), produit);
    TestBed.inject(BrouillonSouscription).garder('CLIENTE1', produit, { montant: '777', origineFonds: 'REVENUS', precision: '', typeClause: 'AUCUN', lignes: [] });
    saisir(page.querySelector<HTMLInputElement>('[data-test="formulaire-code"] input')!, '123456');
    await rafraichir();
    expect(saisie()?.montant).toBe('777');

    page.querySelector<HTMLFormElement>('[data-test="formulaire-code"]')!.dispatchEvent(new Event('submit'));
    http.expectOne(`${base}/signature`).flush(etat({ produit, etape: 'SIGNEE', numeroContrat: `${produit}-1A2B3C4D`, montant: 500 }));
    await rafraichir();

    expect(page.querySelector('[data-test="signee"]')).not.toBeNull();
    expect(saisie()).toBeUndefined();
  });
});

// SOU-02 (CU-528) : mode de gestion et supports choisis avant la signature.
describe('SouscriptionPage : ma gestion et mes supports avant de signer (CU-528)', () => {
  const FE = { codeSupport: 'FONDS_EUROS', nom: 'Fonds en euros', nonCote: false, partPct: 60, montant: 300 };
  const UC = { codeSupport: 'QZ0000000215', nom: 'Crédit Euro ISR', nonCote: false, partPct: 40, montant: 200 };
  const SUPPORT = { codeIsin: UC.codeSupport, nom: UC.nom, categorie: 'Obligations', niveauRisque: 2, fraisSupportPct: 0.5, valeurLiquidative: 100,
    dateVl: '2026-12-03', nonCote: false, label: null, periodiciteVl: 'quotidienne' };
  const CHOISIE = '2026-12-22T10:00:00+01:00';
  const gestion = (modif: Partial<GestionChoisie> = {}): GestionChoisie => ({
    mode: 'PILOTEE', profil: 'EQUILIBRE', choisieLe: null, repartitionChoisie: null, repartition: [FE, UC], version: 'v1', refus: null, etapeACorriger: null,
    regles: { profilInvestisseur: 'EQUILIBRE', mandat: { tauxToutComprisPct: 1.6, montantMinimum: 50000 }, repartitionActive: true, minimumParSupport: 50 },
    ...modif,
  });
  const libre = (modif: Partial<GestionChoisie> = {}) => gestion({ mode: 'LIBRE', profil: null, choisieLe: CHOISIE,
    repartitionChoisie: { choix: 'FONDS_EUROS', saisie: null, lignes: null }, repartition: [{ ...FE, partPct: 100, montant: 500 }], ...modif });
  const choisirMode = (page: HTMLElement, mode: string) => page.querySelector<HTMLInputElement>(`input[name="mode"][value="${mode}"]`)!.click();
  const envoyer = (page: HTMLElement, test: string) => page.querySelector<HTMLFormElement>(`[data-test="${test}"]`)!.dispatchEvent(new Event('submit'));
  const texte = (page: HTMLElement, test: string) => page.querySelector(`[data-test="${test}"]`)?.textContent?.replace(/\s+/g, ' ').trim();
  const supports = (http: HttpTestingController, message: string | null = null) => http.expectOne((r) => r.url.endsWith('/catalogue/supports')).flush({
    produit: 'PER', profilValide: true, profilInvestisseur: 'EQUILIBRE', fraisContratPct: 0.5, supports: message ? [] : [SUPPORT], message });

  it('sans mode enregistré : « Ma gestion », pilotée présélectionnée ; continuer sans rien changer mène au récapitulatif, avec un « Modifier » par rubrique', async () => {
    const { http, page, rafraichir, base } = await ouvrirPage(enSignature({ gestion: gestion() }));
    expect(texte(page, 'etape')).toBe('Étape 4 sur 6 : Ma gestion');
    expect(page.querySelector<HTMLInputElement>('input[name="mode"][value="PILOTEE"]')!.checked).toBe(true);
    envoyer(page, 'gestion');
    const envoi = http.expectOne(`${base}/gestion`);
    expect(envoi.request.body).toEqual({ mode: 'PILOTEE', profil: 'EQUILIBRE', repartition: null });
    envoi.flush(enSignature({ gestion: gestion({ choisieLe: CHOISIE }) }));
    await rafraichir();
    expect(texte(page, 'etape')).toBe('Étape 5 sur 6 : Récapitulatif et signature');
    expect(texte(page, 'recap-gestion')).toContain('Gestion pilotée, profil Équilibré.');
    expect(texte(page, 'recap-repartition')).toContain('Crédit Euro ISR40,00 %200,00 €');
    expect(texte(page, 'ma-souscription')).toContain('Ma gestionPilotée, profil Équilibré');
    bouton(page, 'modifier-repartition').click();
    await rafraichir();
    expect(page.querySelector('[data-test="gestion"]')).not.toBeNull();
    bouton(page, 'retour-versement').click();
    await rafraichir();
    expect(page.querySelector('[data-test="versement"]')).not.toBeNull();
  });

  it('gestion libre : enregistrée, puis « Mes supports » (7 étapes) ; 60/40 envoyé, récapitulatif sans profil, version renvoyée à la signature', async () => {
    const { http, page, rafraichir, base } = await ouvrirPage(enSignature({ gestion: gestion() }));
    choisirMode(page, 'LIBRE');
    await rafraichir();
    envoyer(page, 'gestion');
    const choix = http.expectOne(`${base}/gestion`);
    expect(choix.request.body).toEqual({ mode: 'LIBRE', profil: null, repartition: null });
    choix.flush(enSignature({ gestion: libre() }));
    await rafraichir();
    supports(http);
    await rafraichir();
    expect(texte(page, 'etape')).toBe('Étape 5 sur 7 : Mes supports');
    expect(page.querySelector('[data-test="choix-ACTUELLE"]')).toBeNull();
    expect(page.querySelector('[data-test="liste-supports"]')).not.toBeNull();

    champ(page, 'choix-NOUVELLE').click();
    await rafraichir();
    bouton(page, 'ajouter-ligne').click();
    await rafraichir();
    const support = page.querySelector<HTMLSelectElement>('[data-test="support-1"]')!;
    support.value = UC.codeSupport;
    support.dispatchEvent(new Event('change'));
    saisir(champ(page, 'valeur-0'), '60');
    saisir(champ(page, 'valeur-1'), '30');
    await rafraichir();
    expect(texte(page, 'erreur-repartition')).toBe('La répartition doit totaliser 100 %');
    expect(bouton(page, 'continuer-supports').disabled).toBe(true);
    saisir(champ(page, 'valeur-1'), '40');
    await rafraichir();
    envoyer(page, 'supports');
    const lignes = [{ codeSupport: 'FONDS_EUROS', valeur: 60 }, { codeSupport: UC.codeSupport, valeur: 40 }];
    const envoi = http.expectOne(`${base}/gestion`);
    expect(envoi.request.body).toEqual({ mode: 'LIBRE', profil: null, repartition: { choix: 'NOUVELLE', saisie: 'POURCENTAGE', lignes } });
    envoi.flush(enSignature({ codeEnvoyeLe: CHOISIE, gestion: libre({ repartitionChoisie: { choix: 'NOUVELLE', saisie: 'POURCENTAGE', lignes }, repartition: [FE, UC], version: 'v2' }) }));
    await rafraichir();
    expect(texte(page, 'recap-gestion')).toContain('Gestion libre.');
    expect(texte(page, 'recap-gestion')).not.toContain('profil');

    saisir(page.querySelector<HTMLInputElement>('[data-test="formulaire-code"] input')!, '123456');
    await rafraichir();
    envoyer(page, 'formulaire-code');
    const signature = http.expectOne(`${base}/signature`);
    expect(signature.request.body.versionGestion).toBe('v2');
    // Support retiré entre le récapitulatif et la signature : retour à « Mes supports », avec le message du serveur.
    const message = 'Un support de votre répartition n\'est plus disponible.';
    signature.flush({ message, etape: 'SUPPORTS' }, { status: 422, statusText: 'Refus' });
    http.expectOne(base).flush(enSignature({ gestion: libre({ repartitionChoisie: { choix: 'NOUVELLE', saisie: 'POURCENTAGE', lignes }, repartition: [], version: null, refus: message, etapeACorriger: 'SUPPORTS' }) }));
    await rafraichir();
    supports(http);
    await rafraichir();
    expect(texte(page, 'erreur-supports')).toContain(message);
    expect(champ(page, 'valeur-1').value).toBe('40,00');
    // Déjà en gestion libre : « Continuer » garde la répartition saisie, sans nouvel envoi.
    bouton(page, 'retour-gestion').click();
    await rafraichir();
    envoyer(page, 'gestion');
    await rafraichir();
    http.expectNone(`${base}/gestion`);
    expect(page.querySelector('[data-test="supports"]')).not.toBeNull();
  });

  it('cliente PPE sans accord pour les supports : message d’attente, fonds en euros seulement', async () => {
    const { http, page, rafraichir } = await ouvrirPage(enSignature({ gestion: libre({ refus: 'En cours', etapeACorriger: 'SUPPORTS' }) }));
    supports(http, 'Votre demande est en cours de validation.');
    await rafraichir();
    expect(texte(page, 'message-supports')).toBe('Votre demande est en cours de validation.');
    expect(page.querySelector('[data-test="choix-NOUVELLE"]')).toBeNull();
    expect(bouton(page, 'continuer-supports').disabled).toBe(false);
  });

  it('liste des supports en échec : message, fonds en euros seulement', async () => {
    const { http, page, rafraichir } = await ouvrirPage(enSignature({ gestion: libre({ refus: 'x', etapeACorriger: 'SUPPORTS' }) }));
    http.expectOne((r) => r.url.endsWith('/catalogue/supports')).flush(null, { status: 503, statusText: 'Indisponible' });
    await rafraichir();
    expect(texte(page, 'message-supports')).toContain('seul le fonds en euros est proposé');
    expect(page.querySelector('[data-test="choix-NOUVELLE"]')).toBeNull();
  });

  it('mandat : conditions affichées ; refus du serveur mot pour mot ; montant devenu trop faible : retour à « Ma gestion »', async () => {
    const minimum = 'La gestion sous mandat demande un versement d’au moins 50 000,00 €';
    const { http, page, rafraichir, base } = await ouvrirPage(enSignature({ gestion: gestion() }));
    choisirMode(page, 'MANDAT');
    await rafraichir();
    expect(texte(page, 'conditions-mandat')).toContain('Taux de frais tout compris : 1,6 % par an.');
    envoyer(page, 'gestion');
    http.expectOne(`${base}/gestion`).flush({ message: minimum, etape: 'GESTION' }, { status: 422, statusText: 'Refus' });
    await rafraichir();
    expect(texte(page, 'erreur-gestion')).toContain(minimum);
    TestBed.resetTestingModule();

    const { page: rouverte } = await ouvrirPage(enSignature({ gestion: gestion({ mode: 'MANDAT', choisieLe: CHOISIE, repartition: [], refus: minimum, etapeACorriger: 'GESTION' }) }));
    expect(texte(rouverte, 'erreur-gestion')).toContain(minimum);
    expect(rouverte.querySelector('[data-test="code"]')).toBeNull();
  });

  it('refus du mandat (envoi ou choix enregistré) : le message disparaît dès que la cliente change de mode ou de profil', async () => {
    const refus = 'La gestion sous mandat demande un versement d’au moins 50 000,00 €';
    const changerProfil = (page: HTMLElement, profil: string) => {
      const liste = page.querySelector<HTMLSelectElement>('select[name="profil"]')!;
      liste.value = profil;
      liste.dispatchEvent(new Event('change'));
    };
    const { http, page, rafraichir, base } = await ouvrirPage(enSignature({ gestion: gestion() }));
    const refuser = async () => {
      choisirMode(page, 'MANDAT');
      await rafraichir();
      envoyer(page, 'gestion');
      http.expectOne(`${base}/gestion`).flush({ message: refus, etape: 'GESTION' }, { status: 422, statusText: 'Refus' });
      await rafraichir();
      expect(texte(page, 'erreur-gestion')).toContain(refus);
    };
    await refuser();
    choisirMode(page, 'PILOTEE');
    await rafraichir();
    expect(page.querySelector('[data-test="erreur-gestion"]')).toBeNull();
    await refuser();
    changerProfil(page, 'PRUDENT');
    await rafraichir();
    expect(page.querySelector('[data-test="erreur-gestion"]')).toBeNull();
    TestBed.resetTestingModule();

    const enregistre = await ouvrirPage(enSignature({ gestion: gestion({ mode: 'MANDAT', choisieLe: CHOISIE, repartition: [], refus, etapeACorriger: 'GESTION' }) }));
    expect(texte(enregistre.page, 'erreur-gestion')).toContain(refus);
    changerProfil(enregistre.page, 'PRUDENT');
    await enregistre.rafraichir();
    expect(enregistre.page.querySelector('[data-test="erreur-gestion"]')).toBeNull();
  });

  it('répartition changée par le catalogue : nouveau récapitulatif et message, code à redemander', async () => {
    const { http, page, rafraichir, base } = await ouvrirPage(enSignature({ codeEnvoyeLe: CHOISIE, gestion: gestion({ choisieLe: CHOISIE }) }));
    saisir(page.querySelector<HTMLInputElement>('[data-test="formulaire-code"] input')!, '123456');
    await rafraichir();
    envoyer(page, 'formulaire-code');
    http.expectOne(`${base}/signature`).flush({ message: GESTION_CHANGEE }, { status: 409, statusText: 'Conflit' });
    http.expectOne(base).flush(enSignature({ gestion: gestion({ choisieLe: CHOISIE, version: 'v3', repartition: [{ ...FE, partPct: 100, montant: 500 }] }) }));
    await rafraichir();
    expect(texte(page, 'erreur-code')).toBe(GESTION_CHANGEE);
    expect(texte(page, 'recap-repartition')).toContain('500,00 €');
    expect(page.querySelector('[data-test="formulaire-code"]')).toBeNull();
  });

  it('demande en attente : écran d’attente, même sans mode enregistré', async () => {
    const { page } = await ouvrirPage(enSignature({ gestion: gestion(), statutControle: 'ATTENTE_RESPONSABLE', messageControle: 'En cours de validation.' }));
    expect(texte(page, 'controle')).toContain('En cours de validation.');
    expect(page.querySelector('[data-test="gestion"]')).toBeNull();
  });
});

// CU-705 : ouvrir un nouveau contrat quand la cliente en a déjà un du même produit.
describe('SouscriptionPage : cliente qui a déjà un contrat (CU-705)', () => {
  const ligne = (produit: Produit, numeroContrat: string) =>
    ({ produit, numeroContrat, ouvertLe: '2026-11-27T22:30:00Z', mode: 'PILOTEE' as const, profil: 'EQUILIBRE' as const });
  const AV1 = ligne('AV', 'AV-1');
  const texte = (page: HTMLElement) => page.textContent!.replace(/\s+/g, ' ');
  let navigate: ReturnType<typeof vi.spyOn>;
  beforeEach(() => {
    navigate = vi.spyOn(Router.prototype, 'navigate').mockResolvedValue(true);
  });
  afterEach(() => {
    navigate.mockRestore();
    effacerSimulation();
    TestBed.inject(HttpTestingController).verify();
  });

  it('choix avant tout le reste : contrats avec numéro et date, « Verser sur mon contrat » ; jamais « Votre contrat est ouvert »', async () => {
    const { http, page, rafraichir } = await ouvrirPage(etat({ produit: 'AV', profil: 'A_REVALIDER', documentsLus: false, contrats: [AV1, ligne('AV', 'AV-2')] }), 'AV');
    http.match('/api/backend/fonctionnalites').forEach((r) => r.flush({ 'versement-libre': true }));
    await rafraichir();
    expect(page.querySelector('h1')?.textContent).toBe('Vous avez déjà 2 assurances vie');
    expect(texte(page)).toContain('Assurance vie n° AV-1, ouverte le 27/11/2026');
    expect(texte(page)).toContain('Vous pouvez aussi ouvrir un autre contrat. Vous relirez les documents et signerez de nouveau.');
    expect(page.querySelectorAll('[data-fonctionnalite="versement-libre"]')).toHaveLength(2);
    expect(texte(page)).not.toContain('Votre contrat est ouvert');
    expect(page.querySelector('[data-test="etape"]')).toBeNull();
    expect(navigate).not.toHaveBeenCalled();

    bouton(page, 'nouveau').click();
    expect(navigate).toHaveBeenCalledWith(['/profil'], { replaceUrl: true });
  });

  it('un seul PER : titre au singulier ; nouveau contrat, profil valide : documents à relire', async () => {
    const { page } = await ouvrirPage(etat({ documentsLus: false, contrats: [ligne('PER', 'PER-1')] }));
    expect(page.querySelector('h1')?.textContent).toBe('Vous avez déjà un PER');
    bouton(page, 'nouveau').click();
    expect(navigate).toHaveBeenCalledWith(['/decouvrir'], { queryParams: { produit: 'PER' }, replaceUrl: true });
  });

  it('souscription non signée : reprise à son étape, sans la simulation gardée', async () => {
    garderSimulation({ versementInitial: 10000, versementProgramme: 0, frequence: 'AUCUNE', dureeAns: 8 });
    const { page, rafraichir } = await ouvrirPage(enSignature({ produit: 'AV', souscriptionId: 7, commenceeLe: '2026-12-20T09:00:00Z', contrats: [AV1] }), 'AV');
    expect(texte(page)).toContain('Vous avez une souscription non signée de 500,00 €, commencée le 20/12/2026.');
    bouton(page, 'reprendre').click();
    await rafraichir();
    expect(page.querySelector('[data-test="signature"]')).not.toBeNull();
    bouton(page, 'modifier').click();
    await rafraichir();
    expect(champ(page, 'montant').value).toBe('500');
    expect(page.querySelector('[data-test="votre-simulation"]')).toBeNull();
  });

  it('abandon depuis le choix : confirmation, brouillon effacé, message, puis choix sans la souscription', async () => {
    const { http, page, rafraichir, base } = await ouvrirPage(enSignature({ produit: 'AV', souscriptionId: 7, commenceeLe: '2026-12-20T09:00:00Z', contrats: [AV1] }), 'AV');
    TestBed.inject(BrouillonSouscription).garder('CLIENTE1', 'AV', { montant: '777', origineFonds: 'REVENUS', precision: '', typeClause: 'AUCUN', lignes: [] });
    bouton(page, 'abandonner').click();
    await rafraichir();
    expect(texte(page)).toContain('Abandonner cette souscription ? Vos choix seront perdus. Rien n’a été débité.');
    bouton(page, 'non-garder').click();
    await rafraichir();
    expect(page.querySelector('[data-test="confirmer-abandon"]')).toBeNull();

    bouton(page, 'abandonner').click();
    await rafraichir();
    bouton(page, 'oui-abandonner').click();
    const envoi = http.expectOne(`${base}/abandon`);
    expect(envoi.request.body).toEqual({ souscriptionId: 7 });
    envoi.flush(etat({ produit: 'AV', documentsLus: false, contrats: [AV1] }));
    await rafraichir();
    expect(page.querySelector('[role="status"]')?.textContent).toBe('Votre souscription est abandonnée. Rien n’a été débité.');
    expect(document.activeElement).toBe(page.querySelector('[role="status"]'));
    expect(bouton(page, 'nouveau')).not.toBeNull();
    expect(TestBed.inject(BrouillonSouscription).lire('CLIENTE1', 'AV')).toBeUndefined();
  });

  it('versement rouvert, abandon, nouveau contrat : l’ancien montant ne revient jamais', async () => {
    const { http, page, rafraichir, base } = await ouvrirPage(enSignature({ produit: 'AV', souscriptionId: 7, commenceeLe: '2026-12-20T09:00:00Z', contrats: [AV1] }), 'AV');
    for (const test of ['reprendre', 'modifier', 'abandonner', 'oui-abandonner']) {
      bouton(page, test).click();
      await rafraichir();
    }
    http.expectOne(`${base}/abandon`).flush(etat({ produit: 'AV', documentsLus: false, contrats: [AV1] }));
    await rafraichir();
    bouton(page, 'nouveau').click();
    await rafraichir();
    expect(TestBed.inject(BrouillonSouscription).lire('CLIENTE1', 'AV')?.montant ?? '').toBe('');
  });

  it('sans contrat : reprise directe, lien d’abandon en bas de page ; refus du serveur affiché, puis abandon accepté', async () => {
    const { http, page, rafraichir, base } = await ouvrirPage(enSignature({ souscriptionId: 9, contrats: [] }));
    expect(page.querySelector('[data-test="signature"]')).not.toBeNull();
    // Versement rouvert : la saisie ne doit pas revenir après l'abandon.
    bouton(page, 'modifier').click();
    await rafraichir();
    bouton(page, 'abandonner').click();
    await rafraichir();
    const refus = 'Vous ne pouvez pas abandonner cette souscription : une vérification est en cours ou n\'a pas abouti.';
    bouton(page, 'oui-abandonner').click();
    http.expectOne(`${base}/abandon`).flush({ message: refus }, { status: 409, statusText: 'Conflict' });
    await rafraichir();
    expect(page.querySelector('[role="alert"]')?.textContent).toBe(refus);
    bouton(page, 'oui-abandonner').click();
    http.expectOne(`${base}/abandon`).flush(etat({ documentsLus: false, contrats: [] }));
    await rafraichir();
    expect(page.querySelector('[role="status"]')?.textContent).toContain('Rien n’a été débité');
    expect(page.querySelector('[data-test="versement"]')).toBeNull();
    expect(TestBed.inject(BrouillonSouscription).lire('CLIENTE1', 'PER')).toBeUndefined();
  });

  it('contrôle de conformité en attente ou refusé : pas de lien d’abandon', async () => {
    const { page } = await ouvrirPage(enSignature({ souscriptionId: 9, statutControle: 'REFUSE', messageControle: 'Refus', contrats: [] }));
    expect(page.querySelector('[data-test="abandonner"]')).toBeNull();
    expect(bouton(page, 'nouvelle-demande')).not.toBeNull();
  });

  it('confirmation : numéro et montant du nouveau contrat, documents en lecture seule', async () => {
    const { http, page, rafraichir, base } = await ouvrirPage(enSignature({ souscriptionId: 9, codeEnvoyeLe: '2026-12-23T10:00:00+01:00', contrats: [] }));
    saisir(page.querySelector<HTMLInputElement>('[data-test="formulaire-code"] input')!, '123456');
    await rafraichir();
    page.querySelector<HTMLFormElement>('[data-test="formulaire-code"]')!.dispatchEvent(new Event('submit'));
    http.expectOne(`${base}/signature`).flush(etat({ etape: 'SIGNEE', numeroContrat: 'PER-2', montant: 500, souscriptionId: 9, contrats: [ligne('PER', 'PER-1'), ligne('PER', 'PER-2')] }));
    await rafraichir();
    const signee = page.querySelector<HTMLElement>('[data-test="signee"]')!;
    expect(texte(signee)).toContain('Contrat n° PER-2');
    expect(texte(signee)).toContain('500,00 €');
    expect(texte(signee)).not.toContain('PER-1');
    expect(signee.querySelector('a[href="/decouvrir?produit=PER&lecture=1"]')).not.toBeNull();
    expect(page.querySelector('[data-test="abandonner"]')).toBeNull();
  });
});
