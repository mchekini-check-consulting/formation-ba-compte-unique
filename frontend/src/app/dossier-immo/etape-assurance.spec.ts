import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Assurance, ChoixAssurance } from './assurance';
import { Dossier } from './dossier-immo';
import { EtapeAssurance } from './etape-assurance';
import { ContenuPlan } from './plan';

const URL = '/api/backend/dossiers-credit-immo/7/assurance';
const DOSSIER = { id: 7, version: 9, confirmationARefaire: false, assurance: { ouverte: true, planAJour: true, type: null, nomAssureur: null, aRevoir: false, contratDepose: false } } as unknown as Dossier;
const LE = '2026-12-25T10:00:00+01:00';
const BANQUE = { mensuel: 50, huitAns: 4800, total: 12000, tauxAnnuelPct: 0.5 };
const ASSURANCE: Assurance = {
  lecture: null, ficheLe: LE, banque: BANQUE, pretsEnCours: [], enCours: null, confirmee: null,
  garanties: [{ code: 'DECES', libelle: 'Décès', explication: 'l’assurance rembourse le prêt en cas de décès.' }],
};
const PLAN = { decalageMois: 0, mensualitePendant: null, mensualite: 1240.99, coutTotal: 101497.6, taegPct: 4.58 } as ContenuPlan;
const CHOIX: ChoixAssurance = {
  numero: 31, type: 'BANQUE', nomAssureur: null, etat: 'ACCEPTEE', sansQuestionnaire: true, cout: BANQUE, aRevoir: [], plan: PLAN, messageUsure: null, contrat: null,
  contratEfface: false, garantiesManquantes: [], texteRefus: null, demandeLe: LE, reponseLe: LE, confirmeLe: null,
};
const CONTRAT: ChoixAssurance = {
  ...CHOIX, numero: 32, type: 'AUTRE', nomAssureur: 'Assur Test', etat: 'EN_ETUDE', sansQuestionnaire: false, cout: { mensuel: 30, huitAns: 2880, total: 7200, tauxAnnuelPct: 0.3 }, plan: null,
  contrat: { id: 4, nom: 'contrat.pdf', format: 'PDF', taille: 2048, deposeLe: LE }, contratEfface: true,
};
const CREDIT = { id: 5, capitalRestant: 80000, banque: 'Banque A', part: null };

async function ouvrir(assurance: Assurance | null = ASSURANCE, compteCloture = false, dossier = DOSSIER) {
  TestBed.configureTestingModule({ imports: [EtapeAssurance], providers: [provideHttpClient(), provideHttpClientTesting()] });
  const fixture = TestBed.createComponent(EtapeAssurance);
  fixture.componentRef.setInput('dossierId', 7);
  fixture.componentRef.setInput('compteCloture', compteCloture);
  document.body.appendChild(fixture.nativeElement);
  const [lu, aller] = [vi.fn(), vi.fn()];
  fixture.componentInstance.lu.subscribe(lu);
  fixture.componentInstance.aller.subscribe(aller);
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
  const saisir = async (id: string, valeur: string) => {
    const champ = page.querySelector<HTMLInputElement>(`[id="${id}"]`)!;
    champ.value = valeur;
    champ.dispatchEvent(new Event('input'));
    await rafraichir();
  };
  const deposer = async (fichier: File) => {
    const champ = el<HTMLInputElement>('fichier-contrat')!;
    Object.defineProperty(champ, 'files', { value: [fichier], configurable: true });
    champ.dispatchEvent(new Event('change'));
    await rafraichir();
  };
  const envoyer = async (formulaire: string) => {
    el(formulaire)!.dispatchEvent(new Event('submit'));
    await rafraichir();
  };
  const repondre = async (method: string, url: string, corps: object, statut = 200) => {
    const demande = http.expectOne({ method, url });
    demande.flush(corps, statut === 200 ? undefined : { status: statut, statusText: 'Refus' });
    await rafraichir();
    return demande.request.body;
  };
  const couper = async (method: string, url: string) => {
    http.expectOne({ method, url }).error(new TypeError('Failed to fetch') as unknown as ProgressEvent);
    await rafraichir();
  };
  await rafraichir();
  if (assurance) {
    await repondre('GET', URL, { dossier, assurance });
  }
  const vers = (a: Assurance, version = 10) => ({ dossier: { ...dossier, version }, assurance: a });
  return { page, http, el, texte, clic, saisir, deposer, envoyer, repondre, couper, rafraichir, lu, aller, vers, composant: fixture.componentInstance };
}

