import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, provideRouter } from '@angular/router';
import { getDocument } from 'pdfjs-dist/legacy/build/pdf.mjs';
import { DecouverteImmo } from './decouverte-immo';
import { DecouverteImmoPage } from './decouverte-immo-page';
import { creerPdf, lignes } from './informations-pdf';

const URL_PAGE = '/api/backend/decouverte-credit-immo';
const INDISPONIBLE = 'L\'exemple chiffré est momentanément indisponible.';
const CONTENU: DecouverteImmo = {
  version: '2026-12-provisoire', versionDu: '2026-12-24', creeLe: '2027-02-03', avertissement: 'Texte provisoire, à valider par la conformité',
  parties: [
    { titre: 'À quoi sert un prêt immobilier ?', paragraphes: ['Un prêt vous aide à acheter.'], etapes: [] },
    { titre: 'Les étapes', paragraphes: [], etapes: ['Simuler : vous estimez.', 'Signature : vous acceptez.'] },
  ],
  exemple: { montant: 200000, dureeAns: 20, mensualites: 240, mensualite: 1240.99, taegPct: 4.58, coutTotal: 101497.6, totalDu: 301497.6 },
  exempleIndisponible: null,
  informations: Array.from({ length: 12 }, (_, i) => ({ titre: `${i + 1}. Point`, paragraphes: [`Texte n° ${i + 1} : l'hypothèque coûte 1\u202f240,99 €. ${'Phrase assez longue pour remplir la page. '.repeat(6)}`] })),
  engagement: 'Un crédit vous engage et doit être remboursé.',
};

async function ouvrir(dansEspace = false, contenu: DecouverteImmo | null = CONTENU, demande = false) {
  TestBed.configureTestingModule({
    imports: [DecouverteImmoPage],
    providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), { provide: ActivatedRoute, useValue: { snapshot: { data: { dansEspace } } } }],
  });
  const fixture = TestBed.createComponent(DecouverteImmoPage);
  const http = TestBed.inject(HttpTestingController);
  const page = fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  await rafraichir();
  if (contenu) {
    http.expectOne(URL_PAGE).flush(contenu);
    await rafraichir();
    http.match('/api/backend/fonctionnalites').forEach((r) => r.flush({ 'simulateur-credit-immo': true, 'demande-credit-immo': demande }));
    await rafraichir();
  }
  const el = <T extends HTMLElement>(nom: string) => page.querySelector<T>(`[data-test="${nom}"]`);
  const texte = (nom: string) => el(nom)?.textContent?.replace(/[\s\u00a0\u202f]+/g, ' ').trim();
  return { page, http, el, texte, rafraichir };
}

async function textePdf(contenu: DecouverteImmo) {
  const document = await getDocument({ data: await creerPdf(contenu) }).promise;
  const pages = await Promise.all(Array.from({ length: document.numPages }, async (_, i) => (await (await document.getPage(i + 1)).getTextContent()).items));
  return { pages: document.numPages, texte: pages.flat().map((t) => ('str' in t ? t.str : '')).join(' ').replace(/[\s\u00a0]+/g, ' ') };
}

