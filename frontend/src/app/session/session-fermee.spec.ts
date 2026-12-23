import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { NavigationStart, Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import { SaisiesEnCours } from './saisies-en-cours';
import { sessionFermee } from './session-fermee';

const NON_CONNECTEE = { status: 401, statusText: 'Unauthorized' };

// CU-169 : un 401 du backend renvoie vers la connexion, avec « Session expirée » si la session
// présentée a été fermée (expirée ou révoquée), sans message après une déconnexion volontaire.
describe('Intercepteur sessionFermee', () => {
  let http: HttpTestingController;
  let client: HttpClient;
  let navigation: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([sessionFermee])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    client = TestBed.inject(HttpClient);
    navigation = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
  });

  afterEach(() => http.verify());

  const appeler = (url: string) => {
    let erreur = 0;
    client.get(url).subscribe({ error: (e) => (erreur = e.status) });
    return () => erreur;
  };

  it('session révoquée ou expirée : connexion avec le motif « session_expiree »', () => {
    const statut = appeler('/api/backend/comptes');
    http.expectOne('/api/backend/comptes').flush({ motif: 'EXPIREE' }, NON_CONNECTEE);
    expect(navigation).toHaveBeenCalledWith(['/connexion'], { queryParams: { motif: 'session_expiree' } });
    expect(statut()).toBe(401);
  });

  it('sans cookie de session (déconnexion volontaire) : connexion sans message', () => {
    appeler('/api/backend/comptes/5');
    http.expectOne('/api/backend/comptes/5').flush('', NON_CONNECTEE);
    expect(navigation).toHaveBeenCalledWith(['/connexion'], {});
  });

  it.each(['/api/backend/connexion', '/api/backend/connexion/session', '/api/backend/connexion/session/activite'])(
    "le 401 de %s reste traité par l'écran (identifiants refusés, gardes, suivi)",
    (url) => {
      appeler(url);
      http.expectOne(url).flush({ motif: 'EXPIREE' }, NON_CONNECTEE);
      expect(navigation).not.toHaveBeenCalled();
    },
  );

  it('CU-577 : deux demandes refusées à la suite ne redirigent qu’une fois ; la page affichée est retenue pour la même cliente', async () => {
    navigation.mockRestore();
    const router = TestBed.inject(Router);
    router.resetConfig([{ path: '**', children: [] }]);
    const saisies = TestBed.inject(SaisiesEnCours);
    saisies.sessionOuverte('CLIENTE1');
    await router.navigateByUrl('/suivi?contrat=PER-1');
    const redirections: string[] = [];
    router.events.subscribe((e) => {
      if (e instanceof NavigationStart) redirections.push(e.url);
    });
    ['/api/backend/a', '/api/backend/b', '/api/backend/c'].forEach(appeler);
    http.expectOne('/api/backend/a').flush({ motif: 'EXPIREE' }, NON_CONNECTEE);
    http.expectOne('/api/backend/b').flush({ motif: 'EXPIREE' }, NON_CONNECTEE);
    await TestBed.inject(ApplicationRef).whenStable();
    http.expectOne('/api/backend/c').flush('', NON_CONNECTEE);
    await TestBed.inject(ApplicationRef).whenStable();
    expect(redirections).toEqual(['/connexion?motif=session_expiree']);
    expect(saisies.reprendrePage('CLIENTE1')).toBe('/suivi?contrat=PER-1');
  });

  it("les autres erreurs ne renvoient pas vers la connexion", () => {
    appeler('/api/backend/comptes');
    http.expectOne('/api/backend/comptes').flush('', { status: 500, statusText: 'Erreur' });
    expect(navigation).not.toHaveBeenCalled();
  });
});
