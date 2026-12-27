import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';
import { AccueilDossiers, Dossier } from './dossier-immo';
import { SaisiesEnCours } from '../session/saisies-en-cours';
import { EnsemblePlan } from './plan';
import { Situation } from './situation';
import { DossierImmoPage } from './dossier-immo-page';

const URL = '/api/backend/dossiers-credit-immo';
/** L'estimation part 300 ms après la dernière saisie, plus tard si le poste est chargé : on attend la demande, pas une durée. */
const ATTENTE_ESTIMATION = { timeout: 4000, interval: 50 };
const DEPARTEMENTS = [{ code: '33', nom: 'Gironde' }];
const ACCUEIL: AccueilDossiers = { dossiers: [], simuleeLe: null, compteRequis: null, departements: DEPARTEMENTS };
const VIDE: Dossier = {
  id: 7, version: 1, statut: 'EN_PREPARATION', etape: 'PROJET', aCompleter: ['PROJET', 'COUT', 'FINANCEMENT'], modifieLe: '2026-12-24T10:00:00+01:00',
  effaceLe: '2027-06-24', simuleeLe: null, fraisACompleter: false,
  bien: { avancement: null, natureBien: null, usage: null, departement: null, commune: null, surface: null, dpe: null, loyerPrevu: null, dateLimite: null },
  cout: { prix: null, travaux: null, fraisAgence: null, fraisNotaire: null, proprietaireRecent: null }, fraisNotaireOrigine: null,
  coutTotal: null, apport: null, origines: [], dureeAns: null, montant: null, messageDateLimite: null, messageUsure: null, compteRequis: null, confirmeLe: null, confirmationARefaire: false, messageSuppression: null, decalageMois: 0,
  plan: null, assurance: { ouverte: false, planAJour: false, type: null, nomAssureur: null, aRevoir: false, contratDepose: false },
};
const RIEN = { le: null, aVerifier: false };
const SITUATION: Situation = {
  version: 0, annee: 2026,
  revenus: { declaration: RIEN, salaires: [], primes: {}, independant: {}, pensionsRecues: null, loyersRecus: null },
  charges: { declaration: RIEN, aucunCredit: null, credits: [], loyerActuel: null, loyerCompte: false, pensionVersee: null },
  epargne: { declaration: RIEN, epargnes: [], comptes: [], perPropose: true, adultes: null, enfants: null },
  creditsBanque: [], messageCredits: null, messageComptes: null, premierRemboursement: '2027-04-24',
  calcul: { salaires: 0, primes: 0, primesAEtudier: false, independant: 0, independantAEtudier: false, pensionsRecues: 0, loyersRecus: 0, loyersComptes: 0, partLoyersPct: null, pensionVersee: 0, revenus: 0, mensualite: 1240.99, credits: 0, loyer: 0, tauxEffortPct: null },
  seuilPct: 35, messageEffort: null, aCalculer: 'Complétez vos revenus.', rappelConso: null,
};
const FAITE = { le: '2026-12-24T10:00:00+01:00', aVerifier: false };
const DECLAREE: Situation = {
  ...SITUATION, version: 3,
  revenus: { ...SITUATION.revenus, declaration: FAITE, salaires: [{ numero: 12, montant: 4500, contrat: 'CDI', debut: '2019-09-02' }], primes: { 2025: 3000 }, loyersRecus: 600 },
  charges: {
    declaration: FAITE, aucunCredit: false, loyerActuel: 900, loyerCompte: false, pensionVersee: 300,
    credits: [
      { id: 5, type: 'AUTO', mensualite: 200, capitalRestant: 5000, dateFin: '2028-06-30', banque: 'Banque A', solde: true, finitAvant: false },
      { id: 6, type: 'TRAVAUX', mensualite: 80, capitalRestant: 300, dateFin: '2027-02-28', banque: null, solde: null, finitAvant: true },
    ],
  },
  epargne: { declaration: FAITE, perPropose: true, adultes: 2, enfants: 1, epargnes: [{ id: 9, type: 'PER', montant: 8000, utilise: 3000 }], comptes: [{ cle: 'COMPTE_COURANT:12', type: 'COMPTE_COURANT', reference: 'FR76', solde: 1240.5, utilise: 1000 }] },
  creditsBanque: [{ reference: '12', montant: 10000, mensualite: 193.51 }],
  calcul: { salaires: 4500, primes: 250, primesAEtudier: true, independant: 100, independantAEtudier: true, pensionsRecues: 50, loyersRecus: 600, loyersComptes: 420, partLoyersPct: 70, pensionVersee: 300, revenus: 5020, mensualite: 1240.99, credits: 273.51, loyer: 0, tauxEffortPct: 36.17 },
  messageEffort: 'Votre taux d’effort dépasse 35 %. Vous pouvez continuer.', aCalculer: null,
};
const BIEN = { ...VIDE.bien, avancement: 'JE_CHERCHE' as const, natureBien: 'ANCIEN' as const, usage: 'RESIDENCE_PRINCIPALE' as const, departement: '33' };
const COUT: Dossier = { ...VIDE, version: 2, etape: 'COUT', aCompleter: ['COUT', 'FINANCEMENT'], bien: BIEN };
const FINANCEMENT: Dossier = {
  ...COUT, version: 3, etape: 'FINANCEMENT', aCompleter: ['FINANCEMENT'], coutTotal: 270120, fraisNotaireOrigine: 'SAISIS',
  cout: { prix: 250000, travaux: 0, fraisAgence: 0, fraisNotaire: 20120, proprietaireRecent: false },
};
const COMPLET: Dossier = { ...FINANCEMENT, version: 4, etape: 'RECAPITULATIF', aCompleter: [], apport: 70120, origines: ['EPARGNE', 'VENTE'], dureeAns: 20, montant: 200000 };
const PLAN = {
  lecture: null, indisponible: null, decalagePossible: true, decalageRetire: 0, effetDecalage: null, durees: [], tauxEffortPct: 27.58, effortACalculer: null, messageEffort: null, messageUsure: null, messageEpargne: null, valide: null,
  plan: { dureeAns: 20, decalageMois: 0, jourPrelevement: 5, mensualitePendant: null, prix: 250000, travaux: 0, fraisAgence: 0, fraisNotaire: 20120, coutProjet: 270120, apport: 70120, montant: 200000, mensualite: 1240.99, coutTotal: 101497.6, taegPct: 4.58, tauxNominalPct: 3.8, assuranceMensuelle: 50, tauxAnnuelAssurancePct: 0.5, tauxUsurePct: 5.4, fraisDossier: 1000, fraisGarantie: 2660, aPrevoir: 73780 },
} as unknown as EnsemblePlan['plan'];
const resume = (d: Dossier) => ({ id: d.id, natureBien: d.bien.natureBien, commune: d.bien.commune, prix: d.cout.prix, modifieLe: d.modifieLe, effaceLe: d.effaceLe, dateLimite: d.bien.dateLimite });

