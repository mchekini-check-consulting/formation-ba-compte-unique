import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { DemandeConseiller, VirementsService } from './virements';

describe('VirementsService (CU-147)', () => {
  let http: HttpTestingController;
  let service: VirementsService;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(VirementsService);
  });

  afterEach(() => http.verify());

  it('prépare puis signe un virement avec le cookie de session', () => {
    service.preparer({ beneficiaireId: 8, montant: '12,50', libelle: 'Loyer' }).subscribe();
    service.signer(21, '123456').subscribe();

    const preparer = http.expectOne({ method: 'POST', url: '/api/backend/virements' });
    expect(preparer.request.withCredentials).toBe(true);
    expect(preparer.request.body).toEqual({ beneficiaireId: 8, montant: '12,50', libelle: 'Loyer' });
    preparer.flush({});
    const signer = http.expectOne({ method: 'POST', url: '/api/backend/virements/21/signature' });
    expect(signer.request.withCredentials).toBe(true);
    expect(signer.request.body).toEqual({ code: '123456' });
    signer.flush({});
  });

  it('CU-707 : demandes au conseiller, avec le cookie de session', () => {
    const fichier = new File(['x'], 'facture.pdf');
    const demande = { id: 3, statut: 'BLOQUE' } as DemandeConseiller;
    service.demandes().subscribe();
    service.demander({ beneficiaireId: 8, montant: '22900', libelle: 'Voiture' }, 'Achat', fichier, 'cle-1').subscribe();
    service.annulerDemande(demande).subscribe();
    service.codeDemande(3).subscribe();
    service.justificatif(3).subscribe();

    const appels = http.match(() => true);
    expect(appels.map((a) => `${a.request.method} ${a.request.url.replace('/api/backend/virements', '')}`)).toEqual([
      'GET /demandes', 'POST /demandes', 'POST /demandes/3/annulation', 'POST /demandes/3/code', 'GET /demandes/3/justificatif',
    ]);
    expect(appels.every((a) => a.request.withCredentials)).toBe(true);
    const corps = appels[1].request.body as FormData;
    expect(['cle', 'beneficiaireId', 'montant', 'libelle', 'motif'].map((c) => corps.get(c))).toEqual(['cle-1', '8', '22900', 'Voiture', 'Achat']);
    expect((corps.get('fichier') as File).name).toBe('facture.pdf');
    expect(appels[2].request.body).toEqual({ statut: 'BLOQUE' });
  });

  it('simule un refus de la banque destinataire (bouchon de test)', () => {
    service.simulerRefus(21, 'Compte clôturé').subscribe();

    const refus = http.expectOne({ method: 'POST', url: '/api/backend/test/virements/21/refus' });
    expect(refus.request.body).toEqual({ motif: 'Compte clôturé' });
    refus.flush({});
  });
});
