import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AccueilDossiers, Dossier } from './dossier-immo';
import { DossierImmoPage } from './dossier-immo-page';

const URL = '/api/backend/dossiers-credit-immo';
const DEPARTEMENTS = [{ code: '33', nom: 'Gironde' }];
const ACCUEIL: AccueilDossiers = { dossiers: [], simuleeLe: null, compteRequis: null, departements: DEPARTEMENTS };
const VIDE: Dossier = {
  id: 7, version: 1, statut: 'EN_PREPARATION', etape: 'PROJET', aCompleter: ['PROJET', 'COUT', 'FINANCEMENT'], modifieLe: '2026-12-24T10:00:00+01:00',
  effaceLe: '2027-06-24', simuleeLe: null, fraisACompleter: false,
  bien: { avancement: null, natureBien: null, usage: null, departement: null, commune: null, surface: null, dpe: null, loyerPrevu: null, dateLimite: null },
  cout: { prix: null, travaux: null, fraisAgence: null, fraisNotaire: null, proprietaireRecent: null }, fraisNotaireOrigine: null,
  coutTotal: null, apport: null, origines: [], dureeAns: null, montant: null, messageDateLimite: null, messageUsure: null, compteRequis: null,
};
const BIEN = { ...VIDE.bien, avancement: 'JE_CHERCHE' as const, natureBien: 'ANCIEN' as const, usage: 'RESIDENCE_PRINCIPALE' as const, departement: '33' };
const COUT: Dossier = { ...VIDE, version: 2, etape: 'COUT', aCompleter: ['COUT', 'FINANCEMENT'], bien: BIEN };
const FINANCEMENT: Dossier = {
  ...COUT, version: 3, etape: 'FINANCEMENT', aCompleter: ['FINANCEMENT'], coutTotal: 270120, fraisNotaireOrigine: 'SAISIS',
  cout: { prix: 250000, travaux: 0, fraisAgence: 0, fraisNotaire: 20120, proprietaireRecent: false },
};
const COMPLET: Dossier = { ...FINANCEMENT, version: 4, etape: 'RECAPITULATIF', aCompleter: [], apport: 70120, origines: ['EPARGNE', 'VENTE'], dureeAns: 20, montant: 200000 };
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
    const champ = page.querySelector<HTMLInputElement | HTMLSelectElement>(`#${nom}`)!;
    champ.value = valeur;
    champ.dispatchEvent(new Event(champ.tagName === 'SELECT' ? 'change' : 'input'));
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
  return { page, http, el, texte, clic, saisir, envoyer, rafraichir };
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
    await new Promise((r) => setTimeout(r, 350));
    const estimation = http.expectOne('/api/backend/simulateur-credit-immo/frais-notaire');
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
    await new Promise((r) => setTimeout(r, 350));
    const demande = plan.http.expectOne('/api/backend/simulateur-credit-immo/frais-notaire');
    expect(demande.request.body.typeBien).toBe('NEUF');
    demande.flush({ message: 'Indisponible.' }, { status: 409, statusText: 'Refus' });
    await plan.rafraichir();
    expect(plan.texte('non-estimes')).toBe('Indisponible.');
    expect(plan.page.querySelector('#fraisNotaire')).not.toBeNull();
  });

  it('étape 3 : origines, montant du prêt, puis récapitulatif « En préparation »', async () => {
    const { page, texte, el, saisir, envoyer, clic } = await ouvrir({}, FINANCEMENT);
    expect(el('origines')).toBeNull();
    await saisir('apport', '70120');
    await saisir('dureeAns', '20');
    for (const o of ['origine-EPARGNE', 'origine-VENTE', 'origine-AUTRE', 'origine-AUTRE']) {
      el(o)!.dispatchEvent(new Event('change'));
    }
    await clic('titre-etape');
    expect(texte('montant-pret')).toContain('200 000,00 €');
    expect(await envoyer('financement', { ...COMPLET, messageUsure: 'Vous pouvez continuer votre dossier.' })).toEqual({ version: 3, apport: 70120, origines: ['EPARGNE', 'VENTE'], dureeAns: 20 });
    expect(texte('montant')).toBe('200 000,00 €');
    expect(texte('recap-pret')).toContain('mon épargne, la vente d’un bien');
    expect(texte('recap-projet')).toContain('33 Gironde');
    expect(texte('message-usure')).toContain('Vous pouvez continuer');
    expect(texte('enregistre')).toBe('Votre dossier est enregistré. La suite sera bientôt disponible.');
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
    const { el, texte } = await ouvrir({}, { ...COUT, compteRequis: 'Un compte courant ouvert est nécessaire.' });
    expect(texte('compte-requis')).toContain('lire ou supprimer');
    expect(el('formulaire')).toBeNull();
    expect(el('recap-pret')).not.toBeNull();
    expect(el('supprimer')).not.toBeNull();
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
