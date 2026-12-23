import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BehaviorSubject } from 'rxjs';
import { FonctionnalitesService } from '../fonctionnalites/fonctionnalites';
import { choisirScenario } from '../outils-test/scenarios';
import { DELAI_SONDAGE_MS, EtapeSelfie } from './etape-selfie';
import { MESSAGE_ANNULATION, MESSAGE_INDISPONIBLE } from './regles';

const URL = '/api/bouchons-identite/stripe-identity/verifications-selfie';
const REPRISE = '/api/backend/dossiers/dossier-1/reprise/selfie';
const DERNIER = `${URL}/dossier-1/dernier`;

describe('EtapeSelfie', () => {
  let fixture: ComponentFixture<EtapeSelfie>;
  let page: HTMLElement;
  let http: HttpTestingController;
  let validee: boolean;
  let suite: string | null;
  let annulation: string | undefined;
  const arret = vi.fn();
  const getUserMedia = vi.fn();
  /** Interrupteurs des fonctionnalités : « Outils de test » désactivé par défaut (preprod, prod). */
  let etats: BehaviorSubject<Record<string, boolean>>;

  const cliquer = async (texte: string) => {
    [...page.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.includes(texte))!.click();
    await fixture.whenStable();
  };
  const reponse = (suite: string, message: string | null) => ({
    resultat: 'X',
    score: null,
    suite,
    statutDossier: suite === 'ANNULER' ? 'ANNULE' : 'EN_COURS_DE_VERIFICATION',
    message,
  });

  beforeEach(async () => {
    localStorage.clear();
    etats = new BehaviorSubject<Record<string, boolean>>({});
    arret.mockReset();
    getUserMedia.mockReset().mockResolvedValue({ getTracks: () => [{ stop: arret }] });
    Object.defineProperty(navigator, 'mediaDevices', { value: { getUserMedia }, configurable: true });
    await TestBed.configureTestingModule({
      imports: [EtapeSelfie],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: FonctionnalitesService, useValue: { etats: () => etats } },
      ],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(EtapeSelfie);
    fixture.componentRef.setInput('dossierId', 'dossier-1');
    validee = false;
    annulation = undefined;
    fixture.componentInstance.valide.subscribe((etape) => {
      validee = true;
      suite = etape;
    });
    fixture.componentInstance.annule.subscribe((m) => (annulation = m));
    await fixture.whenStable();
    page = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => http.verify());

  it('guide la cliente puis ouvre la caméra', async () => {
    expect(page.textContent).toContain('Tournez doucement la tête vers la gauche, puis vers la droite.');
    await cliquer('Démarrer la caméra');
    expect(getUserMedia).toHaveBeenCalled();
    expect(page.querySelector('video')).not.toBeNull();
  });

  it('envoie le selfie, coupe la caméra et passe à la suite', async () => {
    await cliquer('Démarrer la caméra');
    await cliquer('Vérifier mon selfie');
    const requete = http.expectOne(URL);
    expect(requete.request.body).toEqual({ dossierId: 'dossier-1', selfie: 'SELFIE_CONFORME' });
    requete.flush(reponse('POURSUIVRE', null));
    expect(validee).toBe(true);
    expect(arret).toHaveBeenCalled();
  });

  it('CU-573 : reprise, selfie vérifié par le serveur, qui donne l’étape où continuer', async () => {
    fixture.componentRef.setInput('reprise', true);
    await cliquer('Démarrer la caméra');
    await cliquer('Vérifier mon selfie');
    const requete = http.expectOne(REPRISE);
    expect(requete.request.body).toEqual({ code: 'SELFIE_CONFORME' });
    requete.flush({ ...reponse('POURSUIVRE', null), etape: 'SIGNATURE' });
    expect(validee).toBe(true);
    expect(suite).toBe('SIGNATURE');
  });

  it('annule la demande si le selfie ne correspond pas', async () => {
    expect(page.querySelector('#scenario-selfie')).toBeNull();
    choisirScenario('ouverture.selfie', 'SELFIE_DIFFERENT');
    await cliquer('Démarrer la caméra');
    await cliquer('Vérifier mon selfie');
    const requete = http.expectOne(URL);
    expect(requete.request.body.selfie).toBe('SELFIE_DIFFERENT');
    requete.flush(reponse('ANNULER', MESSAGE_ANNULATION));
    expect(annulation).toBe(MESSAGE_ANNULATION);
  });

  it('indique une vérification impossible si le service ne répond pas', async () => {
    await cliquer('Démarrer la caméra');
    await cliquer('Vérifier mon selfie');
    http.expectOne(URL).flush(reponse('REESSAYER_PLUS_TARD', MESSAGE_INDISPONIBLE));
    await fixture.whenStable();
    expect(page.querySelector('[role=alert]')?.textContent).toContain(MESSAGE_INDISPONIBLE);
    await cliquer('Vérifier mon selfie');
    http.expectOne(URL).flush('', { status: 500, statusText: 'Erreur' });
    await fixture.whenStable();
    expect(page.querySelector('[role=alert]')?.textContent).toContain(MESSAGE_INDISPONIBLE);
    expect(validee).toBe(false);
  });

  it("explique comment autoriser la caméra refusée, sans rien envoyer", async () => {
    getUserMedia.mockRejectedValue(new Error('NotAllowedError'));
    await cliquer('Démarrer la caméra');
    expect(page.querySelector('h2')?.textContent).toBe('Autorisez la caméra');
    expect(page.querySelector('[role=alert]')?.textContent).toContain('Vérification impossible, réessayez');
    http.expectNone(URL);
    getUserMedia.mockResolvedValue({ getTracks: () => [] });
    await cliquer('Réessayer');
    expect(page.querySelector('video')).not.toBeNull();
  });

  it("revient à l'accueil de la demande en coupant la caméra", async () => {
    let retour = false;
    fixture.componentInstance.retour.subscribe(() => (retour = true));
    await cliquer('Démarrer la caméra');
    await cliquer('Retour');
    expect(retour).toBe(true);
    expect(arret).toHaveBeenCalled();
  });

  describe('« Passer la vérification de présence » depuis les outils de recette (PO, 13/12/2026)', () => {
    afterEach(() => vi.useRealTimers());

    const activerOutilsDeTest = async () => {
      vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
      etats.next({ 'outils-test': true });
      fixture.detectChanges();
      await fixture.whenStable();
    };

    it('outils de test actifs : passe seul à l’étape suivante quand un selfie conforme est enregistré', async () => {
      await activerOutilsDeTest();
      await cliquer('Démarrer la caméra');
      await vi.advanceTimersByTimeAsync(DELAI_SONDAGE_MS);
      http.expectOne(DERNIER).flush({ resultat: null });
      expect(validee).toBe(false);
      await vi.advanceTimersByTimeAsync(DELAI_SONDAGE_MS);
      http.expectOne(DERNIER).flush({ resultat: 'CORRESPONDANCE' });
      expect(validee).toBe(true);
      expect(arret).toHaveBeenCalled();
      // Une seule fois : plus aucune lecture ensuite.
      await vi.advanceTimersByTimeAsync(DELAI_SONDAGE_MS * 3);
      http.expectNone(DERNIER);
    });

    it('CU-573 : reprise, le serveur relit lui-même le selfie enregistré avant de continuer', async () => {
      fixture.componentRef.setInput('reprise', true);
      await activerOutilsDeTest();
      await vi.advanceTimersByTimeAsync(DELAI_SONDAGE_MS);
      http.expectOne(DERNIER).flush({ resultat: 'CORRESPONDANCE' });
      expect(validee).toBe(false);
      const requete = http.expectOne(REPRISE);
      expect(requete.request.body).toEqual({ code: null });
      requete.flush({ ...reponse('POURSUIVRE', null), etape: 'QUESTIONS' });
      expect(suite).toBe('QUESTIONS');
    });

    it('rien ne change à l’écran ; une erreur de lecture ou un autre résultat sont ignorés', async () => {
      const avant = page.textContent;
      await activerOutilsDeTest();
      expect(page.textContent).toBe(avant);
      await vi.advanceTimersByTimeAsync(DELAI_SONDAGE_MS);
      http.expectOne(DERNIER).flush('', { status: 404, statusText: 'Not Found' });
      await vi.advanceTimersByTimeAsync(DELAI_SONDAGE_MS);
      http.expectOne(DERNIER).flush({ resultat: 'INDISPONIBILITE_TECHNIQUE' });
      expect(validee).toBe(false);
      expect(page.textContent).toBe(avant);
      fixture.destroy();
      await vi.advanceTimersByTimeAsync(DELAI_SONDAGE_MS);
      http.expectNone(DERNIER);
    });

    it('pas de lecture pendant une vérification en cours', async () => {
      await activerOutilsDeTest();
      await cliquer('Démarrer la caméra');
      await cliquer('Vérifier mon selfie');
      await vi.advanceTimersByTimeAsync(DELAI_SONDAGE_MS);
      expect(http.match(DERNIER)).toHaveLength(0);
      http.expectOne(URL).flush({ resultat: 'CORRESPONDANCE', score: 96, suite: 'POURSUIVRE', statutDossier: 'EN_COURS_DE_VERIFICATION', message: null });
      expect(validee).toBe(true);
    });

    it('outils de test désactivés (préproduction, production) : aucune lecture', async () => {
      vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
      etats.next({ 'outils-test': false });
      fixture.detectChanges();
      await fixture.whenStable();
      await vi.advanceTimersByTimeAsync(DELAI_SONDAGE_MS * 3);
      expect(http.match(DERNIER)).toHaveLength(0);
      expect(validee).toBe(false);
    });
  });
});
