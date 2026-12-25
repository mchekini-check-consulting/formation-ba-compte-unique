import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ResumeAssurance } from './assurance';
import { Dossier } from './dossier-immo';
import { EtapePlan } from './etape-plan';
import { ContenuPlan, Plan } from './plan';

const URL_PLAN = '/api/backend/dossiers-credit-immo/7/plan';
const SANS_ASSURANCE: ResumeAssurance = { ouverte: false, planAJour: false, type: null, nomAssureur: null, aRevoir: false, contratDepose: false };
const DOSSIER = { id: 7, version: 9, assurance: SANS_ASSURANCE } as Dossier;
const CONTENU: ContenuPlan = {
  natureBien: 'NEUF', usage: 'RESIDENCE_PRINCIPALE', prix: 250000, travaux: 0, fraisAgence: 5000, fraisNotaire: 18780, coutProjet: 273780, apport: 73780, montant: 200000,
  dureeAns: 20, decalageMois: 0, jourPrelevement: null, mensualitePendant: null, mensualite: 1240.99, coutTotal: 101497.6, taegPct: 4.58, tauxNominalPct: 3.8, assuranceMensuelle: 50, tauxAnnuelAssurancePct: 0.5,
  garantiePct: 1.33, tauxUsurePct: 5.4, fraisDossier: 1000, fraisGarantie: 2660, aPrevoir: 77440,
};
const DECALE: ContenuPlan = { ...CONTENU, decalageMois: 24, jourPrelevement: 10, mensualitePendant: 700, mensualite: 1251.45, coutTotal: 120808, taegPct: 4.62, tauxNominalPct: 3.9 };
const duree = (dureeAns: number, choisie = false) => ({ dureeAns, mensualitePendant: null, mensualite: 1240.99, coutTotal: 101497.6, taegPct: 4.58, choisie, depasseUsure: false });
const PLAN: Plan = {
  lecture: null, plan: CONTENU, indisponible: null, decalagePossible: true, decalageRetire: 0, effetDecalage: null, durees: [duree(15), duree(20, true), duree(25)],
  tauxEffortPct: 27.58, effortACalculer: null, messageEffort: null, messageUsure: null, messageEpargne: null, valide: null,
};
const LE = '2026-12-25T10:00:00+01:00';

async function ouvrir(plan: Plan | null = PLAN, compteCloture = false) {
  TestBed.configureTestingModule({ imports: [EtapePlan], providers: [provideHttpClient(), provideHttpClientTesting()] });
  const fixture = TestBed.createComponent(EtapePlan);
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
  const choisir = async (champ: string, valeur: string) => {
    const liste = page.querySelector<HTMLSelectElement>(`#${champ}`)!;
    liste.value = valeur;
    liste.dispatchEvent(new Event('change'));
    await rafraichir();
  };
  const envoyer = async () => {
    el('choix')!.dispatchEvent(new Event('submit'));
    await rafraichir();
  };
  const repondre = async (method: string, url: string, corps: object, statut = 200) => {
    const demande = http.expectOne({ method, url });
    demande.flush(corps, statut === 200 ? undefined : { status: statut, statusText: 'Refus' });
    await rafraichir();
    return demande.request.body;
  };
  await rafraichir();
  if (plan) {
    await repondre('GET', URL_PLAN, { dossier: DOSSIER, plan });
  }
  return { page, http, el, texte, clic, choisir, envoyer, repondre, rafraichir, lu, aller, composant: fixture.componentInstance };
}

