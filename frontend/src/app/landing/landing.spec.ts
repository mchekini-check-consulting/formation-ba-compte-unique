import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Type } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { EtapeIdentite } from '../identification/etape-identite';
import { EtapePiece } from '../identification/etape-piece';
import { EtapeQuestions } from '../identification/etape-questions';
import { EtapeSelfie } from '../identification/etape-selfie';
import { IDENTITE_EXEMPLE } from '../identification/exemple';
import { EtapeCompteOuvert } from '../ouverture/etape-compte-ouvert';
import { EtapeSignature } from '../ouverture/etape-signature';
import { CLE_DOSSIER_EN_SIGNATURE } from '../ouverture/ouverture';
import { tauxFondsEurosAv } from '../supports/supports';
import { Landing } from './landing';

// Étapes 1 à 6 branchées sur les backends : leurs écrans sont testés à part, ici on simule
// seulement leur résultat.
const ETAPES_IDENTIFICATION: Type<unknown>[] = [
  EtapeIdentite,
  EtapePiece,
  EtapeSelfie,
  EtapeQuestions,
  EtapeSignature,
  EtapeCompteOuvert,
];

describe('Landing', () => {
  let fixture: ComponentFixture<Landing>;
  let page: HTMLElement;

  const cliquer = async (selecteur: string) => {
    page.querySelector<HTMLElement>(selecteur)!.click();
    await fixture.whenStable();
  };
  const etapeVisible = () => page.querySelector('.pv.on');
  const etapeIdentification = () =>
    ETAPES_IDENTIFICATION.map((type) => fixture.debugElement.query(By.directive(type))).find(Boolean)
      ?.componentInstance;
  // Passe l'étape affichée : résultat simulé.
  const avancer = async () => {
    const etape = etapeIdentification();
    if (etape) {
      etape.valide.emit(etape instanceof EtapeSelfie ? null : IDENTITE_EXEMPLE);
      await fixture.whenStable();
    } else {
      await cliquer('.pv.on .pbtn:not(.ghost)');
    }
  };

  beforeEach(async () => {
    vi.spyOn(window, 'scrollTo').mockImplementation(() => undefined);
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [Landing],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    fixture = TestBed.createComponent(Landing);
    await fixture.whenStable();
    page = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => vi.restoreAllMocks());

  it('affiche la promesse et les rubriques de la banque', () => {
    expect(page.querySelector('h1')?.textContent).toContain('Tout votre argent');
    for (const rubrique of ['compte', 'epargne', 'credits', 'optimisation', 'simulateurs']) {
      expect(page.querySelector(`#${rubrique}`)).not.toBeNull();
    }
    expect(page.querySelector('.parcours')).toBeNull();
  });

  // D1 (PO, 27/11/2026) : 0,65 % sur les unités de compte de l'assurance vie, lu dans le paramètre unique (plus de 0,60 %).
  it('frais de gestion de l’assurance vie lus dans le paramètre du backend, rien d’écrit en dur', async () => {
    const http = TestBed.inject(HttpTestingController);
    expect(page.textContent).not.toContain('0,60 %');
    expect(page.querySelector('[data-test="frais-uc-av"]')).toBeNull();
    expect(page.querySelector('[data-test="taux-fonds-euros-av"]')).toBeNull();
    http.expectOne('/api/backend/catalogue/parametres-publics').flush({
      fraisUcPct: { PER: 0.5, AV: 0.65 },
      fondsEurosAv: { tauxBrutVisePct: 2.9, dateMiseAJour: '2026-01-01', fraisGestionPct: null },
      mentions: { 'taux-non-garanti': 'Taux non garanti.' },
      fraisEntreePct: { PER: null, AV: 0 },
    });
    fixture.detectChanges();
    await fixture.whenStable();
    expect(page.querySelector('[data-test="frais-uc-av"]')?.textContent).toBe('0,65 %');
    expect(page.textContent).not.toContain('0,65 % par an sur le fonds en euros');
    // CU-24 : taux brut visé lu dans le paramètre ; net retiré tant que les frais du fonds en euros ne sont pas fixés.
    expect(page.querySelector('[data-test="taux-fonds-euros-av"]')?.textContent).toBe('Taux brut visé en 2026 : 2,90 % (mis à jour le 01/01/2026). Taux non garanti.');
    expect(page.textContent).not.toContain('net de frais de gestion');
    // Lot 7 : frais d'entrée lus dans le paramètre (« 0 % », comme le texte d'origine).
    expect(page.querySelector('[data-test="frais-entree-av"]')?.textContent).toBe('0 %');
  });

  it('CU-529 : la page publique affiche le nouveau taux du paramètre (0,70 %)', async () => {
    TestBed.inject(HttpTestingController).expectOne('/api/backend/catalogue/parametres-publics').flush({ fraisUcPct: { PER: 0.5, AV: 0.7 } });
    fixture.detectChanges();
    await fixture.whenStable();
    expect(page.querySelector('[data-test="frais-uc-av"]')?.textContent).toBe('0,70 %');
  });

  it('taux du fonds en euros : année et date tirées du paramètre ; net seulement si les frais sont fixés ; sans date, sans année', () => {
    const p = (dateMiseAJour: string | null, fraisGestionPct: number | null) => ({ fraisUcPct: { PER: 0.5, AV: 0.65 }, fondsEurosAv: { tauxBrutVisePct: 2.9, dateMiseAJour, fraisGestionPct }, mentions: { 'taux-non-garanti': 'Taux non garanti.' } });
    expect(tauxFondsEurosAv(p('2027-01-01', 0.6))).toEqual({
      avant: 'Taux brut visé en 2027 :',
      taux: '2,90 %',
      detail: '(mis à jour le 01/01/2027), soit 2,30 % net de frais de gestion. Taux non garanti.',
      garantie: '',
    });
    expect(tauxFondsEurosAv(p(null, null))).toEqual({ avant: 'Taux brut visé :', taux: '2,90 %', detail: '. Taux non garanti.', garantie: '' });
    expect(tauxFondsEurosAv(null)).toBeNull();
    // Lot 7 : mention « Taux non garanti. » vide (paramètre retiré) : rien n'est ajouté.
    expect(tauxFondsEurosAv({ fondsEurosAv: { tauxBrutVisePct: 2.9, dateMiseAJour: '2026-01-01', fraisGestionPct: null } })?.detail).toBe('(mis à jour le 01/01/2026).');
  });

  // CU-83 : « Me connecter » mène à la page de connexion ; aucun lien vide (« # ») et chaque
  // ancre « #rubrique » vise une section qui existe sur la page.
  it('« Me connecter » mène à /connexion et aucun lien ne pointe dans le vide', async () => {
    const connecter = [...page.querySelectorAll('a')].find((lien) => lien.textContent?.trim() === 'Me connecter');
    expect(connecter?.getAttribute('href')).toBe('/connexion');
    const verifier = () => {
      for (const lien of page.querySelectorAll('a')) {
        const cible = lien.getAttribute('href');
        expect(cible, lien.textContent ?? '').toBeTruthy();
        expect(cible).not.toBe('#');
        // « #parcours » : ouvre le parcours d'ouverture (clic géré par la page).
        if (cible!.startsWith('#') && cible !== '#parcours') {
          expect(page.querySelector(cible!), cible!).not.toBeNull();
        }
      }
    };
    verifier();
  });

  it('pendant le parcours, un lien du menu ramène au site sur la rubrique', async () => {
    await cliquer('.cta');
    expect(page.querySelector('#compte')).toBeNull();
    await cliquer('.barre-site nav a[href="#compte"]');
    expect(page.querySelector('.parcours')).toBeNull();
    expect(page.querySelector('#compte')).not.toBeNull();
  });

  it("ouvre le parcours à l'étape 1 et masque la page", async () => {
    await cliquer('.top .btn.p');
    expect(page.querySelector('#pstep')?.textContent).toContain('Étape 1 sur 6');
    expect(etapeVisible()?.textContent).toContain('Mon identité');
    expect(page.querySelector('.hero')).toBeNull();
  });

  it('avance et recule entre les étapes', async () => {
    await cliquer('.top .btn.p');
    await avancer();
    expect(page.querySelector('#pstep')?.textContent).toContain('Étape 2 sur 6');
    expect(etapeVisible()?.textContent).toContain('Déposez votre pièce');
    await cliquer('.pv.on .pbtn.ghost');
    expect(etapeVisible()?.textContent).toContain('Mon identité');
    expect(page.querySelector<HTMLInputElement>('#id-nomNaissance')?.value).toBe('Dupont');
  });

  it('passe par la pièce, le selfie et les questions avant la signature', async () => {
    await cliquer('.top .btn.p');
    const titres = [];
    for (let etape = 1; etape <= 4; etape++) {
      titres.push(etapeVisible()?.querySelector('h2')?.textContent);
      await avancer();
    }
    expect(titres).toEqual(['Mon identité', 'Déposez votre pièce', 'Vérification de présence', 'Quelques questions']);
    expect(etapeVisible()?.textContent).toContain('Signer ma convention de compte');
  });

  it('arrête la demande annulée par un contrôle et ramène au site', async () => {
    await cliquer('.top .btn.p');
    await avancer();
    const reference = etapeIdentification().dossierId();
    etapeIdentification().annule.emit("Votre demande d'ouverture en ligne est annulée.");
    await fixture.whenStable();
    // CU-9 : le dossier est annulé par contrôle, ce qui bloque une nouvelle ouverture en ligne.
    const annulation = TestBed.inject(HttpTestingController).expectOne(`/api/backend/dossiers/${reference}/annulation`);
    expect(annulation.request.method).toBe('PUT');
    expect(annulation.request.body).toEqual({ motif: 'CONTROLE_AUTOMATIQUE' });
    annulation.flush('', { status: 500, statusText: 'Erreur' });
    expect(etapeVisible()?.querySelector('h2')?.textContent).toBe('Ouverture annulée');
    expect(etapeVisible()?.textContent).toContain("Votre demande d'ouverture en ligne est annulée.");
    expect(etapeIdentification()).toBeUndefined();
    await cliquer('.pv.on .pbtn');
    expect(page.querySelector('.hero')).not.toBeNull();
    await cliquer('.top .btn.p');
    expect(etapeVisible()?.querySelector('h2')?.textContent).toBe('Mon identité');
  });

  it('affiche le statut Annulé et le contrôle en échec quand sanctions ou PEP annulent la demande', async () => {
    await cliquer('.top .btn.p');
    etapeIdentification().annule.emit({
      message: "Votre demande d'ouverture en ligne est annulée.",
      controles: { sanctions: 'NOK', pep: 'OK' },
    });
    await fixture.whenStable();
    expect(etapeVisible()?.querySelector('h2')?.textContent).toBe('Ouverture annulée');
    expect(etapeVisible()?.querySelector('.status')?.textContent).toContain('Annulé');
    const pastilles = [...etapeVisible()!.querySelectorAll('.checklist .pill')];
    expect(pastilles.map((p) => p.textContent)).toEqual(['NOK', 'OK']);
    expect(pastilles[0].classList).toContain('ko');
    expect(pastilles[1].classList).toContain('ok');
  });

  /** CU-573 : reprise acceptée par le serveur à l'étape 1 ; l'écran est à la pièce. */
  const reprendre = async () => {
    await cliquer('.top .btn.p');
    etapeIdentification().reprise.emit({ reference: 'reprise-1', etape: 'IDENTITE' });
    await avancer();
    return fixture.debugElement.query(By.directive(EtapePiece)).componentInstance as EtapePiece;
  };

  it('CU-573 : une reprise passe par la pièce et le selfie, puis l’étape donnée par le serveur', async () => {
    for (const [etape, numero] of [['QUESTIONS', 4], ['SIGNATURE', 5], ['OUVERTURE', 6]] as const) {
      const piece = await reprendre();
      expect([piece.dossierId(), piece.reprise()]).toEqual(['reprise-1', true]);
      piece.valide.emit();
      await fixture.whenStable();
      const selfie = fixture.debugElement.query(By.directive(EtapeSelfie)).componentInstance as EtapeSelfie;
      expect(selfie.reprise()).toBe(true);
      selfie.valide.emit(etape);
      await fixture.whenStable();
      expect(page.querySelector('.pstep')?.textContent).toContain(`Étape ${numero} sur 6`);
      fixture.destroy();
      fixture = TestBed.createComponent(Landing);
      await fixture.whenStable();
      page = fixture.nativeElement as HTMLElement;
    }
  });

  it('CU-573 : pièce refusée pendant une reprise : le dossier existant n’est pas annulé', async () => {
    (await reprendre()).annule.emit('Non aboutie');
    await fixture.whenStable();
    TestBed.inject(HttpTestingController).expectNone((r) => r.url.endsWith('/annulation'));
    expect(etapeVisible()?.querySelector('h2')?.textContent).toBe('Vérification non aboutie');
    expect(etapeVisible()?.querySelector('.status')).toBeNull();
  });

  it('CU-573 : retour à l’identité pendant une reprise : nouvelle demande, saisie conservée', async () => {
    (await reprendre()).retour.emit();
    await fixture.whenStable();
    expect(etapeIdentification().dossierId()).not.toBe('reprise-1');
    expect(etapeIdentification().initiale()).toEqual(IDENTITE_EXEMPLE);
  });

  it("revient à la page en reculant depuis l'étape 1", async () => {
    await cliquer('.top .btn.p');
    await cliquer('.pv.on .pbtn.ghost');
    expect(page.querySelector('.hero')).not.toBeNull();
  });

  it('revient à la page avec le lien de retour', async () => {
    await cliquer('.top .btn.p');
    await cliquer('.pbar a');
    expect(page.querySelector('.hero')).not.toBeNull();
    expect(page.querySelector('.parcours')).toBeNull();
  });

  it('confirme le compte ouvert puis revient à la page', async () => {
    await cliquer('.top .btn.p');
    for (let etape = 1; etape < 6; etape++) {
      await avancer();
    }
    expect(etapeVisible()?.textContent).toContain('Votre convention est signée');
    await avancer();
    expect(page.querySelector('.hero')).not.toBeNull();
  });

  it('envoie la carte Livret A vers sa page (CU-27) et les autres cartes épargne vers le compte courant', async () => {
    const cartes = Array.from(page.querySelectorAll<HTMLAnchorElement>('#epargne .card'));
    expect(cartes.length).toBe(5);
    const [livretA, ...autres] = cartes;
    expect(livretA.getAttribute('href')).toBe('/epargne/livret-a');
    autres.forEach((carte) => expect(carte.getAttribute('href')).toBe('#compte'));
    autres[0].click();
    await fixture.whenStable();
    expect(page.querySelector('.parcours')).toBeNull();
  });

  it('CU-27 : affiche le taux du Livret A en net, depuis les paramètres', () => {
    const carte = page.querySelector('#epargne .card')!.textContent!;
    expect(carte).toContain('1,70 % net / an');
    expect(carte).toContain('22 950 €');
    expect(carte).toContain('Ouverture dès 10 €');
  });

  it("annonce le lien d'activation et le Livret A à la fin du parcours", async () => {
    await cliquer('.top .btn.p');
    for (let etape = 1; etape < 6; etape++) {
      await avancer();
    }
    const fin = etapeVisible()?.textContent ?? '';
    expect(fin).toContain("lien d'activation");
    expect(fin).toContain('Livret A');
    expect(fin).not.toContain('mot de passe provisoire');
  });

  it('ramène le visiteur à sa position de défilement en revenant au site', async () => {
    vi.spyOn(window, 'scrollY', 'get').mockReturnValue(1234);
    await cliquer('#compte .btn.p');
    await avancer();
    await cliquer('.pbar a');
    await cliquer('.dialogue-sortie .quitter');
    expect(page.querySelector('.hero')).not.toBeNull();
    expect(window.scrollTo).toHaveBeenLastCalledWith(0, 1234);
  });

  it('indique que le visiteur garde la décision', () => {
    expect(page.querySelector('#optimisation')?.textContent).toContain('Vous gardez la décision');
    expect(page.querySelector('#optimisation')?.textContent).toContain('Règles validées');
  });

  it('donne accès aux pages légales depuis le bas de page', () => {
    const liens = [...page.querySelectorAll<HTMLAnchorElement>('footer a')].map((a) => [
      a.textContent?.trim(),
      a.getAttribute('href'),
    ]);
    expect(liens).toEqual([
      ['Mentions légales', '/mentions-legales'],
      ['Politique de protection des données', '/protection-des-donnees'],
      ['Accessibilité', '/accessibilite'],
    ]);
  });

  it('CU-573 : une référence gardée avant la correction est effacée sans être utilisée', async () => {
    localStorage.setItem(CLE_DOSSIER_EN_SIGNATURE, 'd-ancien');
    TestBed.createComponent(Landing);
    expect(localStorage.getItem(CLE_DOSSIER_EN_SIGNATURE)).toBeNull();
    await cliquer('.top .btn.p');
    TestBed.inject(HttpTestingController).expectNone('/api/backend/dossiers/d-ancien/signature');
    expect(page.querySelector('#pstep')?.textContent).toContain('Étape 1 sur 6');
  });

  it('CU-573 : reprend un dossier en cours de signature directement à la signature', async () => {
    await cliquer('.top .btn.p');
    etapeIdentification().reprise.emit({ reference: 'dossier-en-signature', etape: 'SIGNATURE' });
    fixture.detectChanges();
    TestBed.inject(HttpTestingController)
      .expectOne('/api/backend/dossiers/dossier-en-signature/signature')
      .flush({ etat: 'ENVOYEE', enveloppeId: 'e', codesFaux: 2, essaisRestants: 1, convention: '', empreinteDocument: '' });
    await fixture.whenStable();
    expect(page.querySelector('#pstep')?.textContent).toContain('Étape 5 sur 6');
  });

  it("repart de l'étape 1 à chaque ouverture", async () => {
    await cliquer('.top .btn.p');
    await avancer();
    await cliquer('.pbar a');
    await cliquer('.dialogue-sortie .quitter');
    await cliquer('.top .btn.p');
    expect(page.querySelector('#pstep')?.textContent).toContain('Étape 1 sur 6');
  });

  describe('Sortie du parcours (PO, 13/12/2026)', () => {
    const dialogue = () => page.querySelector<HTMLElement>('.dialogue-sortie');
    const saisir = async () => {
      (etapeIdentification() as EtapeIdentite).modifiee.emit();
      await fixture.whenStable();
    };

    it('masque « Ouvrir mon compte » pendant le parcours, et le remet après', async () => {
      expect(page.querySelector('.top .btn.p')).not.toBeNull();
      await cliquer('.top .btn.p');
      expect(page.querySelector('.top .btn.p')).toBeNull();
      expect(page.textContent).not.toContain('Me connecter');
      await cliquer('.pbar a');
      expect(page.querySelector('.top .btn.p')).not.toBeNull();
    });

    it('rien de saisi : on quitte sans question', async () => {
      await cliquer('.top .btn.p');
      await cliquer('.pbar a');
      expect(dialogue()).toBeNull();
      expect(page.querySelector('.parcours')).toBeNull();
    });

    it('une information saisie : « Rester » garde le parcours et la saisie, « Quitter » ferme', async () => {
      await cliquer('.top .btn.p');
      await saisir();
      await cliquer('.pbar a');
      expect(dialogue()?.getAttribute('role')).toBe('alertdialog');
      expect(dialogue()?.textContent).toContain('Les informations saisies seront perdues. Voulez-vous quitter ?');
      expect(document.activeElement).toBe(page.querySelector('.dialogue-sortie .rester'));
      await cliquer('.dialogue-sortie .rester');
      expect(dialogue()).toBeNull();
      expect(page.querySelector('#pstep')?.textContent).toContain('Étape 1 sur 6');
      expect(etapeIdentification()).toBeInstanceOf(EtapeIdentite);
      await cliquer('.pbar a');
      await cliquer('.dialogue-sortie .quitter');
      expect(page.querySelector('.parcours')).toBeNull();
    });

    it('le bouton « Retour » de l’étape 1 et les liens du menu demandent aussi confirmation', async () => {
      await cliquer('.top .btn.p');
      await saisir();
      (etapeIdentification() as EtapeIdentite).retour.emit();
      await fixture.whenStable();
      expect(dialogue()).not.toBeNull();
      await cliquer('.dialogue-sortie .rester');
      await cliquer('nav a[href="#epargne"]');
      expect(dialogue()).not.toBeNull();
      await cliquer('.dialogue-sortie .quitter');
      expect(page.querySelector('#epargne')).not.toBeNull();
    });

    it('à partir de l’étape 2, la confirmation est toujours demandée', async () => {
      await cliquer('.top .btn.p');
      await avancer();
      await cliquer('.pbar a');
      expect(dialogue()).not.toBeNull();
    });

    it('aucune confirmation sur l’écran « Ouverture annulée »', async () => {
      await cliquer('.top .btn.p');
      await saisir();
      (etapeIdentification() as EtapeIdentite).annule.emit({ message: 'Annulée', controles: { sanctions: 'NOK', pep: 'OK' } });
      await fixture.whenStable();
      await cliquer('.pv.on .pbtn');
      expect(dialogue()).toBeNull();
      expect(page.querySelector('.parcours')).toBeNull();
    });

    it('Échap vaut « Rester » ; Tab reste entre les deux boutons', async () => {
      await cliquer('.top .btn.p');
      await saisir();
      await cliquer('.pbar a');
      const [rester, quitter] = [...page.querySelectorAll<HTMLButtonElement>('.dialogue-sortie button')];
      const tab = (shiftKey: boolean) =>
        dialogue()!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Tab', shiftKey, bubbles: true, cancelable: true }));
      quitter.focus();
      tab(false);
      expect(document.activeElement).toBe(rester);
      tab(true);
      expect(document.activeElement).toBe(quitter);
      dialogue()!.dispatchEvent(new KeyboardEvent('keydown', { key: 'a', bubbles: true }));
      expect(dialogue()).not.toBeNull();
      dialogue()!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }));
      await fixture.whenStable();
      expect(dialogue()).toBeNull();
      expect(page.querySelector('.parcours')).not.toBeNull();
    });

    it('la flèche « précédent » du navigateur demande confirmation', async () => {
      const ajout = vi.spyOn(history, 'pushState');
      const retour = vi.spyOn(history, 'back').mockImplementation(() => undefined);
      await cliquer('.top .btn.p');
      expect(ajout).toHaveBeenCalledTimes(1);
      await saisir();
      window.dispatchEvent(new PopStateEvent('popstate'));
      await fixture.whenStable();
      expect(dialogue()).not.toBeNull();
      expect(ajout).toHaveBeenCalledTimes(2);
      await cliquer('.dialogue-sortie .quitter');
      expect(page.querySelector('.parcours')).toBeNull();
      expect(retour).toHaveBeenCalledTimes(1);
      // Le retour déclenché par la fermeture est ignoré.
      window.dispatchEvent(new PopStateEvent('popstate'));
      await fixture.whenStable();
      expect(dialogue()).toBeNull();
    });

    it('flèche « précédent » sans rien de saisi : le parcours se ferme sans question', async () => {
      await cliquer('.top .btn.p');
      window.dispatchEvent(new PopStateEvent('popstate'));
      await fixture.whenStable();
      expect(dialogue()).toBeNull();
      expect(page.querySelector('.parcours')).toBeNull();
    });

    it('fermeture ou rechargement de l’onglet : avertissement du navigateur seulement s’il y a de quoi perdre', async () => {
      const quitterLaPage = () => {
        const evenement = new Event('beforeunload', { cancelable: true });
        window.dispatchEvent(evenement);
        return evenement.defaultPrevented;
      };
      expect(quitterLaPage()).toBe(false);
      await cliquer('.top .btn.p');
      expect(quitterLaPage()).toBe(false);
      await saisir();
      expect(quitterLaPage()).toBe(true);
    });
  });

  it('aucun lien « Outils de recette » quand « Outils de test » est désactivé (preprod, prod)', async () => {
    TestBed.inject(HttpTestingController).match('/api/backend/fonctionnalites').forEach((r) => r.flush({ 'outils-test': false }));
    fixture.detectChanges();
    await fixture.whenStable();
    expect(page.querySelector('[data-test="outils-recette"]')).toBeNull();
  });

  it('lien discret « Outils de recette » seulement si « Outils de test » est activé (jamais en preprod ni en prod)', async () => {
    expect(page.querySelector('[data-test="outils-recette"]')).toBeNull();
    TestBed.inject(HttpTestingController).match('/api/backend/fonctionnalites').forEach((r) => r.flush({ 'outils-test': true }));
    fixture.detectChanges();
    await fixture.whenStable();
    expect(page.querySelector('[data-test="outils-recette"]')?.getAttribute('href')).toBe('/test');
  });

  it('CU-599 : arrivée depuis « Ouvrir mon compte » : première étape ouverte tout de suite, une seule fois', async () => {
    const arriver = async () => {
      const accueil = TestBed.createComponent(Landing);
      await accueil.whenStable();
      return accueil.nativeElement as HTMLElement;
    };
    history.replaceState({ navigationId: 3, ouvrirCompte: true }, '', location.href);
    const accueil = await arriver();
    expect(accueil.querySelector('.pv.on')).not.toBeNull();
    expect(accueil.querySelector('app-etape-identite')).not.toBeNull();
    expect(accueil.querySelector('#compte')).toBeNull();
    expect(history.state).toEqual({ navigationId: 3 });
    expect((await arriver()).querySelector('.pv.on')).toBeNull();
  });

  it('CU-589 : carte « Simulateur de prêt immobilier » : « Bientôt » sans lien, puis vers le simulateur s’il est livré', async () => {
    const bouton = () => page.querySelector<HTMLElement>('.sim [data-fonctionnalite="simulateur-credit-immo"]')!;
    const decouvrir = () => page.querySelector<HTMLElement>('.card [data-fonctionnalite="simulateur-credit-immo"]')!;
    // CU-599 : la carte « Crédit immobilier » mène à « Découvrir le prêt immobilier ».
    expect([decouvrir().tagName, decouvrir().getAttribute('data-etat')]).toEqual(['BUTTON', 'bientot']);
    expect([bouton().tagName, bouton().getAttribute('data-etat')]).toEqual(['BUTTON', 'bientot']);
    TestBed.inject(HttpTestingController).match('/api/backend/fonctionnalites').forEach((r) => r.flush({ 'simulateur-credit-immo': true }));
    fixture.detectChanges();
    await fixture.whenStable();
    expect(bouton().getAttribute('href')).toBe('/simulateur-credit-immobilier');
    expect(decouvrir().getAttribute('href')).toBe('/decouvrir-pret-immobilier');
  });

  it('CU-548 : carte « Simulateur assurance-vie » vers le simulateur sans connexion, seulement s’il est livré', async () => {
    expect(page.querySelector('[data-test="simulateur-av"]')).toBeNull();
    TestBed.inject(HttpTestingController).match('/api/backend/fonctionnalites').forEach((r) => r.flush({ 'simulateur-av': true }));
    fixture.detectChanges();
    await fixture.whenStable();
    expect(page.querySelector('[data-test="simulateur-av"]')?.getAttribute('href')).toBe('/simulateur-assurance-vie');
  });

  it('CU-555 : carte « Simulateur PER » vers le simulateur sans connexion, seulement s’il est livré', async () => {
    expect(page.querySelector('[data-test="simulateur-per"]')).toBeNull();
    TestBed.inject(HttpTestingController).match('/api/backend/fonctionnalites').forEach((r) => r.flush({ 'simulateur-per': true }));
    fixture.detectChanges();
    await fixture.whenStable();
    expect(page.querySelector('[data-test="simulateur-per"]')?.getAttribute('href')).toBe('/simulateur-per');
  });
});
