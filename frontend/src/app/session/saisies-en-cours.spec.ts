import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import { ConnexionService } from '../connexion';
import { BrouillonProfil } from '../profil/brouillon-profil';
import { garderSimulation, lireSimulation } from '../simulateur-av/simulateur-av';
import { garderSimulationPer, lireSimulationPer } from '../simulateur-per/simulateur-per';
import { BrouillonSouscription } from '../tunnel/brouillon';
import { SaisiesEnCours } from './saisies-en-cours';
import { sessionFermee } from './session-fermee';
import { SuiviSession } from './suivi-session';

const SESSION = '/api/backend/connexion/session';
const ACTIVITE = `${SESSION}/activite`;
const NON_CONNECTEE = { status: 401, statusText: 'Unauthorized' };
const SAISIE = { montant: '777', origineFonds: null, precision: '', typeClause: 'NOMMEE' as const, lignes: [{ nom: 'DURAND', prenom: 'Léa', dateNaissance: '2001-02-03', quotePart: '100' }] };

// CU-571 : une saisie en cours n'est visible que par la cliente qui l'a tapée, et disparaît avec sa session.
describe('Saisies en cours et fermeture de session', () => {
  let http: HttpTestingController;
  let suivi: SuiviSession;
  let saisies: BrouillonSouscription;

  beforeEach(() => {
    vi.useFakeTimers();
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(withInterceptors([sessionFermee])), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    suivi = TestBed.inject(SuiviSession);
    saisies = TestBed.inject(BrouillonSouscription);
    vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
  });

  afterEach(() => {
    suivi.arreter();
    http.verify();
    localStorage.clear();
    vi.useRealTimers();
  });

  function connecter(identifiant = 'CLIENTE1') {
    suivi.ouvrir().subscribe({ error: () => undefined });
    http.expectOne(ACTIVITE).flush({ identifiant, expireDansSecondes: 600 });
  }

  function simuler() {
    garderSimulation({ versementInitial: 5000, versementProgramme: 0, frequence: 'AUCUNE', dureeAns: 8, capital: 6000 });
    garderSimulationPer({ versementInitial: 3000, versementMensuel: 0, ageDepart: 64, capital: 7000 });
  }

  function saisir() {
    saisies.garder('CLIENTE1', 'AV', SAISIE);
    saisies.garder('CLIENTE1', 'PER', SAISIE);
    TestBed.inject(BrouillonProfil).garder({ identifiant: 'CLIENTE1', valeurs: { tmi: '30' }, situationId: null });
    simuler();
  }

  function toutEstEfface() {
    expect(saisies.lire('CLIENTE1', 'AV')).toBeUndefined();
    expect(saisies.lire('CLIENTE1', 'PER')).toBeUndefined();
    expect(TestBed.inject(BrouillonProfil).reprendre('CLIENTE1')).toBeNull();
    expect(lireSimulation()).toBeNull();
    expect(lireSimulationPer()).toBeNull();
  }

  it('« Me déconnecter » efface tout, même si le serveur ne répond pas', () => {
    connecter();
    saisir();
    const enCours = TestBed.inject(SaisiesEnCours);
    enCours.retenirPage('/suivi?contrat=PER-1', true);
    suivi.deconnecter();
    http.expectOne('/api/backend/connexion/deconnexion').error(new ProgressEvent('panne'));
    toutEstEfface();
    expect(enCours.reprendrePage('CLIENTE1')).toBeNull(); // CU-577 : accueil à la connexion suivante
  });

  it("fin de session après 10 minutes d'inactivité : tout est effacé", () => {
    connecter();
    saisir();
    vi.advanceTimersByTime(600_000);
    http.match(SESSION).forEach((r) => r.flush({ motif: 'EXPIREE' }, NON_CONNECTEE));
    toutEstEfface();
  });

  it('déconnexion dans un autre onglet : tout est effacé ici aussi', () => {
    const canal = { onmessage: null as ((m: MessageEvent) => void) | null, postMessage: vi.fn(), close: vi.fn() };
    vi.stubGlobal('BroadcastChannel', vi.fn(function () {
      return canal;
    }));
    connecter();
    saisir();
    canal.onmessage!({ data: { type: 'deconnexion' } } as MessageEvent);
    toutEstEfface();
    vi.unstubAllGlobals();
  });

  it('demande refusée par le serveur (401) : tout est effacé', () => {
    connecter();
    saisir();
    TestBed.inject(HttpClient).get('/api/backend/souscriptions/av').subscribe({ error: () => undefined });
    http.expectOne('/api/backend/souscriptions/av').flush({ motif: 'EXPIREE' }, NON_CONNECTEE);
    toutEstEfface();
  });

  it('session fermée vue à l’ouverture d’une page (garde) : tout est effacé', () => {
    connecter();
    saisir();
    TestBed.inject(ConnexionService).session().subscribe({ error: () => undefined });
    http.expectOne(SESSION).flush({ motif: 'EXPIREE' }, NON_CONNECTEE);
    toutEstEfface();
  });

  it('une panne du serveur ou un changement de page ne perd rien', () => {
    connecter();
    saisir();
    TestBed.inject(ConnexionService).session().subscribe({ error: () => undefined });
    http.expectOne(SESSION).flush('', { status: 503, statusText: 'Indisponible' });
    suivi.arreter();
    connecter();
    expect(saisies.lire('CLIENTE1', 'AV')).toEqual(SAISIE);
    expect(lireSimulation()).not.toBeNull();
  });

  it.each([null, { motif: 'EXPIREE' }])('visiteuse qui simule puis est renvoyée vers la connexion : simulation gardée (%j)', (refus) => {
    simuler();
    TestBed.inject(ConnexionService).session().subscribe({ error: () => undefined });
    http.expectOne(SESSION).flush(refus, NON_CONNECTEE);
    connecter();
    expect(lireSimulation()?.versementInitial).toBe(5000);
    expect(lireSimulationPer()?.versementInitial).toBe(3000);
  });

  it('la saisie d’une autre cliente n’est jamais rendue, même si l’effacement a échoué', () => {
    saisies.garder('CLIENTE1', 'AV', SAISIE);
    expect(saisies.lire('CLIENTE2', 'AV')).toBeUndefined();
    expect(saisies.lire('CLIENTE1', 'AV')).toBeUndefined(); // jetée
  });
});