async function ouvrir(accueil: Partial<AccueilDossiers> = {}, dossier?: Dossier) {
  TestBed.configureTestingModule({ imports: [DossierImmoPage], providers: [provideHttpClient(), provideHttpClientTesting()] });
  const fixture = TestBed.createComponent(DossierImmoPage);
  document.body.appendChild(fixture.nativeElement);
  const http = TestBed.inject(HttpTestingController);
  const page = fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  const el = <T extends HTMLElement>(nom: string) => page.querySelector<T>(`[data-test="${nom}"]`);
  const texte = (nom: string) => el(nom)?.textContent?.replace(/[\s\u00a0\u202f]+/g, ' ').trim() ?? '';
  const clic = async (nom: string) => {
    el(nom)!.click();
    await rafraichir();
  };
  const saisir = async (nom: string, valeur: string) => {
    const champ = page.querySelector<HTMLInputElement | HTMLSelectElement>(`[id="${nom}"]`)!;
    champ.value = valeur;
    champ.dispatchEvent(new Event(champ.tagName === 'SELECT' ? 'change' : 'input'));
    await rafraichir();
  };
  /** Répond à la lecture de la situation. */
  const situer = async (situation: Situation) => {
    http.expectOne(`${URL}/7/situation`).flush(situation);
    await rafraichir();
  };
  /** Envoie le formulaire ouvert et, si une réponse est donnée, renvoie le corps reçu par le serveur. */
  const envoyer = async (chemin: string, reponse: object, statut = 200) => {
    el('formulaire')!.dispatchEvent(new Event('submit'));
    await rafraichir();
    const demande = http.expectOne({ method: 'PUT', url: `${URL}/7/${chemin}` });
    demande.flush(reponse, statut === 200 ? undefined : { status: statut, statusText: 'Refus' });
    await rafraichir();
    return demande.request.body;
  };
  await rafraichir();
  http.expectOne(URL).flush({ ...ACCUEIL, ...accueil, ...(dossier ? { dossiers: [resume(dossier)] } : {}) });
  if (dossier) {
    http.expectOne(`${URL}/7`).flush(dossier);
  }
  await rafraichir();
  return { page, http, el, texte, clic, saisir, envoyer, situer, rafraichir, composant: fixture.componentInstance };
}

