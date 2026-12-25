import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Observable } from 'rxjs';
import { DossierImmoService } from './dossier-immo';

const URL = '/api/backend/dossiers-credit-immo';

// CU-417 : sur le cluster, le backend a une autre adresse que l'écran ; sans withCredentials, le cookie de session ne part pas.
describe('DossierImmoService', () => {
  const appels: [string, string, string, (s: DossierImmoService) => Observable<unknown>][] = [
    ['accueil', 'GET', URL, (s) => s.accueil()],
    ['commencer', 'POST', URL, (s) => s.commencer(false, false)],
    ['lire', 'GET', `${URL}/7`, (s) => s.lire(7)],
    ['enregistrer', 'PUT', `${URL}/7/projet`, (s) => s.enregistrer(7, 'projet', {})],
    ['situation', 'GET', `${URL}/7/situation`, (s) => s.situation(7)],
    ['declarer', 'PUT', `${URL}/7/situation/revenus`, (s) => s.declarer(7, 'revenus', {})],
    ['confirmer', 'POST', `${URL}/7/confirmation`, (s) => s.confirmer(7, 1, 1, true)],
    ['documents', 'GET', `${URL}/7/documents`, (s) => s.documents(7)],
    ['deposer', 'POST', `${URL}/7/documents`, (s) => s.deposer(7, 'IMPOTS-0', new File(['x'], 'a.pdf'))],
    ['declarerAutresBanques', 'PUT', `${URL}/7/documents/autres-banques`, (s) => s.declarerAutresBanques(7, true)],
    ['telechargerFichier', 'GET', `${URL}/7/documents/fichiers/3`, (s) => s.telechargerFichier(7, 3)],
    ['supprimerFichier', 'DELETE', `${URL}/7/documents/fichiers/3`, (s) => s.supprimerFichier(7, 3)],
    ['supprimer', 'DELETE', `${URL}/7`, (s) => s.supprimer(7)],
  ];

  it.each(appels)('%s : la session est envoyée', (_nom, method, url, appeler) => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    appeler(TestBed.inject(DossierImmoService)).subscribe();
    expect(TestBed.inject(HttpTestingController).expectOne({ method, url }).request.withCredentials).toBe(true);
  });
});
