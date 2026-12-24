import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, provideRouter } from '@angular/router';
import { EstimationNotaire, HypothesesImmo, ResultatImmo } from './simulateur-immo';
import { SimulateurImmoPage } from './simulateur-immo-page';

const PUBLIC = '/api/backend/simulateur-credit-immo';
const CLIENTE = '/api/backend/mon-simulateur-credit-immo';
const MENTIONS = ['Simulation indicative, qui ne vaut pas offre de prêt.', 'Un crédit vous engage et doit être remboursé. Vérifiez vos capacités de remboursement avant de vous engager.'];
const HYPOTHESES: HypothesesImmo = {
  taux: [{ durees: 'de 10 à 15 ans', tauxPct: 3.55 }], tauxAssurancePct: 0.3, fraisDossier: 1000, garantiePct: 1.33, cautionPartRenduePct: 0.7, hypothequeAncienSansTravauxPct: 0.8, hypothequeAutresCasPct: 1.4, seuilEffortPct: 35, mentions: MENTIONS,
  departements: [{ code: '05', nom: 'Hautes-Alpes' }, { code: '22', nom: 'Côtes-d\'Armor' }, { code: '33', nom: 'Gironde' }, { code: '974', nom: 'La Réunion' }], declaration: null,
};
const RESULTAT: ResultatImmo = {
  montant: 200000, dureeAns: 20, mensualite: 1240.99, assuranceMensuelle: 50, taegPct: 4.58, tauxUsurePct: 5.4, coutTotal: 101497.6, coutInterets: 85837.6,
  coutAssurance: 12000, fraisDossier: 1000, fraisGarantie: 2660, tauxNominalPct: 3.8, tauxAssurancePct: 0.3, tauxEffortPct: null, seuilEffortPct: 35, alerteEffort: null,
  fraisNotaire: 15000.5, estimation: null, garantie: 'CAUTION', aPrevoir: 8660.5,
  garanties: [
    { garantie: 'CAUTION', cout: 2660, partRendue: 1400, taegPct: 4.58, proposee: true },
    { garantie: 'HYPOTHEQUE', cout: 1600, partRendue: 0, taegPct: 4.52, proposee: true },
  ],
};
const ESTIMATION: EstimationNotaire = { taxes: 15796.25, honoraires: 2873.7, contribution: 250, autres: 1200, total: 20119.95, tauxTaxesPct: 6.3185, outreMer: false };

async function ouvrir(dansEspace = false, hypotheses: HypothesesImmo | null = HYPOTHESES) {
  TestBed.configureTestingModule({
    imports: [SimulateurImmoPage],
    providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), { provide: ActivatedRoute, useValue: { snapshot: { data: { dansEspace } } } }],
  });
  const fixture = TestBed.createComponent(SimulateurImmoPage);
  document.body.appendChild(fixture.nativeElement);
  const http = TestBed.inject(HttpTestingController);
  const page = fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  await rafraichir();
  const base = dansEspace ? CLIENTE : PUBLIC;
  if (hypotheses) {
    http.expectOne(base).flush(hypotheses);
    await rafraichir();
  }
  const el = <T extends HTMLElement>(nom: string) => page.querySelector<T>(`[data-test="${nom}"]`);
  const texte = (nom: string) => el(nom)?.textContent?.replace(/[\s\u00a0\u202f]+/g, ' ').trim();
  const saisir = async (champs: Record<string, string>) => {
    for (const [nom, valeur] of Object.entries(champs)) {
      const champ = el<HTMLInputElement>(nom)!;
      champ.value = valeur;
      champ.dispatchEvent(new Event(champ.tagName === 'SELECT' ? 'change' : 'input'));
    }
    await rafraichir();
  };
  const cliquer = async (nom: string) => {
    el(nom)!.click();
    await rafraichir();
  };
  /** Frais de notaire saisis par la cliente. */
  const projet = async () => {
    await saisir({ 'type-bien': 'ANCIEN', usage: 'RESIDENCE_PRINCIPALE' });
    await saisir({ departement: '33 Gironde', prix: '190 000', apport: '5000,50', duree: '20' });
    if (el('saisir-notaire')) {
      await cliquer('saisir-notaire');
    }
    await saisir({ 'frais-notaire': '15000,50' });
  };
  /** Logement de 250 000 € ; l'estimation part après une courte attente. */
  const estimer = async (corps: object = ESTIMATION, statut = 200) => {
    const appels = await vi.waitFor(() => {
      const trouves = http.match(`${PUBLIC}/frais-notaire`);
      expect(trouves).toHaveLength(1);
      return trouves;
    });
    appels[0].flush(corps, statut === 200 ? undefined : { status: statut, statusText: 'Refus' });
    await rafraichir();
    return appels[0].request;
  };
  const envoyer = async () => {
    page.querySelector('form')!.dispatchEvent(new Event('submit'));
    await rafraichir();
  };
  const repondre = async (corps: object, statut = 200) => {
    const appel = http.expectOne(`${base}/simulations`);
    appel.flush(corps, statut === 200 ? undefined : { status: statut, statusText: 'Refus' });
    await rafraichir();
    return appel.request;
  };
  return { page, http, base, el, texte, saisir, cliquer, projet, estimer, envoyer, repondre, rafraichir };
}

