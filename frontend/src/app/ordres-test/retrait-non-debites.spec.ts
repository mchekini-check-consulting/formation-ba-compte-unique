import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { DetailRetrait } from './ordres';
import { RetraitNonDebites } from './retrait-non-debites';

const DETAIL: DetailRetrait = {
  numeroContrat: 'AV-20288744', montantSouscription: 500, gardes: 21, montantGarde: 500, retires: 54, montantRetire: 300, autres: 0, coherent: true,
};
const url = (r: { url: string }) => r.url === '/api/backend/test/ordres/non-debites';

describe('RetraitNonDebites (PO, 30/11/2026)', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  async function voir(reponse: DetailRetrait | null) {
    TestBed.configureTestingModule({ imports: [RetraitNonDebites], providers: [provideHttpClient(), provideHttpClientTesting()] });
    const fixture = TestBed.createComponent(RetraitNonDebites);
    await fixture.whenStable();
    const page = fixture.nativeElement as HTMLElement;
    const http = TestBed.inject(HttpTestingController);
    const champ = page.querySelector<HTMLInputElement>('#contrat-non-debites')!;
    champ.value = ' AV-20288744 ';
    champ.dispatchEvent(new Event('change'));
    page.querySelector('form')!.dispatchEvent(new Event('submit'));
    const lecture = http.expectOne(url);
    expect(lecture.request.params.get('contrat')).toBe('AV-20288744');
    if (reponse) {
      lecture.flush(reponse);
    } else {
      lecture.flush({ message: 'Ce contrat ne vient pas d’une souscription signée.' }, { status: 409, statusText: 'Conflict' });
    }
    await fixture.whenStable();
    return { fixture, http, page };
  }

  it('montre le détail et les montants, puis retire après confirmation', async () => {
    const { fixture, http, page } = await voir(DETAIL);
    const detail = page.querySelector('[data-test="detail-non-debites"]')!.textContent!;
    expect(detail).toContain('Gardés : 21 ordre(s), 500,00 €');
    expect(detail).toContain('Retirés : 54 ordre(s), 300,00 €');
    page.querySelector<HTMLButtonElement>('[data-test="retirer"]')!.click();
    const retrait = http.expectOne(url);
    expect(retrait.request.method).toBe('DELETE');
    retrait.flush(DETAIL);
    await fixture.whenStable();
    expect(page.querySelector('[role="status"]')!.textContent).toContain('54 ordre(s) retiré(s), 300,00 €');
  });

  it('refus du backend affiché, au détail comme au retrait', async () => {
    const { page } = await voir(null);
    expect(page.querySelector('[role="alert"]')!.textContent).toContain('souscription signée');
    TestBed.resetTestingModule();
    const suite = await voir(DETAIL);
    suite.page.querySelector<HTMLButtonElement>('[data-test="retirer"]')!.click();
    suite.http.expectOne(url).error(new ProgressEvent('error'));
    await suite.fixture.whenStable();
    expect(suite.page.querySelector('[role="alert"]')!.textContent).toContain('n’a pas abouti');
  });

  it('montant incohérent : aucun bouton de retrait', async () => {
    const { page } = await voir({ ...DETAIL, coherent: false });
    expect(page.querySelector('[data-test="retirer"]')).toBeNull();
    expect(page.textContent).toContain('le retrait est refusé');
  });
});
