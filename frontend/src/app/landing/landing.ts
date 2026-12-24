import { ViewportScroller } from '@angular/common';
import { Component, ElementRef, Injector, afterNextRender, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { map } from 'rxjs';
import { BoutonFonctionnalite } from '../fonctionnalites/bouton-fonctionnalite';
import { FonctionnalitesService } from '../fonctionnalites/fonctionnalites';
import { Controles, DossierService, EtapeApresReprise, RepriseOuverture } from '../identification/dossier';
import { AnnulationControles, EtapeIdentite } from '../identification/etape-identite';
import { EtapePiece } from '../identification/etape-piece';
import { EtapeQuestions } from '../identification/etape-questions';
import { EtapeSelfie } from '../identification/etape-selfie';
import { Identite } from '../identification/regles';
import { DETAIL_TAUX_LIVRET_A, LIVRET_A, TAUX_LIVRET_A, euros, pourcentage } from '../livret-a/parametres';
import { EtapeCompteOuvert } from '../ouverture/etape-compte-ouvert';
import { EtapeSignature } from '../ouverture/etape-signature';
import { oublierDossierEnSignature } from '../ouverture/ouverture';
import { SupportsService, TauxAffiche, tauxFondsEurosAv, tauxFondsEurosPer } from '../supports/supports';

const DERNIERE_ETAPE = 6;
const ETAPE_SIGNATURE = 5;
const ETAPES_APRES_REPRISE: Record<EtapeApresReprise, number> = { QUESTIONS: 4, SIGNATURE: ETAPE_SIGNATURE, OUVERTURE: DERNIERE_ETAPE };

// Landing page Hi-Tech Bank et parcours d'ouverture de compte. Les étapes 1 à 4
// (« M'identifier », CUB-8 à CUB-12) sont branchées sur le backend bouchons-identite ;
// l'étape 5 signe la convention (CU-12, bouchon Docusign CU-89) et l'étape 6 confirme le
// compte ouvert (CU-13).
// Les styles sont dans src/landing.scss et src/identification.scss : ils dépassent le
// budget de taille d'un composant.
@Component({
  selector: 'app-landing',
  host: { '(window:popstate)': 'retourNavigateur()', '(window:beforeunload)': 'avantDeQuitterLaPage($event)' },
  imports: [BoutonFonctionnalite, RouterLink, EtapeIdentite, EtapePiece, EtapeSelfie, EtapeQuestions, EtapeSignature, EtapeCompteOuvert],
  templateUrl: './landing.html',
})
export class Landing {
  private readonly injector = inject(Injector);
  private readonly defilement = inject(ViewportScroller);
  private readonly dossiers = inject(DossierService);
  private readonly hote = inject<ElementRef<HTMLElement>>(ElementRef);
  /** CU-27 critère 5 : fiche Livret A alimentée par les paramètres uniques du Livret A. */
  protected readonly livretA = {
    taux: TAUX_LIVRET_A,
    detailTaux: DETAIL_TAUX_LIVRET_A,
    plafond: euros(LIVRET_A.plafond),
    minimum: euros(LIVRET_A.versementMinimum),
  };
  /** D1 (PO, 27/11/2026) : frais des unités de compte de l'assurance vie lus dans le paramètre unique du backend. */
  protected readonly fraisUcAv = signal<string | null>(null);
  /** Lot 7 : frais d'entrée de l'assurance vie, paramètre (CATALOGUE_FRAIS_ENTREE_AV) ; vide : non affichés. */
  protected readonly fraisEntreeAv = signal<string | null>(null);
  /** CU-24 : taux brut visé du fonds en euros (et sa date, son net s'ils sont renseignés), paramètres du backend. */
  protected readonly fondsEurosAv = signal<TauxAffiche | null>(null);
  /** PO 28/11 : taux du fonds en euros du PER (paramètres), même affichage que l'assurance vie. */
  protected readonly fondsEurosPer = signal<TauxAffiche | null>(null);
  /** Lien discret vers /test, seulement si « Outils de test » est activé (local, dev et qualif). */
  protected readonly outilsTest = toSignal(inject(FonctionnalitesService).etats().pipe(map((e) => !!e['outils-test'])), { initialValue: false });
  /** CU-548 : carte « Simulateur assurance-vie » vers le simulateur quand il est livré ; sinon, le parcours d'ouverture. */
  protected readonly simulateurAv = toSignal(inject(FonctionnalitesService).etats().pipe(map((e) => !!e['simulateur-av'])), { initialValue: false });
  /** CU-555 : carte « Simulateur PER » vers le simulateur quand il est livré ; sinon, le parcours d'ouverture. */
  protected readonly simulateurPer = toSignal(inject(FonctionnalitesService).etats().pipe(map((e) => !!e['simulateur-per'])), { initialValue: false });
  protected readonly parcoursOuvert = signal(false);
  protected readonly etape = signal(1);
  protected readonly totalEtapes = DERNIERE_ETAPE;
  /** Identifiant de la demande, transmis aux bouchons de vérification. */
  protected dossierId = '';
  protected readonly identite = signal<Identite | null>(null);
  /** CU-573 : reprise d'un dossier existant, qui ne change pas avant la pièce et le selfie ; dossierId est celui de la reprise. */
  protected readonly repriseEnCours = signal(false);
  /** Message d'annulation : la demande en ligne ne peut plus continuer. */
  protected readonly annulation = signal<string | null>(null);
  /** Résultat des contrôles sanctions et PEP, quand ce sont eux qui ont annulé la demande. */
  protected readonly controlesAnnulation = signal<Controles | null>(null);
  /** CU-573 : seule la reprise est refusée ; le dossier existant n'a pas changé. */
  protected readonly dossierInchange = signal(false);
  /** La cliente a saisi une information à l'étape 1 (PO, 13/12/2026 : confirmation avant de quitter). */
  readonly saisieCommencee = signal(false);
  /** Sortie en attente de la réponse de la cliente (« Rester » ou « Quitter »). */
  protected readonly sortieDemandee = signal<(() => void) | null>(null);
  /**
   * Des informations seraient perdues : une saisie a commencé (ou l'étape 1 est passée), et le parcours n'est ni annulé
   * ni terminé (compte ouvert).
   */
  protected readonly confirmationNecessaire = computed(
    () =>
      this.parcoursOuvert() &&
      !this.annulation() &&
      this.etape() < DERNIERE_ETAPE &&
      (this.saisieCommencee() || this.etape() > 1),
  );
  /** Entrée ajoutée à l'historique du navigateur à l'ouverture du parcours : la flèche « précédent » y revient. */
  private entreeHistorique = false;
  // Position de défilement de la landing au moment d'ouvrir le parcours (CUB-7 : le retour
  // au site ramène le visiteur là où il était).
  private positionDefilement = 0;

  constructor() {
    oublierDossierEnSignature();
    // Liens vers une rubrique (#epargne...) : la rubrique s'arrête sous la barre du haut au lieu d'être cachée dessous.
    this.defilement.setOffset(() => [0, document.querySelector<HTMLElement>('.barre-site')?.offsetHeight ?? 0]);
    // Sans réponse du backend, la mention des frais n'est pas affichée (jamais de valeur écrite en dur).
    inject(SupportsService).parametresPublics().subscribe({
      next: (p) => {
        this.fraisUcAv.set(p.fraisUcPct.AV == null ? null : pourcentage(p.fraisUcPct.AV));
        this.fondsEurosAv.set(tauxFondsEurosAv(p));
        this.fondsEurosPer.set(tauxFondsEurosPer(p));
        const entree = p.fraisEntreePct?.AV;
        // « 0 % », comme le texte d'origine de la carte (pas « 0,00 % »).
        this.fraisEntreeAv.set(entree == null ? null : `${entree.toLocaleString('fr-FR', { maximumFractionDigits: 2 })} %`);
      },
      error: () => undefined,
    });
    // CU-599 : « Ouvrir mon compte » de « Découvrir le prêt immobilier » ouvre directement la première étape. La consigne
    // est retirée de l'historique : revenir plus tard sur l'accueil, ou le recharger, ne rouvre pas le parcours.
    if (history.state?.ouvrirCompte) {
      const { ouvrirCompte: _, ...etat } = history.state;
      history.replaceState(etat, '', location.href);
      window.scrollTo(0, 0);
      this.ouvrirParcours();
    }
  }

  protected ouvrirParcours(event?: Event): void {
    event?.preventDefault();
    this.positionDefilement = window.scrollY;
    this.identite.set(null);
    this.annulation.set(null);
    this.controlesAnnulation.set(null);
    this.saisieCommencee.set(false);
    this.parcoursOuvert.set(true);
    if (!this.entreeHistorique) {
      history.pushState(history.state, '', location.href);
      this.entreeHistorique = true;
    }
    this.nouvelleDemande();
    this.allerA(1);
  }

  /**
   * CU-83 : pendant le parcours, les rubriques du site ne sont pas affichées. Un lien du menu
   * (« #compte »...) ramène donc au site, puis à la rubrique, au lieu de ne rien faire.
   */
  protected allerALaRubrique(event: MouseEvent): void {
    const lien = (event.target as Element | null)?.closest?.('a[href^="#"]');
    if (!lien || !this.parcoursOuvert()) {
      return;
    }
    event.preventDefault();
    const rubrique = lien.getAttribute('href')!.slice(1);
    this.demanderSortie(() => {
      this.quitterLeParcours();
      afterNextRender(() => this.defilement.scrollToAnchor(rubrique), { injector: this.injector });
    });
  }

  protected fermerParcours(event?: Event): void {
    event?.preventDefault();
    this.demanderSortie(() => {
      this.quitterLeParcours();
      const position = this.positionDefilement;
      // La landing doit être réaffichée avant de pouvoir y redéfiler.
      afterNextRender(() => window.scrollTo(0, position), { injector: this.injector });
    });
  }

  /**
   * PO, 13/12/2026 : la saisie n'est jamais effacée sans l'accord de la cliente. S'il y a de quoi perdre, la sortie
   * attend sa réponse ; sinon elle a lieu tout de suite.
   */
  private demanderSortie(sortie: () => void): void {
    if (!this.confirmationNecessaire()) {
      sortie();
      return;
    }
    this.sortieDemandee.set(sortie);
    afterNextRender(() => this.hote.nativeElement.querySelector<HTMLButtonElement>('.dialogue-sortie .rester')?.focus(), {
      injector: this.injector,
    });
  }

  protected rester(): void {
    this.sortieDemandee.set(null);
  }

  protected quitter(): void {
    const sortie = this.sortieDemandee();
    this.sortieDemandee.set(null);
    sortie?.();
  }

  /** Fenêtre de confirmation : Échap = « Rester » ; Tab reste entre les deux boutons (RGAA). */
  protected clavierDialogue(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
      event.preventDefault();
      this.rester();
      return;
    }
    if (event.key !== 'Tab') {
      return;
    }
    const boutons = [...this.hote.nativeElement.querySelectorAll<HTMLButtonElement>('.dialogue-sortie button')];
    const premier = boutons[0];
    const dernier = boutons.at(-1);
    if (event.shiftKey && document.activeElement === premier) {
      event.preventDefault();
      dernier?.focus();
    } else if (!event.shiftKey && document.activeElement === dernier) {
      event.preventDefault();
      premier?.focus();
    }
  }

  /** Flèche « précédent » du navigateur pendant le parcours : même confirmation qu'un lien. */
  protected retourNavigateur(): void {
    if (!this.entreeHistorique) {
      return;
    }
    this.entreeHistorique = false;
    if (!this.parcoursOuvert()) {
      return;
    }
    if (this.confirmationNecessaire()) {
      // La cliente reste sur le parcours tant qu'elle n'a pas répondu : l'entrée d'historique est remise.
      history.pushState(history.state, '', location.href);
      this.entreeHistorique = true;
    }
    this.demanderSortie(() => this.quitterLeParcours());
  }

  /** Fermeture ou rechargement de l'onglet : le navigateur affiche son propre avertissement (texte non modifiable). */
  protected avantDeQuitterLaPage(event: BeforeUnloadEvent): void {
    if (this.confirmationNecessaire()) {
      event.preventDefault();
      event.returnValue = '';
    }
  }

  private quitterLeParcours(): void {
    this.parcoursOuvert.set(false);
    this.saisieCommencee.set(false);
    if (this.entreeHistorique) {
      // Retire l'entrée ajoutée à l'ouverture ; le retour qu'elle déclenche est ignoré (retourNavigateur).
      this.entreeHistorique = false;
      history.back();
    }
  }

  protected identiteValidee(identite: Identite): void {
    this.identite.set(identite);
    this.suivant();
  }

  protected identiteAnnulee({ message, controles, dossierInchange }: AnnulationControles): void {
    this.annuler(message, controles, dossierInchange);
  }

  private nouvelleDemande(): void {
    this.dossierId = crypto.randomUUID();
    this.repriseEnCours.set(false);
  }

  protected annuler(message: string, controles: Controles | null = null, dossierInchange = false): void {
    this.annulation.set(message);
    this.dossierInchange.set(dossierInchange);
    this.controlesAnnulation.set(controles);
    window.scrollTo(0, 0);
  }

  /**
   * CU-9 : une pièce, un selfie ou une réponse refusés annulent la demande « par contrôle » ; le
   * dossier est marqué pour qu'une nouvelle ouverture en ligne ne soit pas possible. Le message
   * s'affiche même si l'enregistrement échoue. CU-573 : pendant une reprise, le serveur n'annule que la reprise.
   */
  protected annulerParControle(message: string): void {
    if (this.repriseEnCours()) {
      this.annuler(message, null, true);
      return;
    }
    this.dossiers.annuler(this.dossierId, 'CONTROLE_AUTOMATIQUE').subscribe({ error: () => undefined });
    this.annuler(message);
  }

  /**
   * CU-9 critère 4 : reprise du dossier en cours de la même personne. CU-573 : même pièce, même identité et code déjà
   * demandé, le parcours revient à la signature (les codes faux restent comptés) ; sinon pièce puis selfie, et la suite
   * est donnée par le serveur.
   */
  protected reprendreLeDossier(reprise: RepriseOuverture): void {
    this.dossierId = reprise.reference;
    this.repriseEnCours.set(reprise.etape === 'IDENTITE');
    if (reprise.etape === 'SIGNATURE') {
      this.allerA(ETAPE_SIGNATURE);
    }
  }

  /** etape : suite d'une reprise ; le dossier porte désormais la référence de la reprise. */
  protected selfieValide(etape: EtapeApresReprise | null): void {
    this.repriseEnCours.set(false);
    if (etape) {
      this.allerA(ETAPES_APRES_REPRISE[etape]);
    } else {
      this.suivant();
    }
  }

  protected suivant(): void {
    if (this.etape() < DERNIERE_ETAPE) {
      this.allerA(this.etape() + 1);
    } else {
      this.fermerParcours();
    }
  }

  protected precedent(): void {
    if (this.etape() > 1) {
      if (this.etape() === 2 && this.repriseEnCours()) {
        // CU-573 : une saisie corrigée est une nouvelle demande, donc une nouvelle reprise.
        this.nouvelleDemande();
      }
      this.allerA(this.etape() - 1);
    } else {
      this.fermerParcours();
    }
  }

  private allerA(etape: number): void {
    this.etape.set(etape);
    window.scrollTo(0, 0);
  }
}
