import { HttpErrorResponse } from '@angular/common/http';
import { DestroyRef, Directive, ElementRef, Injector, Signal, afterNextRender, computed, effect, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';
import { Observable, Subscription } from 'rxjs';
import { euros } from '../livret-a/parametres';
import { idErreur } from '../pedagogie/erreur-champ';
import { GestionAv, ProfilGestion } from '../simulateur-av/simulateur-av';
import { lireMontant } from '../souscription/souscription';
import { Comparaison } from './comparaison-offres';

const CHARGEMENT_IMPOSSIBLE = 'Le simulateur n’a pas pu être chargé. Réessayez.';
const CALCUL_IMPOSSIBLE = 'La simulation n’a pas pu être calculée. Réessayez dans un instant.';

export type Mode = ProfilGestion | 'LIBRE';
export const PROFILS: Record<ProfilGestion, string> = { PRUDENT: 'prudent', EQUILIBRE: 'équilibré', DYNAMIQUE: 'dynamique' };

/** « 2,90 % », « 0 % ». */
export function taux(valeur: number): string {
  return `${Number.isInteger(valeur) ? valeur : valeur.toFixed(2).replace('.', ',')}\u00a0%`;
}

export const texte = (n: number): string => String(n).replace('.', ',');
const valeur = (event: Event): string => (event.target as HTMLInputElement).value;

/** Champs « Rendements et frais », repris tels quels dans la demande envoyée au serveur. */
export type CleTaux = 'rendementFondsEurosPct' | 'rendementUcPct' | 'fraisFondsEurosPct' | 'fraisUcPct' | 'fraisVersementPct';

interface Hypotheses {
  rendementFondsEurosPct: number;
  dateTauxFondsEuros: string | null;
  fraisFondsEurosPct: number;
  fraisVersementPct: number;
  profils: GestionAv[];
  gestionLibre: GestionAv;
  limites: { rendementMaxPct: number; fraisMaxPct: number; fraisVersementMaxPct: number };
}

// CU-708 : socle commun des simulateurs d'assurance vie et PER. Calcul seulement sur « Simuler » ou Entrée ; toute valeur
// changée ensuite retire le résultat, et une réponse lente à une ancienne demande est ignorée. Les messages d'erreur
// n'apparaissent qu'après une saisie dans le champ ou un clic sur « Simuler ».
@Directive()
export abstract class PageSimulateur<H extends Hypotheses, D, R> {
  protected abstract readonly service: { hypotheses(): Observable<H>; simuler(demande: D): Observable<Comparaison<R>> };
  /** Message de chaque champ manquant ou hors limites (le serveur contrôle aussi). */
  protected abstract readonly erreurs: Signal<Record<string, string>>;
  /** Demande à envoyer ; null tant qu'un champ est à corriger. */
  protected abstract readonly demande: Signal<D | null>;

  private readonly router = inject(Router);
  private readonly hote = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly destruction = inject(DestroyRef);

  /** Affiché dans l'espace (cliente connectée) : gabarit de l'espace ; sinon socle .espace et en-tête public. */
  protected readonly dansEspace = inject(ActivatedRoute).snapshot.data['dansEspace'] === true;
  protected readonly profils = PROFILS;
  protected readonly euros = euros;
  protected readonly taux = taux;
  protected readonly texte = texte;
  protected readonly valeur = valeur;

  protected readonly chargement = signal(true);
  protected readonly erreurPage = signal('');
  protected readonly hypotheses = signal<H | null>(null);
  protected readonly comparaison = signal<Comparaison<R> | null>(null);
  /** Détail affiché : celui du résultat « Avec vos valeurs ». */
  protected readonly resultat = computed(() => this.comparaison()?.avecVosValeurs ?? null);
  protected readonly calcul = signal(false);
  protected readonly changee = signal(false);
  protected readonly etat = computed(() => {
    if (this.calcul()) {
      return 'Calcul en cours…';
    }
    if (this.changee()) {
      return 'Vous avez changé une valeur. Relancez la simulation.';
    }
    return this.comparaison() ? '' : 'Remplissez le formulaire, puis cliquez sur « Simuler ».';
  });
  private readonly erreursServeur = signal<Record<string, string>>({});
  private readonly touches = signal<ReadonlySet<string>>(new Set());
  private readonly soumis = signal(false);
  private demandee: D | null = null;
  private enCours?: Subscription;

  protected readonly mode = signal<Mode>('EQUILIBRE');
  protected readonly partLibre = signal(50);
  protected readonly tauxSaisis = {
    rendementFondsEurosPct: signal(''), rendementUcPct: signal(''), fraisFondsEurosPct: signal(''), fraisUcPct: signal(''), fraisVersementPct: signal(''),
  };
  /** Taux saisis par la personne : gardés au changement de profil, même égaux aux nôtres. */
  private readonly modifies = new Set<CleTaux>();

  /** Valeurs par défaut du mode choisi (profil de gestion pilotée, ou gestion libre). */
  protected readonly gestion = computed<GestionAv | null>(() => {
    const h = this.hypotheses();
    const mode = this.mode();
    return !h ? null : mode === 'LIBRE' ? h.gestionLibre : (h.profils.find((p) => p.profil === mode) ?? null);
  });
  protected readonly libelleGestion = computed(() =>
    this.mode() === 'LIBRE' ? 'gestion libre' : `gestion pilotée, profil ${PROFILS[this.mode() as ProfilGestion]}`);

  protected readonly champsTaux = computed<{ cle: CleTaux; test: string; libelle: string; aide: string; max: number }[]>(() => {
    const l = this.hypotheses()?.limites;
    if (!l) {
      return [];
    }
    const gestion = this.mode() === 'LIBRE' ? 'gestion libre' : 'gestion pilotée';
    return [
      { cle: 'rendementFondsEurosPct', test: 'rendement-euros', libelle: 'Rendement annuel du fonds en euros, brut de frais de gestion (%)', aide: '', max: l.rendementMaxPct },
      { cle: 'rendementUcPct', test: 'rendement-uc', libelle: `Rendement annuel des unités de compte, ${this.libelleGestion()} (%)`, aide: '', max: l.rendementMaxPct },
      { cle: 'fraisFondsEurosPct', test: 'frais-euros', libelle: 'Frais de gestion annuels du fonds en euros (%)', aide: '', max: l.fraisMaxPct },
      { cle: 'fraisUcPct', test: 'frais-uc', libelle: `Frais de gestion annuels des unités de compte, ${gestion} (%)`, aide: '', max: l.fraisMaxPct },
      { cle: 'fraisVersementPct', test: 'frais-versement', libelle: 'Frais sur versement (%)', aide: 'Retirés de chaque versement avant son investissement. ', max: l.fraisVersementMaxPct },
    ];
  });

  /** « (taux de l’année) » : seulement si le rendement du fonds en euros est celui par défaut. */
  protected readonly tauxDeLAnnee = computed(() => {
    const h = this.hypotheses();
    return !!h?.dateTauxFondsEuros && lireMontant(this.tauxSaisis.rendementFondsEurosPct()) === h.rendementFondsEurosPct;
  });
  protected readonly avecFraisVersement = computed(() => lireMontant(this.tauxSaisis.fraisVersementPct()) > 0);

  constructor() {
    effect(() => {
      const d = this.demande();
      if (d !== null && d === this.demandee) {
        return;
      }
      if (this.demandee !== null) {
        this.enCours?.unsubscribe();
        this.demandee = null;
        this.changee.set(true);
        this.calcul.set(false);
        this.comparaison.set(null);
        this.erreursServeur.set({});
        this.erreurPage.set('');
      }
    });
  }

  protected charger(): void {
    this.chargement.set(true);
    this.erreurPage.set('');
    this.service.hypotheses().subscribe({
      next: (h) => {
        this.hypotheses.set(h);
        this.valeursParDefaut();
        this.chargee(h);
        this.chargement.set(false);
      },
      error: (refus: HttpErrorResponse) => {
        this.erreurPage.set(refus.error?.message ?? CHARGEMENT_IMPOSSIBLE);
        this.chargement.set(false);
      },
    });
  }

  protected chargee(_hypotheses: H): void {
    // Rien de plus à préremplir par défaut.
  }

  /** « Revenir aux valeurs par défaut » : les 5 taux et frais en vigueur, qui suivent de nouveau le profil. */
  protected valeursParDefaut(): void {
    this.modifies.clear();
    this.preremplir();
  }

  /** Changer de mode : les taux non saisis reprennent ceux du mode choisi. */
  protected choisirMode(mode: Mode): void {
    this.mode.set(mode);
    this.preremplir();
  }

  protected saisirTaux(cle: CleTaux, event: Event): void {
    this.modifies.add(cle);
    this.tauxSaisis[cle].set(valeur(event));
  }

  private preremplir(): void {
    const h = this.hypotheses();
    const g = this.gestion();
    if (!h || !g) {
      return;
    }
    const defauts: Record<CleTaux, number> = {
      rendementFondsEurosPct: h.rendementFondsEurosPct, rendementUcPct: g.rendementUcPct,
      fraisFondsEurosPct: h.fraisFondsEurosPct, fraisUcPct: g.fraisUcPct, fraisVersementPct: h.fraisVersementPct,
    };
    for (const cle of Object.keys(defauts) as CleTaux[]) {
      if (!this.modifies.has(cle)) {
        this.tauxSaisis[cle].set(texte(defauts[cle]));
      }
    }
  }

  protected erreursTaux(): Record<string, string> {
    const e: Record<string, string> = {};
    for (const { cle, max } of this.champsTaux()) {
      const v = lireMontant(this.tauxSaisis[cle]());
      if (!(v >= 0 && v <= max)) {
        e[cle] = `${cle.startsWith('frais') ? 'Les frais doivent être compris' : 'Le rendement doit être compris'} entre 0 et ${taux(max)}.`;
      }
    }
    return e;
  }

  protected lireTaux(): Record<CleTaux, number> {
    const t = this.tauxSaisis;
    return {
      rendementFondsEurosPct: lireMontant(t.rendementFondsEurosPct()), rendementUcPct: lireMontant(t.rendementUcPct()),
      fraisFondsEurosPct: lireMontant(t.fraisFondsEurosPct()), fraisUcPct: lireMontant(t.fraisUcPct()), fraisVersementPct: lireMontant(t.fraisVersementPct()),
    };
  }

  /** Champ quitté après une saisie (événement change du formulaire) : son message peut s'afficher. */
  protected toucher(event: Event): void {
    const champ = (event.target as HTMLElement).id;
    this.touches.update((t) => new Set(t).add(champ));
  }

  /** Message à afficher sous un champ : contrôle de l'écran, sinon refus du serveur. */
  protected erreur(champ: string): string {
    const visible = this.soumis() || this.touches().has(champ);
    return (visible && this.erreurs()[champ]) || this.erreursServeur()[champ] || '';
  }

  /** aria-describedby : aide du champ (id « aide-<champ> »), précédée du message d'erreur s'il y en a un. */
  protected decrit(champ: string): string {
    return `${this.erreur(champ) ? `${idErreur(champ)} ` : ''}aide-${champ}`;
  }

  /** « Simuler » ou touche Entrée. */
  protected simulerMaintenant(event: Event): void {
    event.preventDefault();
    this.soumis.set(true);
    const d = this.demande();
    if (d === null) {
      this.montrer('[aria-invalid="true"]', 'center');
      return;
    }
    this.enCours?.unsubscribe();
    this.demandee = d;
    this.changee.set(false);
    this.comparaison.set(null);
    this.erreursServeur.set({});
    this.erreurPage.set('');
    this.calcul.set(true);
    this.enCours = this.service.simuler(d).pipe(takeUntilDestroyed(this.destruction)).subscribe({
      next: (c) => {
        if (this.demande() === d) {
          this.calcul.set(false);
          this.comparaison.set(c);
          this.montrer('[data-test="titre-resultat"]', 'start');
        }
      },
      error: (refus: HttpErrorResponse) => {
        if (this.demande() === d) {
          this.calcul.set(false);
          this.refuser(refus);
        }
      },
    });
  }

  private refuser(refus: HttpErrorResponse): void {
    const champs = refus.error?.champs ?? {};
    this.erreursServeur.set(champs);
    if (Object.keys(champs).length) {
      this.montrer('[aria-invalid="true"]', 'center');
    } else {
      this.erreurPage.set(refus.error?.message ?? CALCUL_IMPOSSIBLE);
      this.montrer('[data-test="erreur-page"]', 'center');
    }
  }

  /** Focus, donc annonce, et défilement une fois l'écran à jour : visible sans chercher, sur téléphone aussi. */
  private montrer(selecteur: string, position: ScrollLogicalPosition): void {
    afterNextRender({
      read: () => {
        const element = this.hote.nativeElement.querySelector<HTMLElement>(selecteur);
        element?.focus({ preventScroll: true });
        element?.scrollIntoView?.({ block: position, behavior: 'instant' }); // absent de jsdom
      },
    }, { injector: this.injector });
  }

  protected allerSouscrire(adresse: string): void {
    void this.router.navigateByUrl(this.dansEspace ? adresse : `/connexion?suite=${encodeURIComponent(adresse)}`);
  }
}

/** Styles propres à ces deux simulateurs, ajoutés à STYLE_SIMULATEUR (partagé avec les crédits, inchangé). */
export const STYLE_COMPARAISON = `
  /* Identifiant : l'emporte sur le fond blanc des champs de l'espace (espace.scss). */
  #versementProgramme:disabled { background: #e2e7ef; color: #5d6887; cursor: not-allowed; }
  .titre-resultat { scroll-margin-top: 90px; }
  .etat { margin: 0; padding: 10px 14px; border-radius: 12px; background: #eef6ff; font-weight: 700; }
  .etat:empty { display: none; }
`;