// CU-589 : simulateur de prêt immobilier, page publique et espace.
describe('Simulateur de prêt immobilier', () => {
  afterEach(() => document.querySelectorAll('[ng-version]').forEach((e) => e.remove()));

  it('visiteuse : montant du prêt, puis résultat complet, termes expliqués et mentions ; montants jamais dans l’adresse', async () => {
    const { el, texte, projet, envoyer, repondre } = await ouvrir();
    expect(el('me-connecter')).not.toBeNull();
    await projet();
    expect(texte('montant-pret')).toBe('Montant du prêt : 200 000,00 €');
    await envoyer();
    const requete = await repondre(RESULTAT);

    expect(requete.urlWithParams).toBe(`${PUBLIC}/simulations`);
    expect(requete.body).toEqual({
      projet: { typeBien: 'ANCIEN', usage: 'RESIDENCE_PRINCIPALE', prix: 190000, travaux: null, fraisAgence: null, fraisNotaire: 15000.5, departement: '33', proprietaireRecent: null, apport: 5000.5 },
      dureeAns: 20,
      charges: { revenus: null, creditsGardes: null, logement: null, nature: 'LOYER' },
      garantie: 'CAUTION',
    });
    expect([texte('notaire-retenu'), texte('a-prevoir')]).toEqual(['15 000,50 €', '8 660,50 €']);
    expect(texte('mensualite')).toBe('1 240,99 €');
    expect(texte('dont-assurance')).toContain('pendant 20 ans, dont 50,00 €');
    expect([texte('taeg'), texte('usure')]).toEqual(['4,58 %', '5,40 %']);
    expect([texte('cout-total'), texte('interets'), texte('assurance'), texte('frais-dossier'), texte('frais-garantie')])
      .toEqual(['101 497,60 €', '85 837,60 €', '12 000,00 €', '1 000,00 €', '2 660,00 €']);
    expect(texte('effort')).toBe('À calculer');
    expect(texte('effort-a-calculer')).toContain('Indiquez vos revenus');
    expect(texte('explication-taeg')).toContain('Il ne comprend pas les frais de notaire.');
    expect(texte('explication-usure')).toContain('le taux maximum autorisé');
    expect(texte('explication-effort')).toContain('Les loyers que vous toucherez ne sont pas pris en compte.');
    expect(texte('hypotheses')).toContain(MENTIONS[0]);
    expect(texte('hypotheses')).toContain(MENTIONS[1]);
    expect(el('enregistree')).toBeNull();
    expect(document.activeElement?.textContent).toContain('Ma mensualité estimée');
    expect(localStorage.length + sessionStorage.length).toBe(0);
  });

  it('au-delà du seuil : taux d’effort et solutions ; une saisie modifiée efface le résultat', async () => {
    const { el, texte, projet, saisir, envoyer, repondre } = await ouvrir();
    await projet();
    await saisir({ revenus: '3900', credits: '200', logement: '800' });
    await envoyer();
    const requete = await repondre({ ...RESULTAT, tauxEffortPct: 36.95, alerteEffort: 'Votre taux d’effort dépasse 35 %. Pour revenir…' });
    expect(requete.body.charges).toEqual({ revenus: 3900, creditsGardes: 200, logement: 800, nature: 'LOYER' });
    expect(texte('effort')).toBe('36,95 %');
    expect(texte('alerte-effort')).toContain('dépasse 35 %');
    await saisir({ revenus: '4500' });
    expect(el('resultat')).toBeNull();
  });

  it('erreurs du serveur : sous leur champ, reliées, premier champ visé', async () => {
    const { el, page, projet, envoyer, repondre } = await ouvrir();
    await envoyer();
    await repondre({ message: 'Vérifiez votre saisie.', champs: { typeBien: 'Choisissez une réponse', dureeAns: 'Indiquez une durée', montant: 'Limites' } }, 400);
    for (const [test, id] of [['type-bien', 'typeBien'], ['duree', 'dureeAns'], ['apport', 'montant']]) {
      expect(el(test)!.getAttribute('aria-invalid')).toBe('true');
      expect(el(test)!.getAttribute('aria-describedby')).toContain(`${id}-erreur`);
      expect(page.querySelector(`#${id}-erreur`)).not.toBeNull();
    }
    expect(document.activeElement).toBe(el('type-bien'));

    await projet();
    expect(el('type-bien')!.getAttribute('aria-invalid')).toBe('false');
  });

  it('plusieurs champs incorrects : toutes les erreurs en même temps, focus sur le premier champ', async () => {
    const { el, page, saisir, projet, envoyer, repondre } = await ouvrir();
    await projet();
    await saisir({ prix: 'abc', travaux: '-5', duree: '15,5' });
    await envoyer();
    const requete = await repondre({ champs: { prix: 'Indiquez le prix du bien', travaux: 'x', dureeAns: 'Indiquez une durée en années entières, de 10 à 25 ans' } }, 400);
    // Jamais envoyé vide : le serveur calculerait sans ce montant.
    expect([requete.body.projet.prix, requete.body.projet.travaux, requete.body.dureeAns]).toEqual([-1, -1, 15.5]);
    expect(page.querySelector('#prix-erreur')?.textContent).toContain('Indiquez un montant en euros, par exemple');
    expect(page.querySelector('#travaux-erreur')?.textContent).toContain('Indiquez un montant en euros, par exemple');
    expect(page.querySelector('#dureeAns-erreur')?.textContent).toContain('années entières');
    expect(document.activeElement).toBe(el('prix'));
  });

  it('montant du logement modifié : la question suit la saisie, disparaît à vide ou à 0 €, la réponse est gardée', async () => {
    const { el, texte, projet, saisir, envoyer, repondre } = await ouvrir(true, { ...HYPOTHESES, declaration: { revenus: 4500, creditsGardes: 200, logement: 800 } });
    el('nature-PRET_GARDE')!.click();
    await saisir({ logement: '600' });
    expect(texte('nature-logement')).toContain('Le montant de 600,00 € correspond à :');
    expect(el<HTMLInputElement>('nature-PRET_GARDE')!.checked).toBe(true);
    for (const vide of ['', '0']) {
      await saisir({ logement: vide });
      expect(el('nature-logement')).toBeNull();
    }
    await saisir({ logement: '700' });
    expect(texte('nature-logement')).toContain('700,00 €');
    expect(el<HTMLInputElement>('nature-PRET_GARDE')!.checked).toBe(true);
    await projet();
    await envoyer();
    expect((await repondre(RESULTAT)).body.charges).toEqual({ revenus: 4500, creditsGardes: 200, logement: 700, nature: 'PRET_GARDE' });
  });

  it('interrupteur inactif, adresse ouverte directement : message, aucun formulaire, visiteuse et cliente', async () => {
    for (const dansEspace of [false, true]) {
      TestBed.resetTestingModule();
      const { http, base, el, texte, rafraichir } = await ouvrir(dansEspace, null);
      http.expectOne(base).flush({ message: 'Le simulateur de prêt immobilier sera bientôt disponible.', champs: {} }, { status: 409, statusText: 'Refus' });
      await rafraichir();
      expect(texte('message')).toBe('Le simulateur de prêt immobilier sera bientôt disponible.');
      expect([el('formulaire'), el('resultat')]).toEqual([null, null]);
    }
  });

  it('durée vide, non entière ou en lettres : envoyée telle quelle ou vide, jamais arrondie', async () => {
    const { saisir, projet, envoyer, repondre } = await ouvrir();
    await projet();
    for (const [saisie, attendu] of [['20,5', 20.5], ['', null], ['vingt', null], ['-20', -20]] as const) {
      await saisir({ duree: saisie });
      await envoyer();
      expect((await repondre({ champs: { dureeAns: 'x' } }, 400)).body.dureeAns).toBe(attendu);
    }
  });

  it('prêt non proposé : message du serveur et explications ; panne : message général', async () => {
    const { el, texte, projet, envoyer, repondre } = await ouvrir();
    await projet();
    await envoyer();
    await repondre({ message: 'Ce prêt ne peut pas être proposé : son TAEG (4,91 %) dépasse le taux d’usure (4,68 %).', champs: {} }, 422);
    expect(texte('message')).toContain('ne peut pas être proposé');
    expect(el('explication-taeg')).not.toBeNull();
    expect(el('explication-usure')).not.toBeNull();
    expect(el('resultat')).toBeNull();
    await envoyer();
    await repondre({}, 500);
    expect(texte('message')).toContain('n’a pas pu être calculée');
    expect(el('explication-taeg')).toBeNull();
  });

  it('cliente : déclaration préremplie et modifiable, nature du logement demandée et jamais devinée, simulation enregistrée', async () => {
    const { el, texte, projet, saisir, envoyer, repondre, page } = await ouvrir(true, { ...HYPOTHESES, declaration: { revenus: 4500.5, creditsGardes: 200, logement: 800 } });
    expect(el('me-connecter')).toBeNull();
    expect([el<HTMLInputElement>('revenus')!.value, el<HTMLInputElement>('credits')!.value, el<HTMLInputElement>('logement')!.value]).toEqual(['4500,5', '200', '800']);
    expect(texte('nature-logement')).toContain('Le montant de 800,00 € correspond à :');
    expect(page.querySelector('input[name="nature"]:checked')).toBeNull();
    await projet();
    await envoyer();
    expect((await repondre(RESULTAT)).body.charges.nature).toBeNull();
    expect(texte('effort-a-calculer')).toContain('Précisez à quoi correspond');

    el('nature-PRET_GARDE')!.click();
    await saisir({ revenus: '5000' });
    await envoyer();
    const requete = await repondre({ ...RESULTAT, tauxEffortPct: 44.82 });
    expect(requete.body.charges).toEqual({ revenus: 5000, creditsGardes: 200, logement: 800, nature: 'PRET_GARDE' });
    expect(texte('enregistree')).toContain('enregistrée');
  });

  it('cliente sans loyer déclaré : champ « Loyer actuel », sans question', async () => {
    const { el, page } = await ouvrir(true, { ...HYPOTHESES, declaration: { revenus: 4500, creditsGardes: 0, logement: 0 } });
    expect(el('nature-logement')).toBeNull();
    expect(page.querySelector('label[for="logement"]')?.textContent).toContain('Loyer actuel');
    expect(page.querySelector('#aide-credits')?.textContent).toContain('y compris un prêt immobilier que vous gardez');
  });

  it('simulateur indisponible : message, aucun formulaire, puis nouvel essai', async () => {
    const { http, el, texte, rafraichir } = await ouvrir(false, null);
    http.expectOne(PUBLIC).flush({ message: 'Le simulateur est momentanément indisponible.', champs: {} }, { status: 503, statusText: 'Refus' });
    await rafraichir();
    expect(texte('message')).toBe('Le simulateur est momentanément indisponible.');
    expect(el('formulaire')).toBeNull();
    el('reessayer')!.click();
    http.expectOne(PUBLIC).flush(HYPOTHESES);
    await rafraichir();
    expect(el('formulaire')).not.toBeNull();
  });

  it('frais de notaire estimés : détail, mention, montant du prêt ; envoyés vides pour que le serveur les calcule', async () => {
    const { el, texte, saisir, estimer, envoyer, repondre } = await ouvrir();
    expect(el('departement')).toBeNull();
    await saisir({ 'type-bien': 'ANCIEN', usage: 'LOCATION' });
    expect(texte('estimation-vide')).toContain('le département');
    await saisir({ departement: 'cotes d armor', prix: '250 000', 'frais-agence': '1000', apport: '40119,95', duree: '20' });
    expect((await estimer()).body).toEqual({ typeBien: 'ANCIEN', usage: 'LOCATION', prix: 250000, departement: '22', proprietaireRecent: null });
    expect(texte('total-notaire')).toBe('Estimation : 20 119,95 €');
    for (const poste of ['Taxes (6,3185 %) 15 796,25 €', '2 873,70 €', '250,00 €', '1 200,00 €']) {
      expect(texte('detail-notaire')!.replace('%)15', '%) 15')).toContain(poste);
    }
    expect(texte('mention-estimation')).toBe('Estimation. Seul votre notaire peut vous donner le montant exact.');
    expect([el('outre-mer'), el('metropole'), el('premier-achat')]).toEqual([null, null, null]);
    expect(texte('montant-pret')).toBe('Montant du prêt : 231 000,00 €');
    await envoyer();
    const { projet } = (await repondre({ ...RESULTAT, estimation: ESTIMATION, fraisNotaire: 20119.95 })).body;
    expect([projet.fraisAgence, projet.fraisNotaire, projet.departement]).toEqual([1000, null, '22']);
    expect(texte('resultat')).toContain('dont frais de notaire estimés');
  });

  it('premier achat : question pour un logement ancien en résidence principale seulement, réponse envoyée', async () => {
    const { el, texte, saisir, cliquer, estimer } = await ouvrir();
    await saisir({ 'type-bien': 'ANCIEN', usage: 'RESIDENCE_PRINCIPALE' });
    await saisir({ departement: '974', prix: '250000' });
    expect(texte('premier-achat')).toContain('au cours des 2 dernières années ?');
    expect(texte('premier-achat')).toContain('Sans réponse, nous utilisons le taux normal.');
    expect((await estimer({ ...ESTIMATION, outreMer: true })).body.proprietaireRecent).toBeNull();
    expect(texte('outre-mer')).toBe('Les honoraires et la TVA sont ceux de l’outre-mer.');
    await cliquer('proprietaire-non');
    expect(el('total-notaire')).toBeNull();
    expect((await estimer()).body).toEqual({ typeBien: 'ANCIEN', usage: 'RESIDENCE_PRINCIPALE', prix: 250000, departement: '974', proprietaireRecent: false });
    await cliquer('proprietaire-oui');
    expect((await estimer()).body.proprietaireRecent).toBe(true);
    await saisir({ usage: 'RESIDENCE_SECONDAIRE' });
    expect(el('premier-achat')).toBeNull();
    expect((await estimer()).body.proprietaireRecent).toBeNull();
  });

  it('montant du notaire : gardé avec un rappel quand le prix change, puis retour à l’estimation', async () => {
    const { el, texte, saisir, cliquer, estimer, envoyer, repondre } = await ouvrir();
    await saisir({ 'type-bien': 'NEUF', usage: 'LOCATION', prix: '250000' });
    expect((await estimer()).body.departement).toBeNull();
    expect(el('departement')).toBeNull();
    expect(texte('metropole')).toContain('Estimation pour la métropole. En outre-mer, les honoraires et la TVA sont différents.');
    await cliquer('saisir-notaire');
    expect(document.activeElement).toBe(el('frais-notaire'));

    // Champ laissé vide : jamais remplacé en silence par l'estimation.
    await envoyer();
    expect((await repondre({ champs: { dureeAns: 'x' } }, 400)).body.projet.fraisNotaire).toBe(-1);
    expect(document.querySelector('#fraisNotaire-erreur')?.textContent).toContain('revenez à l’estimation');

    await saisir({ 'frais-notaire': '19000' });
    expect(el('notaire-a-revoir')).toBeNull();
    await saisir({ prix: '260000' });
    expect(texte('notaire-a-revoir')).toContain('ce montant ne suit plus le prix');
    expect(el<HTMLInputElement>('frais-notaire')!.value).toBe('19000');
    expect(texte('montant-pret')).toBe('Montant du prêt : 279 000,00 €');
    await estimer();
    await cliquer('revenir-estimation');
    expect(texte('total-notaire')).toContain('20 119,95 €');
    expect([el('frais-notaire'), document.activeElement]).toEqual([null, el('saisir-notaire')]);
  });

  it('construction : montant à saisir, avec l’aide sur le terrain, aucune estimation demandée', async () => {
    const { el, texte, saisir } = await ouvrir();
    await saisir({ 'type-bien': 'CONSTRUCTION', prix: '250000' });
    expect(texte('aide-construction')).toBe('Les taxes dépendent du prix du terrain : demandez une estimation à votre notaire.');
    expect([el('estimation'), el('revenir-estimation')]).toEqual([null, null]);
    expect(el('frais-notaire')!.getAttribute('aria-describedby')).toContain('aide-notaire');
  });

  it('aucun taux en vigueur pour le département, ou panne : le simulateur reste ouvert et la cliente saisit le montant', async () => {
    const { el, texte, saisir, estimer, envoyer, repondre } = await ouvrir();
    await saisir({ 'type-bien': 'ANCIEN', usage: 'LOCATION' });
    await saisir({ departement: '05 Hautes-Alpes', prix: '250000' });
    await estimer({ message: 'Nous ne pouvons pas estimer les frais pour ce département. Saisissez le montant donné par votre notaire.', champs: {} }, 422);
    expect(texte('non-estimes')).toContain('Nous ne pouvons pas estimer les frais pour ce département.');
    expect(el('revenir-estimation')).toBeNull();
    await saisir({ 'frais-notaire': '19000' });
    await envoyer();
    expect((await repondre(RESULTAT)).body.projet.fraisNotaire).toBe(19000);
    await saisir({ prix: '260000' });
    await estimer({}, 500);
    expect(texte('non-estimes')).toContain('L’estimation n’a pas pu être calculée.');
    await saisir({ prix: '270000' });
    await estimer({ champs: { prix: 'x' } }, 400);
    expect(el('non-estimes')).toBeNull();
  });

  it('département non reconnu : envoyé tel quel, refusé sous son champ', async () => {
    const { el, saisir, envoyer, repondre } = await ouvrir();
    await saisir({ 'type-bien': 'ANCIEN', prix: '250000' });
    await saisir({ departement: 'Atlantide' });
    await envoyer();
    expect((await repondre({ champs: { departement: 'Choisissez un département dans la liste' } }, 400)).body.projet.departement).toBe('Atlantide');
    expect(el('departement')!.getAttribute('aria-describedby')).toContain('departement-erreur');
    expect(document.activeElement).toBe(el('departement'));
  });

  it('garanties : caution choisie au départ, hypothèque envoyée si elle est choisie, comparaison dans le même ordre', async () => {
    const { el, texte, page, cliquer, projet, envoyer, repondre } = await ouvrir();
    expect(el<HTMLInputElement>('garantie-CAUTION')!.checked).toBe(true);
    await projet();
    await cliquer('garantie-HYPOTHEQUE');
    await envoyer();
    const requete = await repondre({ ...RESULTAT, garantie: 'HYPOTHEQUE', garanties: [{ ...RESULTAT.garanties[0], proposee: false }, RESULTAT.garanties[1]] });
    expect(requete.body.garantie).toBe('HYPOTHEQUE');
    const lignes = [...page.querySelectorAll('[data-test="comparaison"] > section')].map((s) => [...s.querySelectorAll('dt')].map((d) => d.textContent));
    expect(lignes).toEqual([lignes[0], lignes[0]]);
    expect(lignes[0]).toEqual(['Coût au départ', 'Part qui peut être rendue', 'TAEG avec cette garantie']);
    for (const t of ['2 660,00 €', 'Environ 1 400,00 €, jamais garantis', '4,58 %', 'pas déduite du TAEG', 'dépasse le taux d’usure']) {
      expect(texte('comparaison-CAUTION')).toContain(t);
    }
    for (const t of ['Hypothèque (votre choix)', '1 600,00 €', 'Aucune', '4,52 %', 'Des frais s’ajoutent si vous revendez']) {
      expect(texte('comparaison-HYPOTHEQUE')).toContain(t);
    }
    expect(texte('comparaison')).not.toMatch(/meilleur|conseill|recommand/i);
  });

  it('double clic : une seule simulation', async () => {
    const { http, projet, envoyer } = await ouvrir();
    await projet();
    await envoyer();
    await envoyer();
    expect(http.match(`${PUBLIC}/simulations`)).toHaveLength(1);
  });
});
