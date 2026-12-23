import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { choisirScenario } from '../outils-test/scenarios';
import { EtapePiece } from './etape-piece';
import { MESSAGE_REPRISE_INDISPONIBLE, MESSAGE_REPRISE_TERMINEE } from './dossier';
import { IDENTITE_EXEMPLE } from './exemple';
import { MESSAGE_ANNULATION, MESSAGE_INDISPONIBLE } from './regles';

const URL = '/api/bouchons-identite/stripe-identity/verifications-document';

describe('EtapePiece', () => {
  let fixture: ComponentFixture<EtapePiece>;
  let page: HTMLElement;
  let http: HttpTestingController;
  let validee: boolean;
  let annulation: string | undefined;

  const fichier = (nom: string, type: string, taille: number) =>
    new File([new Uint8Array(taille)], nom, { type });
  const choisir = async (f: File) => {
    const champ = page.querySelector<HTMLInputElement>('input[type=file]')!;
    Object.defineProperty(champ, 'files', { value: [f], configurable: true });
    champ.dispatchEvent(new Event('change'));
    await fixture.whenStable();
  };
  const envoyer = async () => {
    page.querySelector<HTMLButtonElement>('.actions .pbtn:not(.ghost)')!.click();
    await fixture.whenStable();
  };
  const reponse = (suite: string, motif: string | null, message: string | null) => ({
    statut: 'X',
    motif,
    suite,
    statutDossier: suite === 'ANNULER' ? 'ANNULE' : 'EN_COURS_DE_VERIFICATION',
    message,
  });

  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [EtapePiece],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(EtapePiece);
    fixture.componentRef.setInput('dossierId', 'dossier-1');
    fixture.componentRef.setInput('identite', IDENTITE_EXEMPLE);
    validee = false;
    annulation = undefined;
    fixture.componentInstance.valide.subscribe(() => (validee = true));
    fixture.componentInstance.annule.subscribe((m) => (annulation = m));
    await fixture.whenStable();
    page = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => http.verify());

  it("n'envoie rien tant qu'aucun fichier accepté n'est choisi", async () => {
    expect(page.querySelector<HTMLButtonElement>('.actions .pbtn:not(.ghost)')!.disabled).toBe(true);
    await choisir(fichier('piece.docx', 'application/msword', 10));
    expect(page.querySelector('.badge.err')?.textContent).toBe('Refusé');
    expect(page.querySelector('[role=alert]')?.textContent).toContain('Format non accepté');
    expect(page.querySelector<HTMLButtonElement>('.actions .pbtn:not(.ghost)')!.disabled).toBe(true);
    http.expectNone(URL);
  });

  it('CU-573 : reprise, pièce vérifiée par le serveur ; refus et reprise plus valable', async () => {
    const REPRISE = '/api/backend/dossiers/dossier-1/reprise/piece';
    fixture.componentRef.setInput('reprise', true);
    await choisir(fichier('recto.jpg', 'image/jpeg', 1000));
    await envoyer();
    http.expectOne(REPRISE).flush('', { status: 503, statusText: 'Indisponible' });
    await fixture.whenStable();
    expect(page.querySelector('[role=alert]')?.textContent).toContain(MESSAGE_REPRISE_INDISPONIBLE);
    await envoyer();
    http.expectOne(REPRISE).flush('', { status: 409, statusText: 'Conflict' });
    await fixture.whenStable();
    expect(page.querySelector('[role=alert]')?.textContent).toContain(MESSAGE_REPRISE_TERMINEE);
    await envoyer();
    const requete = http.expectOne(REPRISE);
    expect(requete.request.body).toEqual({ code: 'PIECE_CONFORME_A_LA_SAISIE' });
    requete.flush(reponse('POURSUIVRE', null, null));
    expect(validee).toBe(true);
  });

  it('envoie la pièce avec la saisie et passe à la suite', async () => {
    await choisir(fichier('recto.jpg', 'image/jpeg', 1000));
    expect(page.querySelector('.badge.ok')?.textContent).toBe('Format valide');
    await envoyer();
    const requete = http.expectOne(URL);
    expect(requete.request.body).toEqual({
      dossierId: 'dossier-1',
      recto: 'PIECE_CONFORME_A_LA_SAISIE',
      verso: 'PIECE_CONFORME_A_LA_SAISIE',
      saisie: {
        nomNaissance: 'Dupont',
        prenoms: 'Marie Claire',
        dateNaissance: '1990-05-14',
        dateExpiration: '2031-06-30',
        typePiece: 'CARTE_NATIONALE_IDENTITE',
        nationalite: 'FRANCE',
      },
    });
    requete.flush(reponse('POURSUIVRE', null, null));
    expect(validee).toBe(true);
  });

  it('utilise le scénario choisi sur /test/scenarios, sans choix affiché dans l’écran (D4)', async () => {
    expect(page.querySelector('#scenario-piece')).toBeNull();
    choisirScenario('ouverture.piece', 'PIECE_EXPIREE');
    await choisir(fichier('recto.png', 'image/png', 1000));
    await envoyer();
    const requete = http.expectOne(URL);
    expect(requete.request.body.recto).toBe('PIECE_EXPIREE');
    requete.flush(reponse('ANNULER', 'document expiré', MESSAGE_ANNULATION));
    expect(annulation).toBe(`Motif : document expiré. ${MESSAGE_ANNULATION}`);
  });

  it('demande une autre photo si la pièce est illisible', async () => {
    await choisir(fichier('recto.png', 'image/png', 1000));
    await envoyer();
    http.expectOne(URL).flush(reponse('REPRENDRE', 'image illisible : photo floue, reflet ou bords coupés', null));
    await fixture.whenStable();
    expect(page.querySelector('.notice.warn')?.textContent).toContain('image illisible');
    expect(validee).toBe(false);
    expect(annulation).toBeUndefined();
  });

  it('indique une vérification impossible si le service ne répond pas', async () => {
    await choisir(fichier('recto.png', 'image/png', 1000));
    await envoyer();
    http.expectOne(URL).flush('', { status: 500, statusText: 'Erreur' });
    await fixture.whenStable();
    expect(page.querySelector('.notice.warn')?.textContent).toContain(MESSAGE_INDISPONIBLE);
  });

  it('accepte un fichier déposé par glisser-déposer', async () => {
    const zone = page.querySelector('.drop')!;
    zone.dispatchEvent(new Event('dragover'));
    await fixture.whenStable();
    expect(zone.classList).toContain('survol');
    const depot = new Event('drop') as Event & { dataTransfer: unknown };
    depot.dataTransfer = { files: [fichier('recto.gif', 'image/gif', 10)] };
    zone.dispatchEvent(depot);
    await fixture.whenStable();
    // Le fichier choisi remplace la zone de dépôt ; « Supprimer » la remet, sans survol.
    expect(page.querySelector('.row')?.textContent).toContain('recto.gif');
    expect(page.querySelector('.drop')).toBeNull();
    page.querySelector<HTMLButtonElement>('.fichier-actions .supprimer')!.click();
    await fixture.whenStable();
    expect(page.querySelector('.drop')?.classList).not.toContain('survol');
  });

  describe('Remplacer ou supprimer le fichier (PO, 13/12/2026)', () => {
    const bouton = (classe: string) => page.querySelector<HTMLButtonElement>(`.fichier-actions .${classe}`)!;
    const envoi = () => page.querySelector<HTMLButtonElement>('.actions .pbtn:not(.ghost)')!;

    it('affiche le nom, la taille et les boutons « Remplacer » et « Supprimer »', async () => {
      await choisir(fichier('recto.jpg', 'image/jpeg', 1024 * 1024));
      expect(page.querySelectorAll('.row')).toHaveLength(1);
      expect(page.querySelector('.row')?.textContent).toContain('recto.jpg · 1,0 Mo');
      expect(bouton('remplacer').textContent).toBe('Remplacer');
      expect(bouton('remplacer').getAttribute('aria-label')).toBe('Remplacer le fichier recto.jpg');
      expect(bouton('supprimer').getAttribute('aria-label')).toBe('Supprimer le fichier recto.jpg');
    });

    it('« Supprimer » vide le champ et bloque de nouveau l’envoi', async () => {
      await choisir(fichier('recto.jpg', 'image/jpeg', 1000));
      expect(envoi().disabled).toBe(false);
      bouton('supprimer').click();
      await fixture.whenStable();
      expect(page.querySelector('.row')).toBeNull();
      expect(page.querySelector('.drop')).not.toBeNull();
      expect(envoi().disabled).toBe(true);
      expect(page.querySelector('[aria-live]')?.textContent).toBe('Fichier recto.jpg supprimé.');
      http.expectNone(URL);
    });

    it('« Remplacer » rouvre le choix du fichier ; le nouveau fichier passe les mêmes contrôles', async () => {
      await choisir(fichier('recto.jpg', 'image/jpeg', 1000));
      const ouverture = vi.spyOn(page.querySelector<HTMLInputElement>('input[type=file]')!, 'click');
      bouton('remplacer').click();
      expect(ouverture).toHaveBeenCalled();
      await choisir(fichier('piece.docx', 'application/msword', 10));
      expect(page.querySelectorAll('.row')).toHaveLength(1);
      expect(page.querySelector('.row')?.textContent).toContain('piece.docx');
      expect(page.querySelector('.badge.err')?.textContent).toBe('Refusé');
      expect(page.querySelector('.notice.err')?.textContent).toContain('Format non accepté');
      expect(envoi().disabled).toBe(true);
      await choisir(fichier('lourd.png', 'image/png', 3 * 1024 * 1024));
      expect(page.querySelector('.notice.err')?.textContent).toContain('Fichier trop lourd');
      await choisir(fichier('verso.pdf', 'application/pdf', 1000));
      expect(page.querySelector('.badge.ok')?.textContent).toBe('Format valide');
      expect(page.querySelector('[aria-live]')?.textContent).toBe('Fichier verso.pdf choisi en remplacement.');
      expect(envoi().disabled).toBe(false);
    });

    it('pendant la vérification, ni « Remplacer » ni « Supprimer »', async () => {
      await choisir(fichier('recto.jpg', 'image/jpeg', 1000));
      await envoyer();
      expect(bouton('remplacer').disabled).toBe(true);
      expect(bouton('supprimer').disabled).toBe(true);
      expect(page.querySelector<HTMLInputElement>('input[type=file]')!.disabled).toBe(true);
      http.expectOne(URL).flush(reponse('REPRENDRE', 'image illisible', null));
      await fixture.whenStable();
      expect(bouton('remplacer').disabled).toBe(false);
    });
  });
});
