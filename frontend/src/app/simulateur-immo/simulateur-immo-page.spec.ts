import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, provideRouter } from '@angular/router';
import { HypothesesImmo, ResultatImmo } from './simulateur-immo';
import { SimulateurImmoPage } from './simulateur-immo-page';

const PUBLIC = '/api/backend/simulateur-credit-immo';
const CLIENTE = '/api/backend/mon-simulateur-credit-immo';
const MENTIONS = ['Simulation indicative, qui ne vaut pas offre de prêt.', 'Un crédit vous engage et doit être remboursé. Vérifiez vos capacités de remboursement avant de vous engager.'];
const HYPOTHESES: HypothesesImmo = {
  taux: [{ durees: 'de 10 à 15 ans', tauxPct: 3.55 }], tauxAssurancePct: 0.3, fraisDossier: 1000, garantiePct: 1.33, seuilEffortPct: 35, mentions: MENTIONS, declaration: null,
};
const RESULTAT: ResultatImmo = {
  montant: 200000, dureeAns: 20, mensualite: 1240.99, assuranceMensuelle: 50, taegPct: 4.58, tauxUsurePct: 5.4, coutTotal: 101497.6, coutInterets: 85837.6,
  coutAssurance: 12000, fraisDossier: 1000, fraisGarantie: 2660, tauxNominalPct: 3.8, tauxAssurancePct: 0.3, tauxEffortPct: null, seuilEffortPct: 35, alerteEffort: null,
};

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
  const projet = () => saisir({ 'type-bien': 'ANCIEN', usage: 'RESIDENCE_PRINCIPALE', prix: '190 000', frais: '15000,50', apport: '5000,50', duree: '20' });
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
  return { page, http, base, el, texte, saisir, projet, envoyer, repondre, rafraichir };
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
      projet: { typeBien: 'ANCIEN', usage: 'RESIDENCE_PRINCIPALE', prix: 190000, travaux: null, frais: 15000.5, apport: 5000.5 },
      dureeAns: 20,
      charges: { revenus: null, creditsGardes: null, logement: null, nature: 'LOYER' },
    });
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
    expect(page.querySelector('input[type="radio"]:checked')).toBeNull();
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

  it('double clic : une seule simulation', async () => {
    const { http, projet, envoyer } = await ouvrir();
    await projet();
    await envoyer();
    await envoyer();
    expect(http.match(`${PUBLIC}/simulations`)).toHaveLength(1);
  });
});
