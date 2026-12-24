import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AchatImmo, DemandeImmo, SimulateurImmoService } from './simulateur-immo';

// CU-417 : la session part avec les demandes de la cliente connectée, jamais avec celles de la visiteuse.
describe('SimulateurImmoService', () => {
  it.each([
    [true, '/api/backend/mon-simulateur-credit-immo'],
    [false, '/api/backend/simulateur-credit-immo'],
  ])('cliente connectée : %s, session envoyée ou non selon le cas', (cliente, url) => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const [service, http] = [TestBed.inject(SimulateurImmoService), TestBed.inject(HttpTestingController)];
    service.hypotheses(cliente).subscribe();
    service.simuler({} as DemandeImmo, cliente).subscribe();
    service.estimerFraisNotaire({} as AchatImmo).subscribe();
    expect(http.expectOne(url).request.withCredentials).toBe(cliente);
    expect(http.expectOne(`${url}/simulations`).request.withCredentials).toBe(cliente);
    expect(http.expectOne('/api/backend/simulateur-credit-immo/frais-notaire').request.withCredentials).toBe(false);
  });
});
