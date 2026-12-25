import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { PatrimoinePage } from './patrimoine-page';
import { ProduitPatrimoine, Rubrique, VuePatrimoine } from './patrimoine';

const URL = '/api/backend/patrimoine';

const produit = (p: Partial<ProduitPatrimoine> & Pick<ProduitPatrimoine, 'type' | 'id' | 'montant'>): ProduitPatrimoine => ({
  reference: p.id,
  dateValeur: null,
  enCoursInvestissement: null,
  statut: null,
  finRetractation: null,
  mensualite: null,
  prochaineEcheance: null,
  ouvertLe: null,
  ...p,
});

const COMPTE = produit({ type: 'COMPTE_COURANT', id: '42', reference: 'FR76 •••• 0105', montant: 1240.5 });
const LIVRET = produit({ type: 'LIVRET_A', id: 'LA-0001', montant: 4000 });
const PER = produit({ type: 'PER', id: 'PER-0001', montant: 2000, dateValeur: '2026-12-16', enCoursInvestissement: 100 });
const AV = produit({ type: 'AV', id: 'AV-0001', montant: 1500, dateValeur: '2026-12-15', ouvertLe: '2026-12-03' });

function vue(rubriques: Partial<Record<Rubrique['categorie'], ProduitPatrimoine[] | 'indisponible'>>, totaux: VuePatrimoine['totaux'], repartition: VuePatrimoine['repartition'] = []): VuePatrimoine {
  return {
    rubriques: (['COMPTE_COURANT', 'EPARGNE', 'PLACEMENTS', 'CREDITS'] as const).map((categorie) => {
      const r = rubriques[categorie] ?? [];
      return r === 'indisponible' ? { categorie, disponible: false, produits: [] } : { categorie, disponible: true, produits: r };
    }),
    totaux,
    repartition,
  };
}

const COMPLETE = vue({ COMPTE_COURANT: [COMPTE], EPARGNE: [LIVRET], PLACEMENTS: [PER, AV] }, { avoirs: 8840.5, dettes: 0, net: 8840.5 }, [
  { categorie: 'COMPTE_COURANT', montant: 1240.5, pourcentage: 14 },
  { categorie: 'EPARGNE', montant: 4000, pourcentage: 45 },
  { categorie: 'PLACEMENTS', montant: 3600, pourcentage: 41 },
]);