// CU-599 : page « Découvrir le prêt immobilier », publique et dans l'espace.
describe('Découvrir le prêt immobilier', () => {
  it('visiteuse : textes, étapes numérotées, exemple du jour, 12 informations, mentions et boutons', async () => {
    const { page, el, texte } = await ouvrir();
    expect(el('me-connecter')).not.toBeNull();
    expect(page.querySelectorAll('ol li')).toHaveLength(2);
    for (const t of ['200 000,00 €', '1 240,99 €', '4,58 %', '101 497,60 €', '301 497,60 €']) {
      expect(texte('exemple')).toContain(t);
    }
    expect(page.querySelectorAll('[data-test="informations"] h3')).toHaveLength(12);
    expect(texte('avertissement')).toBe('Texte provisoire, à valider par la conformité');
    expect(texte('engagement')).toContain('Un crédit vous engage');
    expect(page.querySelector('[data-fonctionnalite="simulateur-credit-immo"]')?.getAttribute('href')).toBe('/simulateur-credit-immobilier');
    expect(page.querySelector('[data-fonctionnalite="demande-credit-immo"]')?.getAttribute('data-etat')).toBe('bientot');
    expect(texte('compte')).toContain('Un compte est nécessaire pour déposer un dossier.');
    expect(el('ouvrir-compte')?.getAttribute('href')).toBe('/');
    expect(texte('version')).toContain('Version 2026-12-provisoire du 24/12/2026.');
  });

  it('cliente : ni en-tête public, ni « Ouvrir mon compte » ; sans avertissement ni exemple quand le serveur n’en donne pas', async () => {
    const { el, texte } = await ouvrir(true, { ...CONTENU, avertissement: null, exemple: null, exempleIndisponible: INDISPONIBLE });
    expect([el('me-connecter'), el('compte'), el('avertissement')]).toEqual([null, null, null]);
    expect(texte('exemple')).toContain(INDISPONIBLE);
  });

  it('CU-600 : « Commencer mon dossier », puis « Reprendre » avec un dossier en cours ; visiteuse : aucune lecture des dossiers', async () => {
    const libelle = async (dansEspace: boolean, reponse?: object | null) => {
      TestBed.resetTestingModule();
      const { page, http, rafraichir } = await ouvrir(dansEspace, CONTENU, true);
      const lecture = http.match('/api/backend/dossiers-credit-immo');
      expect(lecture).toHaveLength(dansEspace ? 1 : 0);
      lecture.forEach((r) => (reponse ? r.flush(reponse) : r.flush(null, { status: 500, statusText: 'Panne' })));
      await rafraichir();
      const bouton = page.querySelector('[data-fonctionnalite="demande-credit-immo"]')!;
      expect(bouton.getAttribute('href')).toBe('/dossier-pret-immobilier');
      return bouton.textContent!.trim();
    };
    expect(await libelle(true, { dossiers: [{ id: 7 }] })).toBe('Reprendre mon dossier');
    expect(await libelle(true, { dossiers: [] })).toBe('Commencer mon dossier');
    expect(await libelle(true, null)).toBe('Commencer mon dossier');
    expect(await libelle(false)).toBe('Commencer mon dossier');
  });

  it('interrupteur désactivé : message du serveur, aucun contenu ; panne : message général, puis nouvel essai', async () => {
    const { http, el, texte, rafraichir } = await ouvrir(false, null);
    http.expectOne(URL_PAGE).flush({ message: 'Le simulateur de prêt immobilier sera bientôt disponible.' }, { status: 409, statusText: 'Refus' });
    await rafraichir();
    expect(texte('message')).toContain('bientôt disponible');
    expect(el('informations')).toBeNull();
    el('reessayer')!.click();
    http.expectOne(URL_PAGE).flush(null, { status: 500, statusText: 'Panne' });
    await rafraichir();
    expect(texte('message')).toContain('n’a pas pu être chargée');
  });

  it('téléchargement : un PDF, puis message si sa création échoue', async () => {
    const { el, texte, rafraichir } = await ouvrir();
    const noms: string[] = [];
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) { noms.push(this.download); });
    const creer = vi.fn(() => 'blob:test');
    vi.stubGlobal('URL', Object.assign(URL, { createObjectURL: creer, revokeObjectURL: vi.fn() }));
    el('telecharger')!.click();
    await vi.waitFor(() => expect(noms).toEqual(['informations-pret-immobilier.pdf']), 5000);

    creer.mockImplementation(() => { throw new Error('panne'); });
    await rafraichir();
    el('telecharger')!.click();
    await vi.waitFor(async () => {
      await rafraichir();
      expect(texte('erreur-pdf')).toContain('n’a pas pu être créé');
    }, 5000);
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('PDF : les 12 informations, la version, la mention provisoire et l’avertissement de crédit, sur plusieurs pages', async () => {
    const { pages, texte } = await textePdf(CONTENU);
    expect(pages).toBeGreaterThan(1);
    for (let i = 1; i <= 12; i++) {
      expect(texte).toContain(`Texte n° ${i} : l'hypothèque coûte 1 240,99 €.`);
    }
    for (const t of ['Hi-Tech Bank', 'Version 2026-12-provisoire du 24/12/2026. Document créé le 03/02/2027.', CONTENU.avertissement!, CONTENU.engagement, `Page 1 sur ${pages}`]) {
      expect(texte).toContain(t);
    }
    const sansExemple = await textePdf({ ...CONTENU, avertissement: null, informations: [{ titre: '6. Un exemple', paragraphes: [INDISPONIBLE] }] });
    expect(sansExemple.texte).toContain(INDISPONIBLE);
    expect(sansExemple.texte).not.toContain('Texte provisoire');
  });

  it('PDF : un montant n’est jamais coupé en fin de ligne', () => {
    const police = { widthOfTextAtSize: (t: string) => t.length };
    expect(lignes('coût de 1\u202f240,99\u00a0€ par mois', police, 1, 15)).toEqual(['coût de', '1\u00a0240,99\u00a0€ par', 'mois']);
  });
});