// CU-600 : page du dossier de prêt immobilier.
describe('Mon dossier de prêt immobilier', () => {
  afterEach(() => document.body.replaceChildren());

  it('premier dossier : partir de zéro, ou reprendre la dernière simulation avec sa date', async () => {
    const { http, el, texte, clic } = await ouvrir({ simuleeLe: '2026-12-20T10:00:00+01:00' });
    expect(texte('depuis-simulation')).toBe('Reprendre ma simulation du 20 décembre 2026');
    expect(el('liste')).toBeNull();
    await clic('depuis-simulation');
    const demande = http.expectOne({ method: 'POST', url: URL });
    expect(demande.request.body).toEqual({ depuisSimulation: true, autreProjet: false });
    demande.flush({ ...VIDE, simuleeLe: '2026-12-20T10:00:00+01:00' });
    await clic('titre-etape');
    expect(texte('simulation')).toContain('votre simulation du 20 décembre 2026');
    expect(texte('statut')).toContain('En préparation');
    expect(texte('effacement')).toContain('24 juin 2027');
  });

  it('sans simulation : un seul départ possible ; compte non ouvert : message, aucun départ', async () => {
    const { el } = await ouvrir();
    expect(el('depuis-simulation')).toBeNull();
    expect(el('de-zero')).not.toBeNull();
    TestBed.resetTestingModule();
    const cloture = await ouvrir({ compteRequis: 'Un compte courant ouvert est nécessaire.' });
    expect(cloture.texte('compte-requis')).toContain('compte courant ouvert');
    expect(cloture.el('de-zero')).toBeNull();
  });

  it('étape 1 : champs selon les réponses, erreurs reliées et focus sur la première', async () => {
    const { page, texte, el, saisir, envoyer, http, rafraichir } = await ouvrir({}, VIDE);
    expect(document.activeElement).toBe(el('titre-etape'));
    expect(page.querySelector('#departement')).toBeNull();
    await saisir('avancement', 'SIGNE');
    await saisir('natureBien', 'ANCIEN');
    await saisir('usage', 'LOCATION');
    await saisir('departement', '33');
    await saisir('dateLimite', '45/01/2027');
    await saisir('loyerPrevu', 'abc');
    await saisir('surface', 'x');
    el('formulaire')!.dispatchEvent(new Event('submit'));
    await rafraichir();
    http.expectNone(`${URL}/7/projet`);
    for (const champ of ['dateLimite', 'loyerPrevu', 'surface']) {
      const e = page.querySelector(`#${champ}`)!;
      expect(e.getAttribute('aria-invalid'), champ).toBe('true');
      expect(e.getAttribute('aria-describedby'), champ).toContain(`${champ}-erreur`);
      expect(page.querySelector(`#${champ}-erreur`), champ).not.toBeNull();
    }
    expect(document.activeElement?.id).toBe('dateLimite');

    await saisir('dateLimite', '15/02/2027');
    await saisir('loyerPrevu', '900');
    await saisir('surface', '71,5');
    await saisir('dpe', 'INCONNU');
    const corps = await envoyer('projet', { message: 'Vérifiez', champs: { commune: 'Indiquez la commune' } }, 400);
    expect(corps).toEqual({ version: 1, bien: { avancement: 'SIGNE', natureBien: 'ANCIEN', usage: 'LOCATION', departement: '33', commune: null, surface: 71.5, dpe: 'INCONNU', loyerPrevu: 900, dateLimite: '2027-02-15' } });
    expect(document.activeElement?.id).toBe('commune');

    await saisir('commune', 'Bordeaux');
    await envoyer('projet', { ...COUT, bien: { ...BIEN, dateLimite: '2027-01-10' }, messageDateLimite: 'Prévenez votre notaire.' });
    expect(texte('titre-etape')).toBe('Coût et frais');
    expect(texte('date-limite-dossier')).toContain('10 janvier 2027');
    expect(texte('message-date-limite')).toBe('Prévenez votre notaire.');
  });

  it('étape 2 : estimation du jour, puis montant du notaire ; premier achat envoyé', async () => {
    const { http, texte, el, saisir, clic, envoyer, rafraichir } = await ouvrir({}, { ...COUT, fraisACompleter: true });
    expect(texte('frais-a-completer')).toContain('ancienne simulation');
    await saisir('prix', '250 000');
    el<HTMLInputElement>('proprietaire-non')!.dispatchEvent(new Event('change'));
    const estimation = await vi.waitFor(() => http.expectOne('/api/backend/simulateur-credit-immo/frais-notaire'), ATTENTE_ESTIMATION);
    expect(estimation.request.body).toEqual({ typeBien: 'ANCIEN', usage: 'RESIDENCE_PRINCIPALE', prix: 250000, departement: '33', proprietaireRecent: false });
    estimation.flush({ total: 20119.95 });
    await rafraichir();
    expect(texte('estimation')).toContain('20 119,95 €');
    expect(texte('cout-total')).toContain('270 119,95 €');

    await clic('saisir-notaire');
    el('formulaire')!.dispatchEvent(new Event('submit'));
    await rafraichir();
    expect(document.activeElement?.id).toBe('fraisNotaire');
    await saisir('fraisNotaire', '20120');
    expect(texte('cout-total')).toContain('270 120,00 €');
    expect(await envoyer('cout', FINANCEMENT)).toEqual({ version: 2, cout: { prix: 250000, travaux: null, fraisAgence: null, fraisNotaire: 20120, proprietaireRecent: false } });
    expect(texte('titre-etape')).toBe('Apport et durée');
  });

  it('construction : frais de notaire à saisir ; estimation impossible : message et saisie', async () => {
    const construction = await ouvrir({}, { ...COUT, bien: { ...BIEN, natureBien: 'CONSTRUCTION' } });
    expect(construction.page.querySelector('#fraisNotaire')).not.toBeNull();
    expect(construction.el('revenir-estimation')).toBeNull();
    TestBed.resetTestingModule();
    const plan = await ouvrir({}, { ...COUT, bien: { ...BIEN, natureBien: 'SUR_PLAN', departement: null } });
    await plan.saisir('prix', '250000');
    const demande = await vi.waitFor(() => plan.http.expectOne('/api/backend/simulateur-credit-immo/frais-notaire'), ATTENTE_ESTIMATION);
    expect(demande.request.body.typeBien).toBe('NEUF');
    demande.flush({ message: 'Indisponible.' }, { status: 409, statusText: 'Refus' });
    await plan.rafraichir();
    expect(plan.texte('non-estimes')).toBe('Indisponible.');
    expect(plan.page.querySelector('#fraisNotaire')).not.toBeNull();
  });

  it('étape 3 : origines, montant du prêt, puis récapitulatif « En préparation »', async () => {
    const { page, texte, el, saisir, envoyer, clic, situer } = await ouvrir({}, FINANCEMENT);
    expect(el('origines')).toBeNull();
    await saisir('apport', '70120');
    await saisir('dureeAns', '20');
    for (const o of ['origine-EPARGNE', 'origine-VENTE', 'origine-AUTRE', 'origine-AUTRE']) {
      el(o)!.dispatchEvent(new Event('change'));
    }
    await clic('titre-etape');
    expect(texte('montant-pret')).toContain('200 000,00 €');
    expect(await envoyer('financement', { ...COMPLET, messageUsure: 'Vous pouvez continuer votre dossier.' })).toEqual({ version: 3, apport: 70120, origines: ['EPARGNE', 'VENTE'], dureeAns: 20 });
    await situer(SITUATION);
    expect(texte('montant')).toBe('200 000,00 €');
    expect(texte('recap-pret')).toContain('mon épargne, la vente d’un bien');
    expect(texte('recap-projet')).toContain('33 Gironde');
    expect(texte('message-usure')).toContain('Vous pouvez continuer');
    expect(page.textContent).not.toMatch(/accord(é|ée)\b|garanti\b|refusé/i);

    await clic('aller-COUT');
    expect(page.querySelector<HTMLInputElement>('#prix')!.value).toBe('250000');
    await clic('precedent');
    expect(texte('titre-etape')).toBe('Mon projet');
  });

  it('étape 3 : apport ou durée illisible, erreurs reliées', async () => {
    const { page, el, saisir, rafraichir } = await ouvrir({}, FINANCEMENT);
    await saisir('apport', 'abc');
    await saisir('dureeAns', 'vingt');
    el('formulaire')!.dispatchEvent(new Event('submit'));
    await rafraichir();
    expect([...page.querySelectorAll('[aria-invalid="true"]')].map((e) => e.id)).toEqual(['apport', 'dureeAns']);
  });

  it('deux onglets : message, rien n’est écrasé, puis dernière version affichée', async () => {
    const { page, http, texte, el, envoyer, clic, saisir, rafraichir } = await ouvrir({}, FINANCEMENT);
    await saisir('dureeAns', '15');
    await envoyer('financement', { message: 'Votre dossier a été modifié ailleurs.', champs: {} }, 412);
    expect(texte('message')).toBe('Votre dossier a été modifié ailleurs.');
    expect(el<HTMLButtonElement>('continuer')!.disabled).toBe(true);
    await clic('derniere-version');
    http.expectOne(`${URL}/7`).flush({ ...FINANCEMENT, version: 9, dureeAns: 25 });
    await rafraichir();
    expect(page.querySelector<HTMLInputElement>('#dureeAns')!.value).toBe('25');
    expect(el<HTMLButtonElement>('continuer')!.disabled).toBe(false);
  });

  it('plusieurs dossiers : liste ; un autre projet se confirme', async () => {
    const autre = { ...COMPLET, id: 8, bien: { ...BIEN, commune: 'Lyon', dateLimite: '2027-02-15' } };
    const { page, http, texte, el, clic } = await ouvrir({ dossiers: [resume(COMPLET), resume(autre)] });
    expect(page.querySelectorAll('[data-test="reprendre"]')).toHaveLength(2);
    expect(texte('liste')).toContain('Lyon');
    expect(texte('liste')).toContain('Sera effacé le 24 juin 2027 sans modification de votre part.');
    expect(el('depart')).toBeNull();
    await clic('autre-projet');
    await clic('de-zero');
    expect(http.expectOne({ method: 'POST', url: URL }).request.body).toEqual({ depuisSimulation: false, autreProjet: true });
  });

  it('suppression : à confirmer ; garder ne supprime rien', async () => {
    const { http, texte, el, clic, rafraichir } = await ouvrir({}, COMPLET);
    await clic('supprimer');
    expect(document.activeElement).toBe(el('garder'));
    await clic('garder');
    http.expectNone({ method: 'DELETE', url: `${URL}/7` });
    await clic('supprimer');
    await clic('supprimer-oui');
    http.expectOne({ method: 'DELETE', url: `${URL}/7` }).flush(null);
    http.expectOne(URL).flush(ACCUEIL);
    await rafraichir();
    expect(texte('supprime')).toBe('Votre dossier est supprimé.');
    expect(el('depart')).not.toBeNull();
  });

  it('compte clôturé : dossier en lecture, suppression possible', async () => {
    const { el, texte, situer } = await ouvrir({}, { ...COUT, compteRequis: 'Un compte courant ouvert est nécessaire.' });
    await situer(SITUATION);
    expect(texte('compte-requis')).toContain('lire ou supprimer');
    expect(el('formulaire')).toBeNull();
    expect(el('recap-pret')).not.toBeNull();
    expect(el('supprimer')).not.toBeNull();
  });

  it('étape 4 : salaires ajoutés et retirés, années, moyennes ; erreurs reliées ; rappel du crédit conso', async () => {
    const { page, el, texte, clic, saisir, envoyer, situer, http, rafraichir } = await ouvrir({}, { ...COMPLET, etape: 'REVENUS', aCompleter: ['REVENUS', 'CHARGES', 'EPARGNE'] });
    await situer({ ...SITUATION, rappelConso: { revenusNets: 3200, loyerOuCreditImmobilier: 700, creditsEnCours: 150, declareeLe: '2026-11-02T10:00:00+01:00' } });
    expect(texte('rappel-conso')).toContain('2 novembre 2026');
    expect(texte('rappel-conso')).toContain('3 200,00 € par mois (revenus déclarés après impôt)');
    await clic('ajouter-salaire');
    expect(document.activeElement?.id).toBe('salaires-0-montant');
    await clic('ajouter-salaire');
    await clic('retirer-salaire-1');
    expect(document.activeElement).toBe(el('ajouter-salaire'));
    await saisir('salaires-0-montant', 'abc');
    await saisir('salaires-0-debut', '45/01/2019');
    await saisir('primes-2025', 'x');
    el('formulaire')!.dispatchEvent(new Event('submit'));
    await rafraichir();
    http.expectNone(`${URL}/7/situation/revenus`);
    expect([...page.querySelectorAll('[aria-invalid="true"]')].map((e) => e.id)).toEqual(['salaires-0-montant', 'salaires-0-debut', 'primes-2025']);

    await saisir('salaires-0-montant', '4 500');
    await saisir('salaires-0-contrat', 'CDI');
    await saisir('salaires-0-debut', '02/09/2019');
    await saisir('primes-2025', '3000');
    await saisir('independant-2023', '42000');
    await saisir('loyersRecus', '600');
    const corps = await envoyer('situation/revenus', { dossier: { ...COMPLET, version: 5, etape: 'CHARGES', aCompleter: ['CHARGES', 'EPARGNE'] }, situation: DECLAREE });
    expect(corps).toEqual({
      version: 4, versionSituation: 0, salaires: [{ numero: null, montant: 4500, contrat: 'CDI', debut: '2019-09-02' }], primes: { 2025: 3000, 2024: null },
      independant: { 2025: null, 2024: null, 2023: 42000 }, pensionsRecues: null, loyersRecus: 600,
    });
    expect(texte('titre-etape')).toBe('Mes crédits et mon logement');
  });

  it('étape 5 : crédits de la banque affichés, crédits déclarés, « aucun crédit », loyer expliqué', async () => {
    const { page, el, texte, clic, saisir, envoyer, situer, rafraichir } = await ouvrir({}, { ...COMPLET, etape: 'CHARGES', aCompleter: ['CHARGES'] });
    await situer({ ...DECLAREE, messageCredits: 'Lecture impossible. Vous pouvez continuer.' });
    expect(texte('message-credits')).toContain('Vous pouvez continuer');
    expect(texte('credits-banque')).toContain('193,51 € par mois');
    expect(texte('reprise')).toContain('24 décembre 2026');
    expect(el('finit-avant-0')).toBeNull();
    expect(texte('finit-avant-1')).toContain('Se termine avant votre prêt');
    expect(page.querySelector('#loyerActuel-aide')!.textContent).toContain('n’est donc pas compté');
    expect(page.querySelector<HTMLSelectElement>('[id="credits-1-solde"]')!.value).toBe('');
    await saisir('credits-1-solde', 'non');
    await clic('retirer-credit-0');
    await clic('ajouter-credit');
    await saisir('credits-1-dateFin', '99/99/2030');
    await saisir('credits-1-mensualite', '-3');
    el('formulaire')!.dispatchEvent(new Event('submit'));
    await rafraichir();
    expect([...page.querySelectorAll('[aria-invalid="true"]')].map((e) => e.id)).toEqual(['credits-1-mensualite', 'credits-1-dateFin']);
    await clic('retirer-credit-1');
    expect(await envoyer('situation/charges', { message: 'x', champs: { credits: 'Ajoutez vos crédits' } }, 400)).toEqual({
      version: 4, versionSituation: 3, aucunCredit: false, loyerActuel: 900, pensionVersee: 300,
      credits: [{ id: 6, type: 'TRAVAUX', mensualite: 80, capitalRestant: 300, dateFin: '2027-02-28', banque: null, solde: false }],
    });
    expect(document.activeElement).toBe(el('aucun-credit'));
    el('aucun-credit')!.dispatchEvent(new Event('change'));
    await rafraichir();
    expect(el('ajouter-credit')).toBeNull();
    const corps = await envoyer('situation/charges', { message: 'Votre situation a été modifiée ailleurs.', champs: {} }, 412) as { aucunCredit: boolean; credits: object[] };
    expect([corps.aucunCredit, corps.credits]).toEqual([true, []]);
    expect(texte('message')).toContain('modifiée ailleurs');
    expect(el('derniere-version')).not.toBeNull();
  });

  it('étape 6 : comptes avec leur solde, PER selon le projet, foyer', async () => {
    const { page, el, texte, clic, saisir, envoyer, situer, rafraichir } = await ouvrir({}, { ...COMPLET, etape: 'EPARGNE', aCompleter: ['EPARGNE'] });
    await situer({ ...DECLAREE, messageComptes: 'Comptes illisibles.', epargne: { ...DECLAREE.epargne, declaration: { le: '2025-11-01T10:00:00+01:00', aVerifier: true } } });
    expect(texte('a-verifier')).toContain('1er novembre 2025');
    expect(texte('message-comptes')).toBe('Comptes illisibles.');
    expect(page.querySelector('[id="comptes-COMPTE_COURANT:12-aide"]')!.textContent!.replace(/\s/g, ' ')).toBe('Solde : 1 240,50 €');
    await clic('ajouter-epargne');
    await clic('retirer-epargne-1');
    const montant = page.querySelector<HTMLInputElement>('[id="comptes-COMPTE_COURANT:12"]')!;
    montant.value = 'abc';
    montant.dispatchEvent(new Event('input'));
    el('formulaire')!.dispatchEvent(new Event('submit'));
    await rafraichir();
    expect(document.activeElement).toBe(montant);
    montant.value = '500';
    montant.dispatchEvent(new Event('input'));
    await saisir('epargnes-0-utilise', '');
    await saisir('enfants', 'deux');
    expect(await envoyer('situation/epargne', { dossier: { ...COMPLET, version: 7 }, situation: DECLAREE })).toEqual({
      version: 4, versionSituation: 3, comptes: [{ cle: 'COMPTE_COURANT:12', utilise: 500 }], epargnes: [{ id: 9, type: 'PER', montant: 8000, utilise: null }], adultes: 2, enfants: null,
    });
    expect(texte('titre-etape')).toBe('Récapitulatif');

    TestBed.resetTestingModule();
    const secondaire = await ouvrir({}, { ...COMPLET, etape: 'EPARGNE' });
    await secondaire.situer({ ...SITUATION, epargne: { ...SITUATION.epargne, perPropose: false } });
    expect(secondaire.texte('sans-per')).toContain('résidence principale');
    await secondaire.clic('ajouter-epargne');
    expect([...secondaire.page.querySelectorAll('[id="epargnes-0-type"] option')].map((o) => (o as HTMLOptionElement).value)).not.toContain('PER');
  });

  it('récapitulatif : revenus comptés, taux d’effort et confirmation datée, à refaire après un changement', async () => {
    const { page, http, el, texte, situer, rafraichir } = await ouvrir({}, { ...COMPLET, confirmationARefaire: true });
    await situer(DECLAREE);
    for (const t of ['250,00 €(à étudier)', '420,00 € comptés (70 %)', '- 300,00 €', '5 020,00 €']) {
      expect(texte('recap-revenus')).toContain(t);
    }
    expect(texte('recap-charges')).toContain('soldé avec ce projet, non compté');
    expect(texte('recap-charges')).toContain('se termine avant votre prêt');
    expect(texte('recap-charges')).toContain('non compté : résidence principale');
    expect(texte('recap-epargne')).toContain('2 adultes, 1 enfant à charge');
    expect(texte('recap-epargne')).toContain('3 000,00 € à utiliser');
    expect(texte('taux-effort')).toBe('36,17 %');
    expect(texte('message-effort')).toContain('Vous pouvez continuer');
    expect(page.textContent).not.toMatch(/accord(é|ée)\b|garanti\b|refus/i);
    expect(texte('a-refaire')).toContain('à refaire');
    expect(el('enregistre')).toBeNull();

    const confirmer = async (reponse: object, statut = 200) => {
      el('confirmation')!.dispatchEvent(new Event('submit'));
      await rafraichir();
      const demande = http.expectOne({ method: 'POST', url: `${URL}/7/confirmation` });
      demande.flush(reponse, statut === 200 ? undefined : { status: statut, statusText: 'Refus' });
      await rafraichir();
      return demande.request.body;
    };
    expect(await confirmer({ message: 'x', champs: { exact: 'Cochez cette case' } }, 400)).toEqual({ version: 4, versionSituation: 3, exact: false });
    expect(document.activeElement).toBe(el('exact'));
    el('exact')!.dispatchEvent(new Event('change'));
    expect(await confirmer({ dossier: { ...COMPLET, confirmeLe: '2026-12-24T11:00:00+01:00' }, situation: DECLAREE })).toMatchObject({ exact: true });
    expect(texte('confirme')).toContain('24 décembre 2026');
    expect(texte('enregistre')).toBe('Votre dossier est enregistré. Il vous reste à déposer vos documents.');
    expect(texte('statut')).toContain('En préparation');
  });

  it('CU-604 : dossier confirmé, il s’ouvre sur les documents ; un dépôt met à jour la date d’effacement ; à refaire ou clôturé, ils restent accessibles', async () => {
    const documents = { recus: 0, obligatoires: 1, complet: false, messageDepot: null, environnementTest: false, aucunCompteAilleurs: false, choixComptesPossible: true, documents: [{ cle: 'IMPOTS-0', titre: 'Avis d’imposition', aFournir: '', utilite: '', etat: 'A_DEPOSER', raison: null, le: null, depot: true, suppression: false, fichiers: [] }] };
    const confirme = { ...COMPLET, confirmeLe: '2026-12-24T11:00:00+01:00' };
    const { page, http, el, texte, clic, situer, rafraichir } = await ouvrir({}, confirme);
    expect(texte('etape')).toBe('Étape 8 sur 10 : Mes documents');
    http.expectNone(`${URL}/7/situation`);
    http.expectOne(`${URL}/7/documents`).flush(documents);
    await rafraichir();
    page.querySelector('.depot')!.dispatchEvent(Object.assign(new Event('drop'), { dataTransfer: { files: [new File(['x'], 'a.pdf')] } }));
    await rafraichir();
    await clic('precedent');
    expect(texte('confirmer-sortie')).toBe('Votre fichier est en cours d’envoi. Si vous quittez, il ne sera peut-être pas enregistré.ResterQuitter');
    await clic('rester');
    await clic('precedent');
    http.expectOne({ method: 'POST', url: `${URL}/7/documents` }).flush({ ...documents, recus: 1 });
    http.expectOne(`${URL}/7`).flush({ ...confirme, effaceLe: '2027-07-13' });
    await rafraichir();
    expect(texte('effacement')).toContain('13 juillet 2027');
    // Envoi terminé pendant la question : elle se ferme, la cliente reste, le focus revient au document.
    expect(el('confirmer-sortie')).toBeNull();
    expect(document.activeElement?.id).toBe('fichier-IMPOTS-0');
    expect(texte('etape')).toContain('Mes documents');
    await clic('precedent');
    await situer(DECLAREE);
    await clic('vers-documents');
    expect(document.activeElement).toBe(el('titre-etape'));

    TestBed.resetTestingModule();
    document.body.replaceChildren();
    const aRefaire = await ouvrir({}, { ...COMPLET, confirmationARefaire: true });
    expect(aRefaire.texte('a-refaire')).toContain('Vos documents déjà déposés sont gardés.');
    expect(aRefaire.el('aller-DOCUMENTS')).not.toBeNull();
    TestBed.resetTestingModule();
    const jamais = await ouvrir({}, COMPLET);
    expect(jamais.el('aller-DOCUMENTS')).toBeNull();
    TestBed.resetTestingModule();
    const cloture = await ouvrir({}, { ...confirme, compteRequis: 'Compte clôturé.' });
    cloture.http.expectOne(`${URL}/7/documents`).flush(documents);
    expect(cloture.el('documents-lecture')).not.toBeNull();
    cloture.http.expectOne(`${URL}/7/plan`).flush({ dossier: { ...confirme, compteRequis: 'Compte clôturé.' }, plan: { ...PLAN, lecture: 'Compte clôturé.' } });
    await cloture.rafraichir();
    expect(cloture.el('plan-lecture')!.querySelector('[data-test="colonnes"]')).not.toBeNull();
    expect(cloture.el('valider-plan')).toBeNull();
  });

  it('CU-605 : le plan suit les documents ; sa durée est celle du dossier ; situation relue ; l’envoi est à l’étape 10', async () => {
    const documents = { recus: 1, obligatoires: 1, complet: true, messageDepot: null, environnementTest: false, aucunCompteAilleurs: false, choixComptesPossible: true, documents: [] };
    const confirme = { ...COMPLET, confirmeLe: '2026-12-24T11:00:00+01:00' };
    const { page, http, el, texte, clic, saisir, situer, rafraichir } = await ouvrir({}, confirme);
    http.expectOne(`${URL}/7/documents`).flush(documents);
    await rafraichir();
    expect(texte('complet')).toBe('Tous vos documents sont reçus.');
    expect(page.querySelector('[data-fonctionnalite="envoi-dossier-immo"]')).toBeNull();
    await clic('vers-plan');
    expect(texte('etape')).toBe('Étape 9 sur 10 : Mon plan de financement');
    expect(document.activeElement).toBe(el('titre-etape'));
    http.expectOne(`${URL}/7/plan`).flush({ dossier: confirme, plan: PLAN });
    http.expectOne(`${URL}/7/documents`).flush(documents);
    await rafraichir();
    expect(page.querySelector('[data-fonctionnalite="envoi-dossier-immo"]')).toBeNull();
    expect(texte('assurance-fermee')).toBe('Validez votre plan pour choisir votre assurance.');
    expect(el('vers-assurance')).toBeNull();
    expect(el('aller-ASSURANCE')).toBeNull();

    await saisir('dureeAns', '25');
    await clic('precedent');
    expect(texte('confirmer-sortie')).toContain('Vos dernières réponses ne sont pas enregistrées.');
    await clic('rester');
    el('choix')!.dispatchEvent(new Event('submit'));
    await rafraichir();
    http.expectOne({ method: 'PUT', url: `${URL}/7/plan` }).flush({ dossier: { ...confirme, version: 5, dureeAns: 25, decalageMois: 24, effaceLe: '2027-07-20' }, plan: { ...PLAN, plan: { ...PLAN.plan, dureeAns: 25 } } });
    await rafraichir();
    expect(texte('effacement')).toContain('20 juillet 2027');

    await clic('aller-RECAPITULATIF');
    http.expectOne(`${URL}/7/documents`).flush(documents);
    await situer(DECLAREE);
    expect(texte('recap-pret')).toContain('25 ans');
    expect(texte('confirme')).toContain('24 décembre 2026');
    expect(page.textContent).not.toContain('Calculé sans début de remboursement décalé');
    await clic('aller-FINANCEMENT');
    expect(page.querySelector<HTMLInputElement>('#dureeAns')!.value).toBe('25');

    TestBed.resetTestingModule();
    document.body.replaceChildren();
    const sans = await ouvrir({}, COMPLET);
    expect(sans.el('recap-mensualite')).toBeNull();
    expect(sans.el('aller-PLAN')).toBeNull();
  });

  it('CU-606 : étape 10 ouverte après le plan ; mêmes montants au récapitulatif ; contrat cité avant de supprimer', async () => {
    const plan = { ...PLAN.plan!, decalageMois: 24, mensualitePendant: 677.27, mensualite: 1228.72, coutTotal: 114808, taegPct: 4.4, assuranceMensuelle: 27.27 };
    const assurance = { ouverte: true, planAJour: true, type: 'AUTRE' as const, nomAssureur: 'Assur Test', aRevoir: false, contratDepose: true };
    const dossier: Dossier = { ...COMPLET, confirmeLe: '2026-12-24T11:00:00+01:00', plan, assurance };
    const { page, http, texte, clic, situer, rafraichir } = await ouvrir({}, dossier);
    const vide = { recus: 0, obligatoires: 1, complet: false, messageDepot: null, environnementTest: false, aucunCompteAilleurs: false, choixComptesPossible: true, documents: [] };
    http.expectOne(`${URL}/7/documents`).flush(vide);
    await rafraichir();
    await clic('aller-ASSURANCE');
    expect(texte('etape')).toBe('Étape 10 sur 10 : Mon assurance');
    http.expectOne(`${URL}/7/assurance`).flush({ dossier, assurance: { lecture: null, ficheLe: null, garanties: [], banque: null, pretsEnCours: [], enCours: null, confirmee: null } });
    http.expectOne(`${URL}/7/documents`).flush(vide);
    await rafraichir();
    expect(page.querySelector('[data-fonctionnalite="envoi-dossier-immo"]')!.getAttribute('data-etat')).toBe('bientot');
    await clic('supprimer');
    expect(texte('confirmer-suppression')).toContain('Vos réponses sur ce projet et votre contrat d’assurance déposé seront effacés.');
    await clic('garder');
    await clic('aller-RECAPITULATIF');
    http.expectOne(`${URL}/7/documents`).flush(vide);
    await situer(DECLAREE);
    expect(texte('recap-pret')).toContain('Par mois, pendant les 24 mois de décalage677,27 €');
    expect(texte('recap-mensualite')).toBe('1 228,72 €');
    expect(texte('recap-assurance')).toBe('27,27 € (Assur Test, confirmée)');
    expect(texte('recap-taeg')).toBe('4,40 % (estimation)');

    TestBed.resetTestingModule();
    document.body.replaceChildren();
    const banque = await ouvrir({}, { ...dossier, assurance: { ...assurance, type: 'BANQUE', nomAssureur: null } });
    banque.http.expectOne(`${URL}/7/documents`).flush(vide);
    await banque.rafraichir();
    await banque.clic('aller-RECAPITULATIF');
    banque.http.expectOne(`${URL}/7/documents`).flush(vide);
    await banque.situer(DECLAREE);
    expect(banque.texte('recap-taeg')).toBe('4,40 %');

    TestBed.resetTestingModule();
    document.body.replaceChildren();
    const cloture = await ouvrir({}, { ...dossier, compteRequis: 'Compte clôturé.' });
    cloture.http.expectOne(`${URL}/7/assurance`).flush({ dossier, assurance: { lecture: 'Compte clôturé.', ficheLe: null, garanties: [], banque: null, pretsEnCours: [], enCours: null, confirmee: null } });
    await cloture.rafraichir();
    expect(cloture.el('assurance-lecture')!.querySelectorAll('button').length).toBe(0);
  });

  it('CU-604, recette : récapitulatif et suppression selon les documents reçus ; quitter pendant un envoi l’abandonne', async () => {
    const fichier = { id: 3, nom: 'a.pdf', format: 'PDF', taille: 9, deposeLe: '2026-12-24T11:00:00+01:00' };
    const documents = (complet: boolean, fichiers: object[]) => ({ recus: 0, obligatoires: 1, complet, messageDepot: null, environnementTest: false, aucunCompteAilleurs: false, choixComptesPossible: true, documents: [{ cle: 'IMPOTS-0', titre: 'Avis d’imposition', aFournir: '', utilite: null, etat: fichiers.length ? 'RECU' : 'A_DEPOSER', raison: null, le: null, depot: true, suppression: false, fichiers }] });
    const { page, http, el, texte, clic, situer, rafraichir } = await ouvrir({}, { ...COMPLET, confirmeLe: '2026-12-24T11:00:00+01:00' });
    const repondre = async (corps: object) => {
      http.expectOne({ method: 'GET', url: `${URL}/7/documents` }).flush(corps);
      await rafraichir();
    };
    const SANS = 'Vos réponses sur ce projet seront effacées. Vous ne pourrez pas les retrouver.';
    const AVEC = 'Vos réponses sur ce projet et vos documents déposés seront effacés. Vous ne pourrez pas les retrouver.';
    await repondre(documents(false, []));
    await clic('supprimer');
    expect(texte('confirmer-suppression')).toContain(SANS);
    await clic('garder');

    page.querySelector('.depot')!.dispatchEvent(Object.assign(new Event('drop'), { dataTransfer: { files: [new File(['x'], 'a.pdf')] } }));
    await rafraichir();
    const envoi = http.expectOne({ method: 'POST', url: `${URL}/7/documents` });
    await clic('precedent');
    await clic('quitter');
    expect(envoi.cancelled).toBe(true);
    expect(texte('etape')).toContain('Récapitulatif');
    await situer(DECLAREE);
    // Relue : le fichier a pu être enregistré juste avant l'abandon.
    await repondre(documents(false, [fichier]));
    expect(texte('enregistre')).toBe('Votre dossier est enregistré. Il vous reste à déposer vos documents.');
    expect(texte('vers-documents')).toBe('Déposer mes documents');
    await clic('supprimer');
    expect(texte('confirmer-suppression')).toContain(AVEC);
    await clic('garder');

    await clic('vers-documents');
    await repondre(documents(true, [fichier]));
    await clic('precedent');
    expect(texte('enregistre')).toBe('Votre dossier est enregistré. Tous vos documents sont reçus.');
    expect(texte('vers-documents')).toBe('Voir mes documents');
    // Liste illisible : par prudence, la question cite les documents.
    await clic('mes-dossiers');
    http.expectOne(URL).flush({ ...ACCUEIL, dossiers: [resume(COMPLET)] });
    await rafraichir();
    await clic('reprendre');
    http.expectOne(`${URL}/7`).flush({ ...COMPLET, confirmationARefaire: true });
    await rafraichir();
    http.match({ method: 'GET', url: `${URL}/7/documents` }).filter((r) => !r.cancelled).forEach((r) => r.flush(null, { status: 500, statusText: 'Panne' }));
    await clic('supprimer');
    expect(texte('confirmer-suppression')).toContain(AVEC);
    expect(el('message')).toBeNull();
  });

  it('taux « À calculer » avec sa raison ; situation illisible : message et nouvel essai ; suppression du dernier dossier', async () => {
    const recap = await ouvrir({}, { ...COMPLET, aCompleter: ['REVENUS'], messageSuppression: 'Votre situation est gardée jusqu’au 24/12/2027.' });
    await recap.situer(SITUATION);
    expect(recap.texte('taux-effort')).toBe('À calculer');
    expect(recap.texte('a-calculer')).toBe('Complétez vos revenus.');
    expect(recap.texte('a-completer')).toContain('« Mes revenus »');
    expect(recap.el('confirmation')).toBeNull();
    await recap.clic('supprimer');
    expect(recap.texte('confirmer-suppression')).toContain('gardée jusqu’au 24/12/2027');

    TestBed.resetTestingModule();
    const panne = await ouvrir({}, { ...COMPLET, etape: 'REVENUS' });
    panne.http.expectOne(`${URL}/7/situation`).flush('', { status: 500, statusText: 'Panne' });
    await panne.rafraichir();
    expect(panne.texte('message')).toContain('Réessayez');
    await panne.clic('reessayer');
    panne.http.expectOne(`${URL}/7`).flush({ ...COMPLET, etape: 'REVENUS' });
    await panne.rafraichir();
    await panne.situer(DECLAREE);
    expect(panne.el('formulaire')).not.toBeNull();
  });

  it('saisie non enregistrée : question avant une autre étape ou « Mes dossiers » ; Rester et Échap gardent la saisie', async () => {
    const { page, http, el, texte, clic, saisir, rafraichir } = await ouvrir({}, FINANCEMENT);
    const apport = () => page.querySelector<HTMLInputElement>('#apport')!;
    await saisir('apport', '70120');
    for (const bouton of ['precedent', 'aller-PROJET', 'mes-dossiers']) {
      el(bouton)!.focus();
      await clic(bouton);
      expect(texte('confirmer-sortie')).toContain('Vos dernières réponses ne sont pas enregistrées. Voulez-vous quitter cette étape ?');
      expect(document.activeElement).toBe(el('rester'));
      for (const touche of [{ key: 'Tab' }, { key: 'Tab', shiftKey: true }]) {
        document.activeElement!.dispatchEvent(new KeyboardEvent('keydown', { ...touche, bubbles: true, cancelable: true }));
      }
      expect(document.activeElement).toBe(el('rester'));
      if (bouton === 'precedent') {
        await clic('rester');
      } else {
        document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
        await rafraichir();
      }
      expect(el('confirmer-sortie')).toBeNull();
      expect(document.activeElement).toBe(el(bouton));
      expect(texte('titre-etape')).toBe('Apport et durée');
      expect(apport().value).toBe('70120');
    }
    http.expectNone(URL);
    await clic('precedent');
    await clic('quitter');
    expect(texte('titre-etape')).toBe('Coût et frais');
    expect(el('confirmer-sortie')).toBeNull();
  });

  it('sans modification, ou valeur remise comme avant : aucune question ; après un refus du serveur, la question reste posée', async () => {
    const { el, texte, clic, saisir } = await ouvrir({}, FINANCEMENT);
    await saisir('apport', '5');
    await saisir('apport', '');
    await clic('precedent');
    expect(el('confirmer-sortie')).toBeNull();
    expect(texte('titre-etape')).toBe('Coût et frais');
    TestBed.resetTestingModule();
    const refuse = await ouvrir({}, FINANCEMENT);
    await refuse.saisir('dureeAns', '30');
    await refuse.envoyer('financement', { message: 'x', champs: { dureeAns: 'De 10 à 25 ans' } }, 400);
    await refuse.clic('precedent');
    expect(refuse.el('confirmer-sortie')).not.toBeNull();
  });

  it('chaque étape de la situation repère une modification, et seulement une modification', async () => {
    for (const [etape, champ, valeur] of [['REVENUS', 'primes-2024', '10'], ['CHARGES', 'loyerActuel', '1'], ['EPARGNE', 'enfants', '3']] as const) {
      TestBed.resetTestingModule();
      const { el, clic, saisir, situer } = await ouvrir({}, { ...COMPLET, etape });
      await situer(DECLAREE);
      await saisir(champ, valeur);
      await clic('precedent');
      expect(el('confirmer-sortie'), etape).not.toBeNull();
      await clic('quitter');
      expect(el('confirmer-sortie'), etape).toBeNull();
      await clic('mes-dossiers');
      expect(el('confirmer-sortie'), etape).toBeNull();
    }
  });

  it('lien qui quitte la page : la sortie attend la réponse ; session fermée : jamais bloquée ; onglet fermé : avertissement du navigateur', async () => {
    const { composant, clic, saisir, el, rafraichir } = await ouvrir({}, VIDE);
    const fermer = () => {
      const evenement = new Event('beforeunload', { cancelable: true });
      window.dispatchEvent(evenement);
      return evenement.defaultPrevented;
    };
    const saisies = TestBed.inject(SaisiesEnCours);
    saisies.sessionOuverte('12345678');
    expect(await composant.peutQuitter()).toBe(true);
    expect(fermer()).toBe(false);
    await saisir('commune', 'Bordeaux');
    expect(fermer()).toBe(true);
    for (const [bouton, attendu] of [['rester', false], ['quitter', true]] as const) {
      const reponse = composant.peutQuitter();
      await rafraichir();
      await clic(bouton);
      expect(await reponse).toBe(attendu);
    }
    saisies.sessionFermee();
    expect(composant.peutQuitter()).toBe(true);
    expect(el('confirmer-sortie')).toBeNull();
  });

  it('interrupteur désactivé ou panne : message et bouton Réessayer', async () => {
    TestBed.configureTestingModule({ imports: [DossierImmoPage], providers: [provideHttpClient(), provideHttpClientTesting()] });
    const fixture = TestBed.createComponent(DossierImmoPage);
    const http = TestBed.inject(HttpTestingController);
    http.expectOne(URL).flush({ message: 'Le dossier sera bientôt disponible.' }, { status: 409, statusText: 'Refus' });
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;
    expect(page.querySelector('[data-test="message"]')!.textContent).toBe('Le dossier sera bientôt disponible.');
    page.querySelector<HTMLButtonElement>('[data-test="reessayer"]')!.click();
    http.expectOne(URL).flush('', { status: 500, statusText: 'Panne' });
    fixture.detectChanges();
    expect(page.querySelector('[data-test="message"]')!.textContent).toContain('Réessayez');
  });
});
