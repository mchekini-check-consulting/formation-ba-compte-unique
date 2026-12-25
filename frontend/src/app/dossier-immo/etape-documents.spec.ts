import { HttpEventType, HttpXhrBackend, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { DocumentDemande, Documents, tailleLisible } from './documents';
import { DossierImmoService } from './dossier-immo';
import { envoiSuivi } from './envoi-suivi';
import { EtapeDocuments } from './etape-documents';

const URL_DOCUMENTS = '/api/backend/dossiers-credit-immo/7/documents';
const LE = '2026-12-24T10:00:00+01:00';
const demande = (cle: string, titre: string, reste: Partial<DocumentDemande> = {}): DocumentDemande => ({
  cle, titre, aFournir: 'Vos 2 derniers avis d’imposition', utilite: 'Pour vérifier vos revenus.', etat: 'A_DEPOSER', raison: null, le: null, depot: true, suppression: false, fichiers: [], ...reste,
});
const FICHIER = { id: 3, nom: 'avis.pdf', format: 'PDF' as const, taille: 1536000, deposeLe: LE };
const VIDE: Documents = {
  recus: 0, obligatoires: 2, complet: false, messageDepot: null, environnementTest: true, aucunCompteAilleurs: false, choixComptesPossible: true,
  documents: [demande('IMPOTS-0', 'Avis d’imposition'), demande('DEVIS-0', 'Devis')],
};
const RECU: Documents = { ...VIDE, recus: 1, documents: [demande('IMPOTS-0', 'Avis d’imposition', { etat: 'RECU', le: LE, suppression: true, fichiers: [FICHIER] }), VIDE.documents[1]] };

async function ouvrir(vue: Documents | null) {
  TestBed.configureTestingModule({ imports: [EtapeDocuments], providers: [provideHttpClient(), provideHttpClientTesting()] });
  const fixture = TestBed.createComponent(EtapeDocuments);
  fixture.componentRef.setInput('dossierId', 7);
  document.body.appendChild(fixture.nativeElement);
  const depots = vi.fn();
  fixture.componentInstance.depose.subscribe(depots);
  const http = TestBed.inject(HttpTestingController);
  const page = fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  const el = <T extends HTMLElement>(nom: string, dans: ParentNode = page) => dans.querySelector<T>(`[data-test="${nom}"]`);
  const texte = (nom: string, dans: ParentNode = page) => el(nom, dans)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  const clic = async (nom: string) => {
    el(nom)!.click();
    await rafraichir();
  };
  const lacher = async (cle: string, ...fichiers: File[]) => {
    const evenement = Object.assign(new Event('drop', { cancelable: true }), { dataTransfer: { files: fichiers } });
    page.querySelector(`label[for="fichier-${cle}"]`)!.dispatchEvent(evenement);
    await rafraichir();
  };
  const envoi = () => http.expectOne({ method: 'POST', url: URL_DOCUMENTS });
  const document_ = (cle: string) => el(`document-${cle}`)!;
  await rafraichir();
  if (vue) {
    http.expectOne(URL_DOCUMENTS).flush(vue);
    await rafraichir();
  }
  return { page, http, el, texte, clic, lacher, envoi, rafraichir, depots, document_, composant: fixture.componentInstance };
}

const pdf = (taille = 4) => {
  const f = new File(['%PDF'], 'avis.pdf', { type: 'application/pdf' });
  Object.defineProperty(f, 'size', { value: taille });
  return f;
};

// CU-604 : étape « Mes documents ».
describe('Mes documents', () => {
  afterEach(() => {
    document.body.replaceChildren();
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('liste du serveur : compteur, ce qu’il faut fournir, à quoi cela sert, états datés et raison ; envoi du dossier « Bientôt »', async () => {
    const { page, texte, document_, el } = await ouvrir({
      ...VIDE, recus: 2, obligatoires: 5, documents: [
        RECU.documents[0],
        demande('CREDIT-5', 'Tableau', { etat: 'A_REMPLACER', raison: 'Le document est illisible.', fichiers: [{ ...FICHIER, id: 4, nom: null }] }),
        demande('PIECE-0', 'Pièce', { etat: 'ACCEPTE', depot: false, fichiers: [{ ...FICHIER, id: 5 }] }),
        demande('DEVIS-0', 'Devis', { etat: 'PLUS_TARD', depot: false }),
        demande('EPARGNE-9', 'Relevé', { etat: 'PLUS_DEMANDE', depot: false, suppression: true, aFournir: 'Ce document n’est plus utile.', utilite: null, fichiers: [{ ...FICHIER, id: 6 }] }),
      ],
    });
    expect(texte('environnement-test')).toBe('Environnement de test : déposez uniquement des documents fictifs.');
    expect(texte('compteur')).toBe('2 sur 5 documents obligatoires reçus');
    expect([...page.querySelectorAll('[data-test="etat"]')].map((e) => e.textContent!.trim())).toEqual(['Reçu le 24 décembre 2026', 'À remplacer', 'Accepté', 'À déposer plus tard', 'N’est plus demandé']);
    expect(document_('IMPOTS-0').textContent).toContain('Vos 2 derniers avis d’imposition');
    expect(document_('IMPOTS-0').textContent).toContain('Pour vérifier vos revenus.');
    expect(texte('raison')).toBe('À remplacer : Le document est illisible.');
    expect(texte('fichier', document_('CREDIT-5'))).toContain('Fichier PDF · 1,5 Mo');
    expect(page.querySelector('#fichier-CREDIT-5')!.getAttribute('aria-label')).toBe('Remplacer : Tableau');
    expect(el('supprimer-fichier', document_('PIECE-0'))).toBeNull();
    expect(el('telecharger', document_('PIECE-0'))).not.toBeNull();
    expect(page.querySelector('#fichier-PIECE-0')).toBeNull();
    expect(el('supprimer-fichier', document_('EPARGNE-9'))).not.toBeNull();
    expect([...document_('EPARGNE-9').querySelectorAll('p')].map((p) => p.textContent)).toEqual(['Ce document n’est plus utile.']);
    expect(page.querySelector('[data-fonctionnalite="envoi-dossier-immo"]')!.getAttribute('data-etat')).toBe('bientot');
    expect(el('complet')).toBeNull();
  });

  it('dépôt : progression, vérification puis « reçu » annoncés ; un seul envoi à la fois ; le focus reste sur le document', async () => {
    const { page, http, el, texte, lacher, envoi, rafraichir, depots, composant } = await ouvrir(VIDE);
    await lacher('IMPOTS-0', pdf());
    const demandee = envoi();
    expect(demandee.request.body.get('document')).toBe('IMPOTS-0');
    expect(demandee.request.body.get('fichier').name).toBe('avis.pdf');
    expect(composant.modifiee()).toBe(true);
    expect(el('annonce')!.getAttribute('role')).toBe('status');
    expect(texte('annonce')).toBe('Envoi de votre fichier en cours…');
    demandee.event({ type: HttpEventType.UploadProgress, loaded: 1, total: 4 });
    await rafraichir();
    expect(el<HTMLProgressElement>('progression')!.value).toBe(25);
    await lacher('DEVIS-0', pdf());
    http.expectNone({ method: 'POST', url: URL_DOCUMENTS });
    demandee.event({ type: HttpEventType.UploadProgress, loaded: 4, total: 4 });
    await rafraichir();
    expect(texte('annonce')).toBe('Vérification de votre fichier…');
    demandee.flush(RECU);
    await rafraichir();
    expect(texte('annonce')).toBe('Votre fichier est reçu.');
    expect(texte('compteur')).toContain('1 sur 2');
    expect(el('progression')).toBeNull();
    expect(composant.modifiee()).toBe(false);
    expect(depots).toHaveBeenCalledOnce();
    expect(document.activeElement).toBe(page.querySelector('#fichier-IMPOTS-0'));
  });

  it('choix au clavier (champ de fichier) ; refus du serveur, 413 et fichier trop lourd : la raison près du document, l’écran reste utilisable', async () => {
    const { page, http, el, texte, lacher, envoi, rafraichir } = await ouvrir(VIDE);
    const champ = page.querySelector<HTMLInputElement>('#fichier-IMPOTS-0')!;
    Object.defineProperty(champ, 'files', { value: [pdf()], configurable: true });
    champ.dispatchEvent(new Event('change'));
    await rafraichir();
    envoi().flush({ message: 'Ce PDF demande un mot de passe.' }, { status: 400, statusText: 'Refus' });
    await rafraichir();
    expect(texte('erreur')).toBe('Ce PDF demande un mot de passe.');
    expect(el('erreur')!.getAttribute('role')).toBe('alert');
    expect(champ.getAttribute('aria-describedby')).toBe('erreur-IMPOTS-0');
    expect(document.activeElement).toBe(champ);
    expect(champ.disabled).toBe(false);

    await lacher('DEVIS-0', pdf());
    envoi().flush(null, { status: 413, statusText: 'Trop lourd' });
    await rafraichir();
    expect(texte('erreur')).toBe('Fichier trop lourd : 10 Mo maximum.');
    await lacher('DEVIS-0', pdf(), pdf());
    expect(texte('erreur')).toBe('Déposez un seul fichier à la fois.');
    await lacher('DEVIS-0');
    await lacher('DEVIS-0', pdf(10 * 1024 * 1024 + 1));
    expect(texte('erreur')).toBe('Fichier trop lourd : 10 Mo maximum.');
    http.expectNone({ method: 'POST', url: URL_DOCUMENTS });
    await lacher('DEVIS-0', pdf(10 * 1024 * 1024));
    envoi().flush(null, { status: 502, statusText: 'Panne' });
    await rafraichir();
    expect(texte('erreur')).toContain('Réessayez dans un instant');
  });

  it('envoi coupé ou sans nouvelle pendant 60 secondes : message, liste relue, nouvel essai possible', async () => {
    const { page, http, texte, lacher, envoi, rafraichir } = await ouvrir(VIDE);
    await lacher('IMPOTS-0', pdf());
    envoi().error(new ProgressEvent('error'));
    http.expectOne({ method: 'GET', url: URL_DOCUMENTS }).flush(VIDE);
    await rafraichir();
    expect(texte('erreur')).toBe('L’envoi a été interrompu. Réessayez.');
    vi.useFakeTimers();
    page.querySelector('label[for="fichier-IMPOTS-0"]')!.dispatchEvent(Object.assign(new Event('drop'), { dataTransfer: { files: [pdf()] } }));
    const lent = envoi();
    vi.advanceTimersByTime(60_000);
    vi.useRealTimers();
    expect(lent.cancelled).toBe(true);
    http.expectOne({ method: 'GET', url: URL_DOCUMENTS }).error(new ProgressEvent('error'));
    await rafraichir();
    expect(texte('erreur')).toBe('L’envoi a été interrompu. Réessayez.');
    expect(page.querySelector<HTMLInputElement>('#fichier-IMPOTS-0')!.disabled).toBe(false);
  });

  it('suppression : confirmée, ou abandonnée avec Échap ; refus affiché', async () => {
    const { page, http, el, texte, clic, rafraichir } = await ouvrir(RECU);
    await clic('supprimer-fichier');
    expect(document.activeElement).toBe(el('garder-fichier'));
    el('confirmer-fichier')!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    await rafraichir();
    expect(el('confirmer-fichier')).toBeNull();
    expect(document.activeElement).toBe(page.querySelector('#supprimer-3'));
    for (const statut of [409, 200]) {
      await clic('supprimer-fichier');
      await clic('supprimer-fichier-oui');
      const demandee = http.expectOne({ method: 'DELETE', url: `${URL_DOCUMENTS}/fichiers/3` });
      if (statut === 409) {
        demandee.flush({ message: 'Ce document est accepté.' }, { status: 409, statusText: 'Refus' });
        await rafraichir();
        expect(texte('erreur')).toBe('Ce document est accepté.');
      } else {
        demandee.flush(VIDE);
        await rafraichir();
      }
    }
    expect(texte('annonce')).toBe('Votre fichier est supprimé.');
    expect(document.activeElement?.id).toBe('titre-IMPOTS-0');
  });

  it('téléchargement : le fichier est enregistré sous son nom, jamais affiché dans la page ; erreur visible', async () => {
    const { http, texte, clic, rafraichir } = await ouvrir(RECU);
    vi.stubGlobal('URL', Object.assign(URL, { createObjectURL: () => 'blob:x', revokeObjectURL: vi.fn() }));
    const noms: string[] = [];
    const clicLien = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
      noms.push(this.download);
    });
    await clic('telecharger');
    http.expectOne(`${URL_DOCUMENTS}/fichiers/3`).flush(new Blob(['x']));
    await rafraichir();
    expect(noms).toEqual(['avis.pdf']);
    clicLien.mockRestore();
    await clic('telecharger');
    http.expectOne(`${URL_DOCUMENTS}/fichiers/3`).error(new ProgressEvent('error'));
    await rafraichir();
    expect(texte('erreur')).toContain('Réessayez dans un instant');
  });

  it('aucun compte ailleurs ; tout reçu ; dépôt impossible : raison du serveur', async () => {
    const { http, el, texte, clic, rafraichir } = await ouvrir(VIDE);
    await clic('aucun-compte');
    const refusee = http.expectOne({ method: 'PUT', url: `${URL_DOCUMENTS}/autres-banques` });
    expect(refusee.request.body).toEqual({ aucun: true });
    refusee.flush({ message: 'À confirmer.' }, { status: 409, statusText: 'Refus' });
    await rafraichir();
    expect(texte('erreur')).toBe('À confirmer.');
    expect(el<HTMLInputElement>('aucun-compte')!.checked).toBe(false);
    await clic('aucun-compte');
    http.expectOne({ method: 'PUT', url: `${URL_DOCUMENTS}/autres-banques` }).flush({ ...VIDE, recus: 1, obligatoires: 1, complet: true, aucunCompteAilleurs: true, messageDepot: 'Le dépôt est indisponible.', environnementTest: false });
    await rafraichir();
    expect(texte('complet')).toBe('Tous vos documents sont reçus.');
    expect(texte('compteur')).toBe('1 sur 1 document obligatoire reçu');
    expect(texte('message-depot')).toBe('Le dépôt est indisponible.');
    expect(el('environnement-test')).toBeNull();
  });

  it('liste illisible : message et nouvel essai', async () => {
    const { http, texte, clic, rafraichir, el } = await ouvrir(null);
    expect(el('chargement-documents')).not.toBeNull();
    http.expectOne(URL_DOCUMENTS).flush({ message: 'Document introuvable' }, { status: 404, statusText: 'Refus' });
    await rafraichir();
    expect(texte('erreur')).toBe('Document introuvable');
    await clic('recharger');
    http.expectOne(URL_DOCUMENTS).flush(VIDE);
    await rafraichir();
    expect(texte('compteur')).toContain('0 sur 2');
  });

  it('survol de la zone de dépôt ; tailles lisibles', async () => {
    const { page, rafraichir } = await ouvrir(VIDE);
    const zone = page.querySelector('label[for="fichier-IMPOTS-0"]')!;
    zone.dispatchEvent(new Event('dragover'));
    await rafraichir();
    expect(zone.classList).toContain('survol');
    zone.dispatchEvent(new Event('dragleave'));
    await rafraichir();
    expect(zone.classList).not.toContain('survol');
    expect([10, 2048, 10 * 1024 * 1024].map(tailleLisible)).toEqual(['1 Ko', '2 Ko', '10 Mo']);
  });

  it('seul un envoi suivi passe par XMLHttpRequest', () => {
    const handle = vi.fn(() => of());
    TestBed.configureTestingModule({ providers: [provideHttpClient(withInterceptors([envoiSuivi])), provideHttpClientTesting(), { provide: HttpXhrBackend, useValue: { handle } }] });
    const service = TestBed.inject(DossierImmoService);
    service.documents(7).subscribe();
    TestBed.inject(HttpTestingController).expectOne(URL_DOCUMENTS);
    expect(handle).not.toHaveBeenCalled();
    service.deposer(7, 'IMPOTS-0', pdf()).subscribe();
    expect(handle).toHaveBeenCalledOnce();
  });
});