const pdf = (taille = 4) => new File([new Uint8Array(taille)], 'contrat.pdf', { type: 'application/pdf' });

// CU-606 : étape « Mon assurance ».
describe('Mon assurance', () => {
  afterEach(() => document.body.replaceChildren());

  it('fiche, garanties expliquées, coût de la banque et envoi « Bientôt » ; aucune question de santé', async () => {
    const { page, texte, lu } = await ouvrir({ ...ASSURANCE, ficheLe: null });
    expect(texte('fiche-le')).toBe('Ouvrez cette fiche avant de choisir.');
    expect(texte('garanties')).toBe('Décès : l’assurance rembourse le prêt en cas de décès.');
    const offre = page.querySelector('.offre')!.textContent!.replace(/[\s\u00a0\u202f]+/g, ' ');
    for (const montant of ['50,00 €', '4 800,00 €', '12 000,00 €', '0,50 %']) {
      expect(offre).toContain(montant);
    }
    expect(page.textContent).toContain('Ne déposez pas de questionnaire de santé ni de document médical.');
    expect(page.querySelector('[data-fonctionnalite="envoi-dossier-immo"]')!.getAttribute('data-etat')).toBe('bientot');
    expect(lu).toHaveBeenCalledWith(DOSSIER);
  });

  it('banque choisie : un double clic n’envoie qu’une demande ; montants à confirmer renvoyés ; focus sur le résultat', async () => {
    const { el, texte, clic, envoyer, repondre, vers } = await ouvrir();
    await envoyer('choix-banque');
    await envoyer('choix-banque');
    expect(await repondre('POST', `${URL}/banque`, vers({ ...ASSURANCE, enCours: CHOIX }))).toEqual({ version: 9, parts: {}, effacerContrat: false });
    expect(texte('etat-assurance')).toBe('Acceptée, sans question de santé');
    expect(document.activeElement).toBe(el('titre-en-cours'));
    expect(texte('annonce-assurance')).toBe('l’assurance de la banque : Acceptée.');
    expect(texte('apres')).toContain('1 240,99 €');
    expect(el('banque-choisie')).not.toBeNull();
    await clic('confirmer-assurance');
    await clic('confirmer-assurance');
    const corps = await repondre('POST', `${URL}/confirmation`, vers({ ...ASSURANCE, confirmee: { ...CHOIX, plan: null, confirmeLe: LE } }, 11));
    expect(corps).toEqual({ version: 10, numero: 31, mensualite: 1240.99, coutTotal: 101497.6, taegPct: 4.58, effacerContrat: false });
    expect(document.activeElement).toBe(el('titre-confirmee'));
    expect(texte('confirmee')).toContain('Confirmée le 25 décembre 2026.');
    expect(texte('annonce-assurance')).toContain('reste validé');
  });

  it('part assurée d’un prêt en cours : illisible ou absente, rien n’est envoyé ; correcte, elle part', async () => {
    const { page, composant, saisir, envoyer, repondre, vers } = await ouvrir({ ...ASSURANCE, pretsEnCours: [CREDIT] });
    for (const faux of ['', '50,5', '101']) {
      await saisir('part-5', faux);
      await envoyer('choix-banque');
      expect(document.activeElement?.id).toBe('part-5');
      expect(page.querySelector('#part-5-erreur')!.textContent).toContain('de 0 à 100 %');
    }
    await saisir('part-5', '50');
    expect(composant.modifiee()).toBe(true);
    await envoyer('choix-banque');
    expect((await repondre('POST', `${URL}/banque`, vers({ ...ASSURANCE, pretsEnCours: [{ ...CREDIT, part: 50 }], enCours: CHOIX }))).parts).toEqual({ 5: 50 });
    expect(composant.modifiee()).toBe(false);
  });

  it.each<[Partial<ChoixAssurance>, string, string]>([
    [{ etat: 'EN_ATTENTE', plan: null }, 'en-cours', 'En attente de la réponse de l’assureur'],
    [{ etat: 'A_ENVOYER', plan: null }, 'en-cours', 'Vos réponses sont gardées'],
    [{ etat: 'AVEC_CONDITIONS', cout: { ...BANQUE, mensuel: 75 } }, 'nouveau-prix', '75,00 € par mois au lieu de 50,00 €'],
    [{ etat: 'REFUSEE', plan: null }, 'recours', 'La convention AERAS'],
    [{ etat: 'REFUSEE', plan: null }, 'recours', 'Nous ne connaissons pas la raison et nous ne vous la demandons pas'],
    [{ messageUsure: 'TAEG au-dessus du taux d’usure.' }, 'usure-assurance', 'taux d’usure'],
    [{ ...CONTRAT, etat: 'REFUSEE', garantiesManquantes: [{ code: 'INVALIDITE', libelle: 'Invalidité', explication: '' }], texteRefus: 'Garantie absente.' }, 'refus-contrat', 'Garantie absente.'],
    [{ ...CONTRAT }, 'en-cours', 'En étude'],
    [{ aRevoir: ['La durée de remboursement a changé.'], plan: null }, 'a-revoir', 'La durée de remboursement a changé.'],
  ])('état affiché : %o', async (choix, zone, attendu) => {
    const { el, texte } = await ouvrir({ ...ASSURANCE, enCours: { ...CHOIX, sansQuestionnaire: false, ...choix } });
    expect(texte(zone).replace(/ +/g, ' ')).toContain(attendu);
    expect(el('confirmer-assurance') !== null).toBe(choix.plan === undefined && choix.etat !== 'REFUSEE');
    expect(el('choisir-banque')?.textContent ?? '').toContain(choix.etat === 'A_ENVOYER' ? 'Envoyer de nouveau' : '');
  });

  it('autre assureur : montants illisibles et fichier trop lourd refusés ici ; envoi, puis refus du serveur sous les champs', async () => {
    const { page, el, saisir, deposer, envoyer, repondre, vers, texte } = await ouvrir();
    await saisir('nom', 'Assur Test');
    await saisir('coutTotal', 'sept mille');
    await envoyer('choix-autre');
    expect(document.activeElement?.id).toBe('coutTotal');
    await saisir('coutTotal', '7 200');
    await saisir('coutHuitAns', '2880,5');
    await deposer(pdf(10 * 1024 * 1024 + 1));
    await envoyer('choix-autre');
    expect(page.querySelector('#fichier-erreur')!.textContent).toContain('10 Mo');
    await deposer(pdf());
    await envoyer('choix-autre');
    await envoyer('choix-autre');
    expect(texte('annonce-assurance')).toContain('vérification de votre contrat');
    let corps = (await repondre('POST', `${URL}/autre`, { message: 'Vérifiez', champs: { coutHuitAns: 'Trop élevé' } }, 400)) as FormData;
    expect([...corps.keys()].sort()).toEqual(['coutHuitAns', 'coutTotal', 'effacerContrat', 'fichier', 'nom', 'version']);
    expect([corps.get('coutTotal'), corps.get('coutHuitAns'), corps.get('version')]).toEqual(['7200', '2880.5', '9']);
    expect(document.activeElement?.id).toBe('coutHuitAns');
    await envoyer('choix-autre');
    corps = (await repondre('POST', `${URL}/autre`, vers({ ...ASSURANCE, enCours: CONTRAT }))) as FormData;
    expect(corps.get('nom')).toBe('Assur Test');
    expect(document.activeElement).toBe(el('titre-en-cours'));
    expect(texte('contrat')).toContain('contrat.pdf');
  });

  it('recette, point 1 : après l’envoi d’un contrat, les champs affichent les valeurs enregistrées et seul le fichier est vidé', async () => {
    const { page, el, saisir, deposer, envoyer, repondre, vers } = await ouvrir();
    const affiche = () => ['nom', 'coutTotal', 'coutHuitAns'].map((id) => page.querySelector<HTMLInputElement>(`#${id}`)!.value);
    await saisir('nom', 'Assur Test');
    await saisir('coutTotal', '7300');
    await saisir('coutHuitAns', '2900');
    await deposer(pdf());
    const vider = vi.fn();
    Object.defineProperty(el('fichier-contrat')!, 'value', { set: vider, configurable: true });
    await envoyer('choix-autre');
    const enregistre = { ...CONTRAT, cout: { ...CONTRAT.cout, huitAns: 2900, total: 7300 } };
    await repondre('POST', `${URL}/autre`, vers({ ...ASSURANCE, enCours: enregistre }));
    expect(affiche()).toEqual(['Assur Test', '7300', '2900']);
    expect(vider).toHaveBeenCalledWith('');
    await envoyer('choix-autre');
    const corps = (await repondre('POST', `${URL}/autre`, vers({ ...ASSURANCE, enCours: enregistre }))) as FormData;
    expect([corps.get('coutTotal'), corps.get('fichier')]).toEqual(['7300', null]);
    expect(affiche()).toEqual(['Assur Test', '7300', '2900']);
  });

  it('recette, point 2 : TAEG et taux annuel sont une estimation avec un autre assureur, jamais avec la banque', async () => {
    const accepte = { ...CONTRAT, etat: 'ACCEPTEE' as const, plan: { ...PLAN, taegPct: 4.39 } };
    const autre = await ouvrir({ ...ASSURANCE, enCours: accepte, confirmee: { ...CHOIX, plan: null, confirmeLe: LE } });
    expect(autre.texte('apres')).toContain('TAEG4,39 % (estimation)');
    expect(autre.texte('en-cours')).toContain('0,30 % (estimation)');
    expect(autre.texte('confirmee')).not.toContain('estimation');
    expect(autre.page.querySelector('.offre')!.textContent).not.toContain('estimation');
    TestBed.resetTestingModule();
    document.body.replaceChildren();
    const banque = await ouvrir({ ...ASSURANCE, enCours: CHOIX });
    expect(banque.page.textContent).not.toContain('(estimation)');
  });

  it.each<[string, ChoixAssurance, string, string]>([
    ['en étude', CONTRAT, '10 jours ouvrés', 'Corrigez les coûts et renvoyez votre contrat'],
    ['en attente', { ...CHOIX, etat: 'EN_ATTENTE', sansQuestionnaire: false, plan: null }, 'Vous recevrez un e-mail', 'Choisissez de nouveau l’assurance de la banque'],
    ['avec conditions', { ...CHOIX, etat: 'AVEC_CONDITIONS', sansQuestionnaire: false, plan: null }, 'Vous pouvez l’accepter en confirmant', 'Choisissez de nouveau l’assurance de la banque'],
    ['à envoyer', { ...CHOIX, etat: 'A_ENVOYER', sansQuestionnaire: false, plan: null }, 'envoyez de nouveau votre demande', 'Choisissez de nouveau l’assurance de la banque'],
  ])('recette, point 3 : choix %s devenu « à revoir » : la raison et l’action, sans promesse de réponse', async (_, choix, promesse, action) => {
    const valable = await ouvrir({ ...ASSURANCE, enCours: choix });
    expect(valable.texte('en-cours')).toContain(promesse);
    TestBed.resetTestingModule();
    document.body.replaceChildren();
    const { texte } = await ouvrir({ ...ASSURANCE, enCours: { ...choix, aRevoir: ['La durée de remboursement a changé.'] } });
    expect(texte('en-cours')).not.toContain(promesse);
    expect(texte('en-cours')).not.toContain('La banque compare');
    expect(texte('a-revoir')).toContain('La durée de remboursement a changé.');
    expect(texte('a-revoir')).toContain(action);
  });

  it('contrat à revoir : renvoyé avec le même fichier et les coûts corrigés, sans question', async () => {
    const { el, texte, saisir, envoyer, repondre, vers, page } = await ouvrir({ ...ASSURANCE, confirmee: { ...CONTRAT, etat: 'ACCEPTEE', confirmeLe: LE, aRevoir: ['Le montant de votre prêt a changé.'] } });
    expect(texte('a-revoir')).toContain('avec le même fichier ou un autre');
    expect(texte('meme-contrat')).toContain('contrat.pdf');
    expect(page.querySelector<HTMLInputElement>('#coutTotal')!.value).toBe('7200');
    await saisir('coutTotal', '7000');
    await envoyer('choix-autre');
    expect(el('question-contrat')).toBeNull();
    const corps = (await repondre('POST', `${URL}/autre`, vers({ ...ASSURANCE, enCours: CONTRAT }))) as FormData;
    expect([corps.get('coutTotal'), corps.get('fichier')]).toEqual(['7000', null]);
  });

  it('contrat effacé : question d’abord, « Garder » ou Échap n’envoie rien et rend le focus, « Continuer » envoie l’accord', async () => {
    const { http, el, texte, clic, envoyer, repondre, rafraichir, vers } = await ouvrir({ ...ASSURANCE, enCours: CONTRAT });
    el('choisir-banque')!.focus();
    await envoyer('choix-banque');
    expect(texte('question-contrat')).toContain('Votre contrat déposé sera effacé. Continuer ?');
    expect(document.activeElement).toBe(el('garder-contrat'));
    el('question-contrat')!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    await rafraichir();
    expect(el('question-contrat')).toBeNull();
    expect(document.activeElement).toBe(el('choisir-banque'));
    http.expectNone(`${URL}/banque`);
    await envoyer('choix-banque');
    await clic('effacer-contrat');
    expect((await repondre('POST', `${URL}/banque`, vers({ ...ASSURANCE, enCours: CHOIX }))).effacerContrat).toBe(true);
  });

  it('confirmer une autre assurance que le contrat confirmé : même question', async () => {
    const { el, clic, repondre, vers } = await ouvrir({ ...ASSURANCE, enCours: CHOIX, confirmee: { ...CONTRAT, etat: 'ACCEPTEE', confirmeLe: LE } });
    await clic('confirmer-assurance');
    expect(el('question-contrat')).not.toBeNull();
    await clic('effacer-contrat');
    expect((await repondre('POST', `${URL}/confirmation`, vers({ ...ASSURANCE, confirmee: { ...CHOIX, confirmeLe: LE } }))).effacerContrat).toBe(true);
  });

  it.each([409, 412, 503])('erreur %i : message au milieu de l’écran avec le focus, saisie gardée', async (statut) => {
    const { el, texte, saisir, envoyer, repondre, clic, vers, page } = await ouvrir();
    const defiler = vi.fn();
    HTMLElement.prototype.scrollIntoView = defiler;
    await saisir('nom', 'Assur Test');
    await envoyer('choix-banque');
    await repondre('POST', `${URL}/banque`, { message: 'Refus.', champs: {} }, statut);
    if (statut === 409) {
      await repondre('GET', URL, vers(ASSURANCE));
    }
    expect(texte('erreur-assurance')).toBe('Refus.');
    expect(document.activeElement).toBe(el('erreur-assurance'));
    expect(defiler.mock.contexts.at(-1)).toBe(el('erreur-assurance'));
    expect(defiler).toHaveBeenLastCalledWith({ block: 'center' });
    expect(page.querySelector<HTMLInputElement>('#nom')!.value).toBe('Assur Test');
    if (statut === 412) {
      expect(el<HTMLButtonElement>('choisir-banque')!.disabled).toBe(true);
      await clic('derniere-version');
      await repondre('GET', URL, vers({ ...ASSURANCE, enCours: CHOIX }));
      expect(el('erreur-assurance')).toBeNull();
      expect(document.activeElement).toBe(el('titre-en-cours'));
    }
    delete (HTMLElement.prototype as Partial<HTMLElement>).scrollIntoView;
  });

  it('réseau coupé : jamais le texte du navigateur ; l’état réel est relu', async () => {
    const { page, el, texte, envoyer, couper, repondre, vers } = await ouvrir();
    await envoyer('choix-banque');
    await couper('POST', `${URL}/banque`);
    await repondre('GET', URL, vers({ ...ASSURANCE, enCours: CHOIX }));
    expect(texte('erreur-assurance')).toContain('La connexion a été interrompue.');
    expect(el('en-cours')).not.toBeNull();
    expect(document.activeElement).toBe(el('erreur-assurance'));
    expect(page.textContent).not.toContain('Failed to fetch');
  });

  it('réseau coupé à l’ouverture : message simple et nouvel essai', async () => {
    const { el, texte, clic, couper, repondre, vers } = await ouvrir(null);
    await couper('GET', URL);
    expect(texte('erreur-assurance')).toBe('Votre demande n’a pas pu aboutir. Réessayez dans un instant.');
    await clic('recharger-assurance');
    await repondre('GET', URL, vers(ASSURANCE));
    expect(document.activeElement).toBe(el('titre-fiche'));
  });

  it('confirmation à refaire ou plan à revalider : lecture seule avec le chemin ; compte clôturé : aucun bouton', async () => {
    const lecture = { ...ASSURANCE, lecture: 'À refaire.', confirmee: { ...CONTRAT, etat: 'ACCEPTEE' as const, confirmeLe: LE } };
    for (const [etape, dossier] of [['RECAPITULATIF', { ...DOSSIER, confirmationARefaire: true }], ['PLAN', { ...DOSSIER, assurance: { ...DOSSIER.assurance, planAJour: false } }]] as const) {
      const { el, clic, aller } = await ouvrir(lecture, false, dossier);
      expect(el('choix-banque')).toBeNull();
      expect(el('choix-autre')).toBeNull();
      await clic('retour-etape');
      expect(aller).toHaveBeenCalledWith(etape);
      TestBed.resetTestingModule();
      document.body.replaceChildren();
    }
    const { page, texte } = await ouvrir(lecture, true);
    expect(texte('confirmee')).toContain('Assur Test');
    expect(page.querySelectorAll('button, input, a').length).toBe(0);
  });

  it('contrat téléchargé sous son nom ; échec : message', async () => {
    const { http, texte, clic, rafraichir } = await ouvrir({ ...ASSURANCE, enCours: CONTRAT });
    const noms: string[] = [];
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) { noms.push(this.download); });
    globalThis.URL.createObjectURL = () => 'blob:x';
    globalThis.URL.revokeObjectURL = () => undefined;
    const fichier = '/api/backend/dossiers-credit-immo/7/documents/fichiers/4';
    await clic('telecharger-contrat');
    http.expectOne(fichier).flush(new Blob(['x']));
    await rafraichir();
    expect(noms).toEqual(['contrat.pdf']);
    await clic('telecharger-contrat');
    http.expectOne(fichier).error(new ProgressEvent('error'));
    await rafraichir();
    expect(texte('erreur-assurance')).toContain('Réessayez');
    vi.restoreAllMocks();
  });

  it('fiche ouverte dans le dossier : sa date est relue, la saisie reste', async () => {
    const { page, http, texte, clic, saisir, repondre, rafraichir, vers } = await ouvrir({ ...ASSURANCE, ficheLe: null });
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
    globalThis.URL.createObjectURL = () => 'blob:x';
    globalThis.URL.revokeObjectURL = () => undefined;
    await saisir('nom', 'Assur Test');
    await clic('fiche-assurance');
    await repondre('POST', `${URL}/fiche`, { titre: 'Fiche', mention: null, parties: [] });
    await vi.waitFor(async () => {
      await rafraichir();
      http.expectOne({ method: 'GET', url: URL }).flush(vers(ASSURANCE));
    }, 15_000);
    await rafraichir();
    expect(texte('fiche-le')).toContain('25 décembre 2026');
    expect(page.querySelector<HTMLInputElement>('#nom')!.value).toBe('Assur Test');
    vi.restoreAllMocks();
  }, 20_000); // premier PDF : la bibliothèque est chargée à ce moment
});