// CU-605 : étape « Mon plan de financement ».
describe('Mon plan de financement', () => {
  afterEach(() => document.body.replaceChildren());

  it('deux colonnes égales, argent à prévoir, comparaison sans durée conseillée, choix ultérieurs ; l’envoi est à l’étape 10', async () => {
    const { page, texte, el, lu, aller, clic } = await ouvrir();
    expect(texte('total-cout')).toBe('273 780,00 €');
    expect(texte('total-paie')).toBe('273 780,00 €');
    expect(texte('en-plus')).toContain('Total à prévoir, avec l’apport77 440,00 €');
    expect(texte('comparaison')).toContain('20 ans (votre choix)');
    expect(el('comparaison')!.children.length).toBe(3);
    expect(texte('phrase-duree')).toBe('Une durée plus longue baisse la mensualité, mais augmente le coût total.');
    expect(texte('garantie-assurance')).toContain('Estimation : vous choisirez votre assurance à la prochaine étape et votre garantie plus tard.');
    expect(texte('plus-tard')).toContain('6 mois d’intérêts sur la somme remboursée, ni 3 % du capital restant dû');
    expect(texte('plus-tard')).toContain('Ces possibilités seront précisées dans votre offre de prêt.');
    expect(texte('taux-effort')).toContain('27,58 %');
    expect(el('effet-decalage')).toBeNull();
    expect(page.textContent).not.toMatch(/conseill|recommand/i);
    expect(page.querySelector('[data-fonctionnalite="envoi-dossier-immo"]')).toBeNull();
    expect(texte('pret')).toContain('Assurance, par mois50,00 €');
    expect(texte('pret')).toContain('Taux annuel de l’assurance (sa part dans le TAEG)0,50 %');
    expect(lu).toHaveBeenCalledWith(DOSSIER);
    await clic('modifier-apport');
    expect(aller).toHaveBeenCalledWith('FINANCEMENT');
  });

  it.each<[Partial<ResumeAssurance>, string]>([
    [{ type: 'BANQUE' }, 'l’assurance de la banque, que vous avez confirmée'],
    [{ type: 'AUTRE', nomAssureur: 'Assur Test' }, 'votre assurance confirmée : Assur Test. Pour les autres durées'],
    [{ type: 'AUTRE', nomAssureur: 'Assur Test', aRevoir: true }, 'à revoir à l’étape « Mon assurance »'],
  ])('CU-606 : assurance du calcul indiquée %o', async (resume, phrase) => {
    const { texte, repondre } = await ouvrir(null);
    await repondre('GET', URL_PLAN, { dossier: { ...DOSSIER, assurance: { ...SANS_ASSURANCE, ...resume } }, plan: PLAN });
    expect(texte('garantie-assurance')).toContain(phrase);
    // Règle 19 : estimation avec un autre assureur seulement.
    const suffixe = resume.type === 'AUTRE' ? ' (estimation)' : '';
    expect(texte('pret')).toContain(`TAEG4,58 %${suffixe}Taux`);
    expect(texte('pret').includes('dans le TAEG)0,50 % (estimation)')).toBe(resume.type === 'AUTRE');
    expect(texte('comparaison').includes('(estimation)')).toBe(resume.type === 'AUTRE');
  });

  it('choix mis à jour : version envoyée, deux mensualités, coût du décalage et résultat annoncé ; saisie non mise à jour : pas de validation', async () => {
    const { http, texte, el, clic, choisir, envoyer, repondre, composant } = await ouvrir();
    expect(composant.modifiee()).toBe(false);
    await choisir('decalageMois', '24');
    await choisir('jourPrelevement', '10');
    expect(composant.modifiee()).toBe(true);
    await clic('valider-plan');
    http.expectNone(`${URL_PLAN}/validation`);
    expect(texte('erreur-plan')).toContain('Mettre à jour mon plan');
    expect(document.activeElement).toBe(el('erreur-plan'));

    await envoyer();
    await envoyer();
    const corps = await repondre('PUT', URL_PLAN, { dossier: { ...DOSSIER, version: 10 }, plan: { ...PLAN, plan: DECALE, effetDecalage: { cout: 19310.4, tauxPlusEleve: true }, durees: [{ ...duree(20, true), mensualitePendant: 700, depasseUsure: true }] } });
    expect(corps).toEqual({ version: 9, dureeAns: 20, decalageMois: 24, jourPrelevement: 10 });
    expect(el('erreur-plan')).toBeNull();
    expect(texte('annonce-plan')).toBe('Plan mis à jour. 700,00 € par mois pendant 24 mois, puis 1 251,45 €. Coût total 120 808,00 €, TAEG 4,62 %.');
    expect(texte('effet-decalage')).toContain('19 310,40 €');
    expect(texte('effet-decalage')).toContain('Ce montant comprend aussi un taux plus élevé, car votre prêt dure plus longtemps.');
    expect(texte('estimation-prudente')).toContain('comme si tout le prêt était versé le premier jour');
    expect(texte('duree-20')).toContain('TAEG au-dessus du taux d’usure.');
    expect(composant.modifiee()).toBe(false);
  });

  it('décalage sans changement de taux : pas de phrase sur le taux ; décalage impossible ou retiré : expliqué', async () => {
    const meme = await ouvrir({ ...PLAN, plan: DECALE, effetDecalage: { cout: 16400, tauxPlusEleve: false } });
    expect(meme.texte('effet-decalage')).not.toContain('taux plus élevé');
    TestBed.resetTestingModule();
    const impossible = await ouvrir({ ...PLAN, decalagePossible: false, decalageRetire: 24 });
    expect(impossible.page.querySelector('#decalageMois')).toBeNull();
    expect(impossible.texte('decalage-impossible')).toContain('au moins 10 % du coût total');
    expect(impossible.texte('decalage-retire')).toContain('24 mois est retiré');
    await impossible.envoyer();
    expect((await impossible.repondre('PUT', URL_PLAN, { dossier: DOSSIER, plan: PLAN })).decalageMois).toBe(0);
    expect(impossible.texte('annonce-plan')).toContain('1 240,99 € par mois. Coût total');
  });

  it('valider : montants affichés envoyés, jour manquant signalé sous son champ, puis « Validé le… » avec le focus', async () => {
    const { page, texte, el, clic, repondre } = await ouvrir();
    await clic('valider-plan');
    await repondre('POST', `${URL_PLAN}/validation`, { message: 'Vérifiez', champs: { jourPrelevement: 'Choisissez le jour' } }, 400);
    expect(document.activeElement?.id).toBe('jourPrelevement');
    expect(page.querySelector('#jourPrelevement-erreur')!.textContent).toContain('Choisissez le jour');
    await clic('valider-plan');
    const corps = await repondre('POST', `${URL_PLAN}/validation`, { dossier: DOSSIER, plan: { ...PLAN, valide: { le: LE, contenu: CONTENU, aRevalider: [] } } });
    expect(corps).toEqual({ version: 9, mensualite: 1240.99, coutTotal: 101497.6, taegPct: 4.58 });
    expect(texte('etat-plan')).toBe('Validé le 25 décembre 2026.');
    expect(document.activeElement).toBe(el('etat-plan'));
    expect(texte('annonce-plan')).toBe('Votre plan est validé.');
    expect(el('valider-plan')).toBeNull();
    expect(el('ancien-plan')).toBeNull();
  });

  it('à valider de nouveau : raisons, et ancien plan affiché avec le nouveau', async () => {
    const { texte, el } = await ouvrir({
      ...PLAN, valide: { le: LE, contenu: DECALE, aRevalider: ['Votre apport a changé.'] }, messageUsure: 'Usure dépassée.', messageEffort: 'Effort dépassé.', messageEpargne: 'Toute votre épargne.',
    });
    expect(texte('etat-plan')).toContain('À valider de nouveau.');
    expect(texte('etat-plan')).toContain('Votre apport a changé.');
    expect(texte('ancien-plan')).toContain('Mon plan validé le 25 décembre 2026');
    expect(texte('ancien-plan')).toContain('1 251,45 €');
    expect(el('valider-plan')).not.toBeNull();
    expect([texte('message-usure'), texte('message-effort'), texte('message-epargne')]).toEqual(['Usure dépassée.', 'Effort dépassé.', 'Toute votre épargne.']);
  });

  it('taux du jour absents : message, ni choix ni validation ; le plan validé reste visible', async () => {
    const { texte, el, composant } = await ouvrir({ ...PLAN, plan: null, indisponible: 'Les taux du jour ne sont pas disponibles.', durees: [], tauxEffortPct: null, effortACalculer: 'Revenez plus tard.', valide: { le: LE, contenu: CONTENU, aRevalider: [] } });
    expect(texte('indisponible')).toContain('taux du jour');
    expect(texte('etat-plan')).toBe('Validé le 25 décembre 2026.');
    expect(texte('ancien-plan')).toContain('273 780,00 €');
    expect(texte('taux-effort')).toContain('À calculer');
    expect(texte('effort-a-calculer')).toBe('Revenez plus tard.');
    expect(el('choix')).toBeNull();
    expect(el('valider-plan')).toBeNull();
    expect(composant.modifiee()).toBe(false);
  });

  it('confirmation à refaire : lecture seulement, avec le chemin ; compte clôturé : aucun bouton', async () => {
    const { texte, el, clic, aller } = await ouvrir({ ...PLAN, lecture: 'Votre confirmation est à refaire.' });
    expect(texte('lecture')).toBe('Votre confirmation est à refaire.');
    expect(el('colonnes')).not.toBeNull();
    for (const bouton of ['choix', 'valider-plan', 'modifier-apport']) {
      expect(el(bouton), bouton).toBeNull();
    }
    await clic('vers-recapitulatif');
    expect(aller).toHaveBeenCalledWith('RECAPITULATIF');
    TestBed.resetTestingModule();
    document.body.replaceChildren();
    const cloture = await ouvrir({ ...PLAN, lecture: 'Un compte courant ouvert est nécessaire.' }, true);
    expect(cloture.el('colonnes')).not.toBeNull();
    expect(cloture.page.querySelectorAll('button').length).toBe(0);
  });

  it('autre onglet : message, puis dernière version ; taux changés pendant la visite : plan recalculé, message gardé', async () => {
    const { texte, el, clic, choisir, envoyer, repondre } = await ouvrir();
    await choisir('dureeAns', '25');
    await envoyer();
    await repondre('PUT', URL_PLAN, { message: 'Modifié dans un autre onglet.', champs: {} }, 412);
    expect(texte('erreur-plan')).toBe('Modifié dans un autre onglet.');
    expect(el<HTMLButtonElement>('mettre-a-jour')!.disabled).toBe(true);
    await clic('derniere-version');
    await repondre('GET', URL_PLAN, { dossier: { ...DOSSIER, version: 12 }, plan: PLAN });
    expect(el('erreur-plan')).toBeNull();
    await clic('valider-plan');
    expect((await repondre('POST', `${URL_PLAN}/validation`, { message: 'Les taux ont changé.', champs: {} }, 409)).version).toBe(12);
    await repondre('GET', URL_PLAN, { dossier: DOSSIER, plan: { ...PLAN, plan: { ...CONTENU, mensualite: 1230 } } });
    expect(texte('erreur-plan')).toBe('Les taux ont changé.');
    expect(texte('pret')).toContain('1 230,00 €');
  });

  // Recette du PO, 25/12/2026 : le message était hors de l'écran et le focus perdu.
  it.each([
    ['mettre à jour', 412], ['mettre à jour', 409], ['mettre à jour', 503], ['valider', 412], ['valider', 409], ['valider', 503],
  ])('%s, erreur %i : focus sur le message, amené au milieu de l’écran', async (action, statut) => {
    const { el, texte, clic, envoyer, repondre } = await ouvrir();
    const defiler = vi.fn();
    HTMLElement.prototype.scrollIntoView = defiler;
    if (action === 'valider') {
      await clic('valider-plan');
      await repondre('POST', `${URL_PLAN}/validation`, { message: 'Refus.', champs: {} }, statut);
    } else {
      await envoyer();
      await repondre('PUT', URL_PLAN, { message: 'Refus.', champs: {} }, statut);
    }
    expect(document.activeElement).toBe(el('erreur-plan'));
    expect(defiler.mock.contexts.at(-1)).toBe(el('erreur-plan'));
    expect(defiler).toHaveBeenLastCalledWith({ block: 'center' });
    if (statut === 409) {
      defiler.mockClear();
      await repondre('GET', URL_PLAN, { dossier: DOSSIER, plan: { ...PLAN, valide: { le: LE, contenu: DECALE, aRevalider: ['Les taux ont changé.'] } } });
      expect(texte('erreur-plan')).toBe('Refus.');
      expect(document.activeElement).toBe(el('erreur-plan'));
      expect(defiler.mock.contexts).toEqual([el('erreur-plan')]);
    }
    delete (HTMLElement.prototype as Partial<HTMLElement>).scrollIntoView;
  });

  it('mise à jour réussie : focus sur « Mon prêt », annonce inchangée', async () => {
    const { el, texte, envoyer, repondre } = await ouvrir({ ...PLAN, valide: { le: LE, contenu: CONTENU, aRevalider: [] } });
    await envoyer();
    await repondre('PUT', URL_PLAN, { dossier: DOSSIER, plan: PLAN });
    expect(document.activeElement).toBe(el('titre-pret'));
    expect(texte('titre-pret')).toBe('Mon prêt');
    expect(texte('annonce-plan')).toBe('Plan mis à jour. 1 240,99 € par mois. Coût total 101 497,60 €, TAEG 4,58 %.');
  });

  it.each<[string, Plan]>([
    ['etat-plan', { ...PLAN, valide: { le: LE, contenu: CONTENU, aRevalider: [] } }],
    ['titre-pret', PLAN],
    ['indisponible', { ...PLAN, plan: null, durees: [], indisponible: 'Taux absents.' }],
  ])('« Afficher la dernière version » : focus sur %s', async (cible, plan) => {
    const { el, clic, envoyer, repondre } = await ouvrir();
    await envoyer();
    await repondre('PUT', URL_PLAN, { message: 'Autre onglet.', champs: {} }, 412);
    await clic('derniere-version');
    await repondre('GET', URL_PLAN, { dossier: DOSSIER, plan });
    expect(el(cible)).not.toBeNull();
    expect(document.activeElement).toBe(el(cible));
  });

  it('compte clôturé, panne à l’ouverture : le focus ne quitte pas le haut de la page', async () => {
    const { el, repondre } = await ouvrir(null, true);
    await repondre('GET', URL_PLAN, {}, 503);
    expect(el('erreur-plan')).not.toBeNull();
    expect(document.activeElement).toBe(document.body);
  });

  it('panne à l’ouverture : message et nouvel essai', async () => {
    const { texte, el, clic, repondre } = await ouvrir(null);
    expect(el('chargement-plan')).not.toBeNull();
    await repondre('GET', URL_PLAN, {}, 500);
    expect(texte('erreur-plan')).toContain('Réessayez dans un instant');
    await clic('recharger-plan');
    await repondre('GET', URL_PLAN, { dossier: DOSSIER, plan: PLAN });
    expect(el('colonnes')).not.toBeNull();
  });
});
