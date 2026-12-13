import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { PresenceTest } from './presence-test';
import { PAGES_DE_TEST } from './sommaire-test';

const LISTE = '/api/backend/test/presence';

describe('PresenceTest (« Passer la vérification de présence », PO 13/12/2026)', () => {
  let fixture: ComponentFixture<PresenceTest>;
  let page: HTMLElement;
  let http: HttpTestingController;

  const afficher = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [PresenceTest],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(PresenceTest);
    page = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => http.verify());

  it('est rangée dans la rubrique « Ouverture de compte » des outils de recette', () => {
    http.expectOne(LISTE).flush([]);
    const ouverture = PAGES_DE_TEST.find((p) => p.parcours === 'Ouverture de compte')!;
    expect(ouverture.pages).toContainEqual({ lien: '/test/presence', libelle: 'Passer la vérification de présence' });
  });

  it('liste les dossiers bloqués : référence et date de début, sans nom', async () => {
    http.expectOne(LISTE).flush([{ reference: 'ref-1', commenceLe: '2026-12-13T09:30:00Z' }]);
    await afficher();
    const ligne = page.querySelector('table[data-test=dossiers] tbody tr')!;
    expect(ligne.textContent).toContain('ref-1');
    expect(ligne.textContent).toContain('13/12/2026 10:30');
    expect(page.querySelectorAll('thead th')).toHaveLength(3);
  });

  it('« Passer » valide l’étape, confirme, puis relit la liste', async () => {
    http.expectOne(LISTE).flush([{ reference: 'ref-1', commenceLe: null }]);
    await afficher();
    const bouton = page.querySelector<HTMLButtonElement>('[data-test=passer]')!;
    expect(bouton.getAttribute('aria-label')).toBe('Passer la vérification de présence du dossier ref-1');
    bouton.click();
    await afficher();
    expect(bouton.disabled).toBe(true);
    const appel = http.expectOne('/api/backend/test/presence/ref-1/passer');
    expect(appel.request.method).toBe('POST');
    appel.flush(null, { status: 204, statusText: 'No Content' });
    http.expectOne(LISTE).flush([]);
    await afficher();
    expect(page.querySelector('[role=status]')?.textContent).toContain('Vérification de présence passée pour le dossier ref-1.');
    expect(page.querySelector('[data-test=aucun]')).not.toBeNull();
  });

  it('refus du serveur : son message, et la liste est relue', async () => {
    http.expectOne(LISTE).flush([{ reference: 'ref-1', commenceLe: null }]);
    await afficher();
    page.querySelector<HTMLButtonElement>('[data-test=passer]')!.click();
    http.expectOne('/api/backend/test/presence/ref-1/passer').flush(
      { message: 'Ce dossier n’attend pas la vérification de présence.' },
      { status: 404, statusText: 'Not Found' },
    );
    http.expectOne(LISTE).flush([]);
    await afficher();
    expect(page.querySelector('[role=alert]')?.textContent).toContain('n’attend pas la vérification de présence');
  });

  it('hors local, dev et qualif (404) ou bouchon sans réponse : message, pas de liste ; « Actualiser » relit', async () => {
    http.expectOne(LISTE).flush('', { status: 404, statusText: 'Not Found' });
    await afficher();
    expect(page.querySelector('[role=alert]')?.textContent).toContain('Page de test indisponible');
    expect(page.querySelector('table')).toBeNull();
    page.querySelector<HTMLButtonElement>('[data-test=actualiser]')!.click();
    http.expectOne(LISTE).flush({ message: 'Le bouchon d’identification ne répond pas : réessayez plus tard.' }, { status: 503, statusText: 'Indisponible' });
    await afficher();
    expect(page.querySelector('[role=alert]')?.textContent).toContain('ne répond pas');
  });
});
