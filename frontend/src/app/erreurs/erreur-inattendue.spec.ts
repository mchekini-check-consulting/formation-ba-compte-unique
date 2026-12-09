import { HttpClient, HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { MESSAGE_ERREUR_INATTENDUE, erreurInattendue } from './erreur-inattendue';

// CU-543 scénario 3 : une erreur inattendue du serveur (500) donne le message générique ; le reste ne change pas.
describe('Intercepteur erreurInattendue', () => {
  let http: HttpTestingController;
  let client: HttpClient;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(withInterceptors([erreurInattendue])), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    client = TestBed.inject(HttpClient);
  });

  afterEach(() => http.verify());

  const appeler = (url: string) => {
    let recue: HttpErrorResponse | undefined;
    client.post(url, {}).subscribe({ error: (e: HttpErrorResponse) => (recue = e) });
    return () => recue;
  };

  it('500 : message générique, sans le détail technique de Spring', () => {
    const erreur = appeler('/api/backend/versements-libres/1/signature');
    http
      .expectOne('/api/backend/versements-libres/1/signature')
      .flush(
        { status: 500, error: 'Internal Server Error', path: '/versements-libres/1/signature' },
        { status: 500, statusText: 'Internal Server Error' },
      );

    expect(erreur()?.status).toBe(500);
    expect(erreur()?.error).toEqual({ message: MESSAGE_ERREUR_INATTENDUE });
    expect(erreur()?.url).toBe('/api/backend/versements-libres/1/signature');
  });

  it('refus métier (409) : le message du serveur est gardé', () => {
    const erreur = appeler('/api/backend/versements-libres/1/signature');
    http
      .expectOne('/api/backend/versements-libres/1/signature')
      .flush({ message: 'Solde insuffisant' }, { status: 409, statusText: 'Conflict' });

    expect(erreur()?.error).toEqual({ message: 'Solde insuffisant' });
  });

  it('panne prévue par une story (503) : son message est gardé', () => {
    const erreur = appeler('/api/backend/beneficiaires');
    http
      .expectOne('/api/backend/beneficiaires')
      .flush({ message: 'Vérification impossible, réessayez plus tard' }, { status: 503, statusText: 'Unavailable' });

    expect(erreur()?.status).toBe(503);
    expect(erreur()?.error).toEqual({ message: 'Vérification impossible, réessayez plus tard' });
  });

  it('réponse réussie : rien ne change', () => {
    let recu: unknown;
    client.get('/api/backend/comptes').subscribe((r) => (recu = r));
    http.expectOne('/api/backend/comptes').flush({ solde: 10 });

    expect(recu).toEqual({ solde: 10 });
  });
});
