import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { getDocument } from 'pdfjs-dist/legacy/build/pdf.mjs';
import { creerFiche } from '../decouverte-immo/informations-pdf';
import { BoutonFicheAssurance, FicheAssurance } from './bouton-fiche-assurance';

const FICHE: FicheAssurance = { titre: 'L’assurance de votre prêt immobilier', mention: 'Version provisoire', parties: [{ titre: 'Questions de santé', paragraphes: ['Jusqu’à 200\u00a0000\u00a0€, aucune question.', 'Sinon, l’assureur vous les pose.'] }] };

async function textePdf(fiche: FicheAssurance): Promise<string> {
  const document = await getDocument({ data: await creerFiche(fiche) }).promise;
  const contenu = await (await document.getPage(1)).getTextContent();
  return contenu.items.map((i) => ('str' in i ? i.str : '')).join(' ').replace(/[\s\u00a0]+/g, ' ');
}

// CU-606 : fiche d'information sur l'assurance.
describe('Fiche d’information sur l’assurance', () => {
  function ouvrir(dossierId: number | null) {
    TestBed.configureTestingModule({ imports: [BoutonFicheAssurance], providers: [provideHttpClient(), provideHttpClientTesting()] });
    const fixture = TestBed.createComponent(BoutonFicheAssurance);
    fixture.componentRef.setInput('dossierId', dossierId);
    fixture.detectChanges();
    const el = (nom: string) => (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(`[data-test="${nom}"]`);
    return { fixture, el, http: TestBed.inject(HttpTestingController) };
  }

  it('simulateur : lecture seule, sans session ; PDF téléchargé, un seul envoi par double clic', async () => {
    const noms: string[] = [];
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) { noms.push(this.download); });
    URL.createObjectURL = () => 'blob:x';
    URL.revokeObjectURL = () => undefined;
    const { el, http } = ouvrir(null);
    el('fiche-assurance')!.click();
    el('fiche-assurance')!.click();
    const demande = http.expectOne({ method: 'GET', url: '/api/backend/fiche-assurance-emprunteur' });
    expect(demande.request.withCredentials).toBe(false);
    demande.flush(FICHE);
    await vi.waitFor(() => expect(noms).toEqual(['fiche-assurance-emprunteur.pdf']), 15_000);
    vi.restoreAllMocks();
  }, 20_000); // premier PDF : la bibliothèque est chargée à ce moment

  it('échec : message simple, puis nouvel essai possible', async () => {
    const { fixture, el, http } = ouvrir(7);
    el('fiche-assurance')!.click();
    http.expectOne({ method: 'POST', url: '/api/backend/dossiers-credit-immo/7/assurance/fiche' }).error(new TypeError('Failed to fetch') as unknown as ProgressEvent);
    await vi.waitFor(() => {
      fixture.detectChanges();
      expect(el('erreur-fiche')!.textContent).toBe('La fiche n’a pas pu être téléchargée. Réessayez.');
    });
    expect(el('fiche-assurance')!.getAttribute('aria-disabled')).toBe('false');
  });

  it('PDF : titre, mention hors production et texte du serveur', async () => {
    const texte = await textePdf(FICHE);
    for (const attendu of ['Hi-Tech Bank', 'Version provisoire', 'Questions de santé', '200 000 €', 'Page 1 sur 1']) {
      expect(texte).toContain(attendu);
    }
    expect(await textePdf({ ...FICHE, mention: null })).not.toContain('Version provisoire');
  });
});