describe('Mon patrimoine (CU-356, CU-358, CU-359, CU-364)', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [PatrimoinePage],
      providers: [provideRouter([{ path: '**', children: [] }]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('CU-706 : date d’ouverture sous le numéro du contrat, jamais pour un compte', () => {
    const page = ouvrir(COMPLETE);
    expect([...page.querySelectorAll('.ref')].map((r) => r.textContent)).toEqual(['FR76 •••• 0105', 'LA-0001', 'PER-0001', 'AV-0001, ouverte le 03/12/2026']);
  });

  function ouvrir(reponse: VuePatrimoine | { status: number }): HTMLElement {
    const fixture = TestBed.createComponent(PatrimoinePage);
    fixture.detectChanges();
    const requete = http.expectOne(URL);
    expect(requete.request.withCredentials).toBe(true);
    if ('status' in reponse) {
      requete.flush(null, { status: reponse.status, statusText: 'Erreur' });
    } else {
      requete.flush(reponse);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  const texte = (page: HTMLElement, test: string) => page.querySelector(`[data-test="${test}"]`)?.textContent?.replace(/\s+/g, ' ').trim();
  const rubrique = (page: HTMLElement, c: string) => page.querySelector(`[data-test="rubrique-${c}"]`) as HTMLElement;

  it('CU-356 sc. 1 et 2 : chaque produit dans sa rubrique avec nom, référence et montant de sa page ; date de valeur du PER et de l’assurance vie', () => {
    const page = ouvrir(COMPLETE);

    expect(rubrique(page, 'COMPTE_COURANT').textContent).toContain('FR76 •••• 0105');
    expect(texte(rubrique(page, 'COMPTE_COURANT'), 'montant')).toBe('1 240,50 €');
    expect(rubrique(page, 'EPARGNE').textContent).toContain('Livret A');
    const placements = [...rubrique(page, 'PLACEMENTS').querySelectorAll('[data-test="produit"]')].map((p) =>
      [...p.querySelectorAll('.nom b, .ref, [data-test="montant"], [data-test="date-valeur"]')].map((e) => e.textContent!.replace(/\s+/g, ' ').trim()),
    );
    expect(placements).toEqual([
      ['Plan d’épargne retraite (PER)', 'PER-0001', '2 000,00 €', 'valeur au 16/12'],
      ['Assurance vie', 'AV-0001, ouverte le 03/12/2026', '1 500,00 €', 'valeur au 15/12'],
    ]);
  });

  it('CU-356 sc. 3 : « + 100,00 € en cours d’investissement » sous le PER, valeur du PER inchangée', () => {
    const page = ouvrir(COMPLETE);

    expect(texte(rubrique(page, 'PLACEMENTS'), 'montant')).toBe('2 000,00 €');
    expect(texte(page, 'en-cours')).toBe('+ 100,00 € en cours d’investissement');
    expect(page.querySelectorAll('[data-test="en-cours"]')).toHaveLength(1);
  });

  it('CU-356 sc. 4 : seulement un compte courant → « Aucun produit » et liens de découverte', () => {
    const page = ouvrir(vue({ COMPTE_COURANT: [COMPTE] }, { avoirs: 1240.5, dettes: 0, net: 1240.5 }));

    for (const [c, liens] of [['EPARGNE', ['/epargne/livret-a']], ['PLACEMENTS', ['/decouvrir?produit=PER', '/decouvrir?produit=AV']], ['CREDITS', ['/simulateur-credit']]] as const) {
      expect(texte(rubrique(page, c), 'aucun-produit')).toBe('Aucun produit');
      expect([...rubrique(page, c).querySelectorAll('a.decouvrir')].map((a) => a.getAttribute('href'))).toEqual(liens);
    }
  });

  it('CU-356 sc. 5 : crédit signé → « En attente de versement des fonds », fin du délai de rétractation, sans lien', () => {
    const credit = produit({ type: 'CREDIT', id: '11', montant: 3000, statut: 'EN_ATTENTE_DES_FONDS', finRetractation: '2026-12-24', mensualite: 90 });
    const page = ouvrir(vue({ COMPTE_COURANT: [COMPTE], CREDITS: [credit] }, { avoirs: 1240.5, dettes: 0, net: 1240.5 }));

    const r = rubrique(page, 'CREDITS');
    expect(texte(r, 'credit')).toBe('En attente de versement des fonds · montant emprunté');
    expect(texte(r, 'montant')).toBe('3 000,00 €');
    expect(texte(r, 'retractation')).toBe('Délai de rétractation jusqu’au 24/12/2026');
    expect(r.querySelector('a.produit')).toBeNull();
    expect(texte(page, 'dettes')).toBe('0,00 €');
  });

  it('CU-356 sc. 6 : crédit en cours → capital restant dû, mensualité, prochaine échéance', () => {
    const credit = produit({ type: 'CREDIT', id: '12', montant: 4000, statut: 'FONDS_VERSES', mensualite: 150, prochaineEcheance: '2027-01-05' });
    const page = ouvrir(vue({ COMPTE_COURANT: [COMPTE], CREDITS: [credit] }, { avoirs: 12000, dettes: 4000, net: 8000 }));

    expect(texte(rubrique(page, 'CREDITS'), 'credit')).toBe('Capital restant dû · mensualité 150,00 € · prochaine échéance le 05/01/2027');
    expect(texte(rubrique(page, 'CREDITS'), 'retractation')).toBeUndefined();
  });

  it('CU-358 sc. 1 : avoirs 12 000 €, dettes 4 000 €, patrimoine net 8 000 €', () => {
    const page = ouvrir(vue({ COMPTE_COURANT: [COMPTE] }, { avoirs: 12000, dettes: 4000, net: 8000 }));

    expect(texte(page, 'avoirs')).toBe('12 000,00 €');
    expect(texte(page, 'dettes')).toBe('4 000,00 €');
    expect(texte(page, 'net')).toBe('8 000,00 €');
  });

  it('CU-358 règle 3 : patrimoine net négatif avec le signe moins, sans couleur d’alerte', () => {
    const page = ouvrir(vue({ COMPTE_COURANT: [COMPTE] }, { avoirs: 1000, dettes: 3000, net: -2000 }));

    expect(texte(page, 'net')).toBe('−2 000,00 €');
    expect(page.querySelector('[data-test="net"]')!.className).not.toMatch(/erreur|alerte/);
  });

  it('CU-356 sc. 8 / CU-358 sc. 6 / CU-364 règle 6 : placements illisibles → message dans la rubrique, autres affichées, ni totaux ni répartition', () => {
    const page = ouvrir(vue({ COMPTE_COURANT: [COMPTE], EPARGNE: [LIVRET], PLACEMENTS: 'indisponible' }, null));

    expect(texte(rubrique(page, 'PLACEMENTS'), 'indisponible')).toBe('Montant momentanément indisponible');
    expect(texte(rubrique(page, 'EPARGNE'), 'montant')).toBe('4 000,00 €');
    expect(texte(page, 'total-indisponible')).toBe('Total momentanément indisponible');
    expect(page.querySelector('[data-test="net"]')).toBeNull();
    expect(page.querySelector('[data-test="repartition"]')).toBeNull();
  });

  it('CU-364 : anneau décoratif doublé d’un tableau accessible (catégorie, montant, %) ; crédits absents', () => {
    const page = ouvrir(COMPLETE);

    const repartition = page.querySelector('[data-test="repartition"]')!;
    expect(repartition.querySelector('svg')!.getAttribute('aria-hidden')).toBe('true');
    expect(repartition.querySelectorAll('svg circle')).toHaveLength(4);
    expect([...repartition.querySelectorAll('tbody tr')].map((l) => [...l.children].map((c) => c.textContent!.replace(/\s+/g, ' ').trim()))).toEqual([
      ['Compte courant', '1 240,50 €', '14 %'],
      ['Épargne', '4 000,00 €', '45 %'],
      ['Placements', '3 600,00 €', '41 %'],
    ]);
    expect(repartition.querySelector('caption')!.textContent).toContain('crédits exclus');
  });

  it('CU-359 règles 1 et 3 : chaque produit est un lien clavier vers sa page, au libellé explicite, qui garde le retour', () => {
    const page = ouvrir(COMPLETE);

    const liens = [...page.querySelectorAll<HTMLAnchorElement>('a.produit')];
    expect(liens.map((a) => a.getAttribute('href'))).toEqual([
      '/comptes/42?patrimoine=produit-COMPTE_COURANT-42',
      '/mon-livret-a?patrimoine=produit-LIVRET_A-LA-0001',
      '/suivi?contrat=PER-0001&patrimoine=produit-PER-PER-0001',
      '/suivi?contrat=AV-0001&patrimoine=produit-AV-AV-0001',
    ]);
    expect(liens[2].getAttribute('aria-label')).toBe('Voir le détail de mon PER PER-0001');
    expect(liens[3].getAttribute('aria-label')).toBe('Voir le détail de mon assurance vie AV-0001');
  });

  it('CU-359 sc. 1 : un clic sur l’assurance vie ouvre le suivi de ce contrat', async () => {
    const page = ouvrir(COMPLETE);
    const router = TestBed.inject(Router);

    page.querySelectorAll<HTMLAnchorElement>('a.produit')[3].click();
    await new Promise((r) => setTimeout(r));

    expect(router.url).toBe('/suivi?contrat=AV-0001&patrimoine=produit-AV-AV-0001');
  });

  it('CU-359 sc. 2 : retour sur /patrimoine#<produit> → le produit est remis à l’écran et son lien reprend le focus', async () => {
    await TestBed.inject(Router).navigateByUrl('/patrimoine#produit-PER-PER-0001');
    const fixture = TestBed.createComponent(PatrimoinePage);
    document.body.appendChild(fixture.nativeElement);
    fixture.detectChanges();
    http.expectOne(URL).flush(COMPLETE);
    fixture.detectChanges();
    await new Promise((r) => setTimeout(r));

    expect(document.activeElement?.getAttribute('aria-label')).toBe('Voir le détail de mon PER PER-0001');
    fixture.nativeElement.remove();
  });

  it('Interrupteur désactivé (404) : « bientôt disponible » ; autre erreur : message simple', () => {
    expect(texte(ouvrir({ status: 404 }), 'erreur')).toBe('Mon patrimoine sera bientôt disponible.');
    expect(texte(ouvrir({ status: 500 }), 'erreur')).toBe('Mon patrimoine est momentanément indisponible. Réessayez plus tard.');
  });
});
