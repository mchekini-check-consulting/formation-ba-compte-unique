import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { DocumentsService, jourDeSignature } from './documents';

describe('DocumentsService (CU-34)', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('appelle les routes /documents du backend avec le cookie de session', () => {
    const service = TestBed.inject(DocumentsService);
    service.mesDocuments().subscribe();
    service.lire('ref 1').subscribe();

    const liste = http.expectOne({ method: 'GET', url: '/api/backend/documents' });
    const copie = http.expectOne({ method: 'GET', url: '/api/backend/documents/ref%201' });
    for (const requete of [liste, copie]) {
      expect(requete.request.withCredentials).toBe(true);
      requete.flush(null);
    }
  });

  it('date de signature affichée à Paris', () => {
    expect(jourDeSignature('2026-12-02T10:00:00Z')).toBe('02/12/2026');
    expect(jourDeSignature('2026-12-02T23:30:00Z')).toBe('03/12/2026');
  });
});
