import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, effect, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Subject, catchError, debounceTime, of, switchMap } from 'rxjs';
import { euros } from '../livret-a/parametres';
import { ErreurChamp, idErreur } from '../pedagogie/erreur-champ';
import { lireMontant } from '../souscription/souscription-page';
import {
  DemandeAv, Frequence, GestionAv, HypothesesAv, ProfilGestion, ResultatAv, SimulateurAvService, garderSimulation,
} from './simulateur-av';

/** Délai de recalcul après la dernière saisie (BA, 17/12/2026). */
export const DELAI_RECALCUL_MS = 400;
const CHARGEMENT_IMPOSSIBLE = 'Le simulateur n’a pas pu être chargé. Réessayez.';
const CALCUL_IMPOSSIBLE = 'La simulation n’a pas pu être calculée. Réessayez dans un instant.';
const SOUSCRIPTION = '/souscrire?produit=AV';

export type Mode = ProfilGestion | 'LIBRE';

export const PROFILS: Record<ProfilGestion, string> = { PRUDENT: 'prudent', EQUILIBRE: 'équilibré', DYNAMIQUE: 'dynamique' };
export const FREQUENCES: { code: Frequence; libelle: string }[] = [
  { code: 'MENSUELLE', libelle: 'Mensuelle' },
  { code: 'TRIMESTRIELLE', libelle: 'Trimestrielle' },
  { code: 'AUCUNE', libelle: 'Aucune' },
];

/** « 2,90 % », « 0 % ». */
export function taux(valeur: number): string {
  return `${Number.isInteger(valeur) ? valeur : valeur.toFixed(2).replace('.', ',')}\u00a0%`;
}

const texte = (n: number): string => String(n).replace('.', ',');
const valeur = (event: Event): string => (event.target as HTMLInputElement).value;

// CU-548 (AV-18) et CU-549 (AV-19) : simulateur d'assurance vie, un seul composant pour deux entrées (BA, 17/12/2026) :
// /simulateur-assurance-vie pour un visiteur sans session (carte de la landing page), et la même adresse dans l'espace
// (rubrique Simulateurs, lien « Simuler » de Découvrir l'assurance vie), dans le gabarit de l'espace. Recalcul
// DELAI_RECALCUL_MS après la dernière saisie ; une saisie hors limites affiche son message et aucun résultat.
@Component({
  selector: 'app-simulateur-av-page',
  imports: [ErreurChamp, RouterLink],
  templateUrl: './simulateur-av-page.html',
  styles: `
    .simulateur-av { display: grid; grid-template-columns: minmax(0, 1fr); gap: 16px; }
    /* Recette 17/12 : les colonnes passent l'une sous l'autre selon la place réelle (menu de l'espace compris), pas selon
       la largeur de l'écran ; minmax(0, …) et min-width: 0 empêchent un champ ou le tableau d'élargir la page. */
    .colonnes { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 400px), 1fr)); gap: 16px; align-items: start; }
    .colonnes > *, form > *, fieldset > *, .ligne > * { min-width: 0; }
    input:not([type="radio"]):not([type="checkbox"]), select { width: 100%; }
    .defilement { overflow-x: auto; }
    form, fieldset { display: grid; gap: 10px; }
    fieldset { border: 1px solid #e5eaf3; border-radius: 12px; padding: 12px 14px; margin: 0; }
    legend { font-weight: 800; padding: 0 4px; }
    label { display: grid; gap: 4px; font-weight: 700; }
    .choix { display: flex; gap: 8px; align-items: center; font-weight: 400; }
    .ligne { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 150px), 1fr)); gap: 10px; }
    .aide, .mentions { font-size: 13px; color: #5d6887; margin: 0; }
    .atout { margin: 0; padding: 10px 14px; border-radius: 12px; background: #e7f8f3; color: #067647; font-weight: 700; }
    .capital { font-size: 34px; font-weight: 800; color: #0b2545; margin: 0; }
    /* Recette 17/12 : le libellé passe à la ligne plutôt que de pousser le montant hors de l'écran (375 px). */
    dl { display: grid; grid-template-columns: fit-content(60%) minmax(0, 1fr); gap: 6px 16px; margin: 0; }
    dt { font-weight: 700; } dd { margin: 0; }
    .barres { width: 100%; height: 180px; }
    .legende { display: flex; gap: 16px; font-size: 13px; } .legende span::before { content: ""; display: inline-block; width: 10px; height: 10px; margin-right: 6px; background: var(--c); }
    table { border-collapse: collapse; font-size: 14px; } th, td { padding: 4px 10px; text-align: right; border-bottom: 1px solid #e5eaf3; }
    .info { padding: 10px 14px; border-radius: 12px; background: #eef6ff; margin: 0; }
    .lien { background: none; border: 0; padding: 0; color: #0b2545; font-weight: 700; text-decoration: underline; cursor: pointer; justify-self: start; }
    .publique { display: block; }
    .entete-publique { min-height: 0; }
    .entete-publique .logo { text-decoration: none; }
    dd { overflow-wrap: anywhere; }
    @media (max-width: 560px) {
      .simulateur-av.page { padding-left: 16px; padding-right: 16px; }
      .carte { padding: 16px; }
    }
  `,
})
export class SimulateurAvPage {
  private readonly service = inject(SimulateurAvService);
  private readonly router = inject(Router);

  /** Affiché dans l'espace (cliente connectée) : gabarit de l'espace ; sinon socle .espace et en-tête public. */
  protected readonly dansEspace = inject(ActivatedRoute).snapshot.data['dansEspace'] === true;
  protected readonly profils = PROFILS;
  protected readonly frequences = FREQUENCES;
  protected readonly euros = euros;
  protected readonly taux = taux;
  protected readonly id = idErreur;
  protected readonly valeur = valeur;

  protected readonly chargement = signal(true);
  protected readonly erreurPage = signal('');
  protected readonly hypotheses = signal<HypothesesAv | null>(null);
  protected readonly resultat = signal<ResultatAv | null>(null);
  protected readonly calcul = signal(false);
  protected readonly erreursServeur = signal<Record<string, string>>({});

  // Exemple de départ (scénario 1 d'AV-18), modifiable ; les taux et frais viennent des paramètres en vigueur.
  protected readonly versementInitial = signal('10000');
  protected readonly versementProgramme = signal('100');
  protected readonly frequence = signal<Frequence>('MENSUELLE');
  protected readonly duree = signal('8');
  protected readonly mode = signal<Mode>('EQUILIBRE');
  protected readonly partLibre = signal(50);
  protected readonly rendementFondsEuros = signal('');
  protected readonly rendementUc = signal('');
  protected readonly fraisFondsEuros = signal('');
  protected readonly fraisUc = signal('');
  protected readonly couple = signal(false);

  /** Valeurs par défaut du mode choisi (profil de gestion pilotée, ou gestion libre). */
  protected readonly gestion = computed<GestionAv | null>(() => {
    const h = this.hypotheses();
    const mode = this.mode();
    return !h ? null : mode === 'LIBRE' ? h.gestionLibre : (h.profils.find((p) => p.profil === mode) ?? null);
  });
  protected readonly libelleGestion = computed(() =>
    this.mode() === 'LIBRE' ? 'gestion libre' : `gestion pilotée, profil ${PROFILS[this.mode() as ProfilGestion]}`);
  protected readonly partFondsEuros = computed(() =>
    this.mode() === 'LIBRE' ? this.partLibre() : (this.gestion()?.partFondsEurosPct ?? 0));

  /** Contrôle des limites dans l'écran (mêmes messages que le serveur, qui contrôle aussi). */
  protected readonly erreurs = computed<Record<string, string>>(() => {
    const h = this.hypotheses();
    if (!h) {
      return {};
    }
    const l = h.limites;
    const e: Record<string, string> = {};
    const initial = lireMontant(this.versementInitial());
    if (!(initial >= l.versementInitialMin)) {
      e['versementInitial'] = `Le versement initial doit être d’au moins ${euros(l.versementInitialMin)}.`;
    } else if (initial > l.versementMax) {
      e['versementInitial'] = `Le versement initial ne doit pas dépasser ${euros(l.versementMax)}.`;
    }
    const programme = lireMontant(this.versementProgramme());
    if (this.frequence() !== 'AUCUNE' && !(programme > 0)) {
      e['versementProgramme'] = 'Saisissez un versement programmé supérieur à 0 €, ou choisissez « Aucun ».';
    } else if (this.frequence() !== 'AUCUNE' && programme > l.versementMax) {
      e['versementProgramme'] = `Le versement programmé ne doit pas dépasser ${euros(l.versementMax)}.`;
    }
    const duree = /^\d{1,3}$/.test(this.duree().trim()) ? Number(this.duree().trim()) : Number.NaN;
    if (!(duree >= l.dureeMinAns && duree <= l.dureeMaxAns)) {
      e['dureeAns'] = `La durée doit être comprise entre ${l.dureeMinAns} et ${l.dureeMaxAns} ans.`;
    }
    this.limite(e, 'rendementFondsEurosPct', this.rendementFondsEuros(), l.rendementMaxPct, false);
    this.limite(e, 'rendementUcPct', this.rendementUc(), l.rendementMaxPct, false);
    this.limite(e, 'fraisFondsEurosPct', this.fraisFondsEuros(), l.fraisMaxPct, true);
    this.limite(e, 'fraisUcPct', this.fraisUc(), l.fraisMaxPct, true);
    return e;
  });

  /** Demande envoyée au calcul ; null tant qu'un champ est hors limites (aucun résultat). */
  protected readonly demande = computed<DemandeAv | null>(() => {
    if (!this.hypotheses() || Object.keys(this.erreurs()).length) {
      return null;
    }
    const libre = this.mode() === 'LIBRE';
    return {
      versementInitial: lireMontant(this.versementInitial()),
      versementProgramme: this.frequence() === 'AUCUNE' ? 0 : lireMontant(this.versementProgramme()),
      frequence: this.frequence(),
      dureeAns: Number(this.duree().trim()),
      profil: libre ? null : (this.mode() as ProfilGestion),
      partFondsEurosPct: libre ? this.partLibre() : null,
      rendementFondsEurosPct: lireMontant(this.rendementFondsEuros()),
      rendementUcPct: lireMontant(this.rendementUc()),
      fraisFondsEurosPct: lireMontant(this.fraisFondsEuros()),
      fraisUcPct: lireMontant(this.fraisUc()),
      couple: this.couple(),
    };
  });

  /** Graphique : hauteur de chaque barre (part versée, part gagnée), en % de la plus haute. */
  protected readonly barres = computed(() => {
    const annees = this.resultat()?.annees ?? [];
    const max = Math.max(1, ...annees.map((a) => Math.max(a.capital, a.verse)));
    return annees.map((a) => ({ annee: a.annee, verse: (Math.min(a.verse, a.capital) / max) * 100, gains: (Math.max(0, a.gains) / max) * 100 }));
  });

  private readonly demandes = new Subject<DemandeAv | null>();

  constructor() {
    this.demandes
      .pipe(
        debounceTime(DELAI_RECALCUL_MS),
        switchMap((d) => {
          this.calcul.set(!!d);
          return !d ? of(null) : this.service.simuler(d).pipe(catchError((refus: HttpErrorResponse) => {
            this.erreursServeur.set(refus.error?.champs ?? {});
            if (!Object.keys(refus.error?.champs ?? {}).length) {
              this.erreurPage.set(refus.error?.message ?? CALCUL_IMPOSSIBLE);
            }
            return of(null);
          }));
        }),
        takeUntilDestroyed(),
      )
      .subscribe((r) => {
        this.calcul.set(false);
        this.resultat.set(r);
      });
    effect(() => {
      const d = this.demande();
      this.erreursServeur.set({});
      this.erreurPage.set('');
      if (!d) {
        this.resultat.set(null);
      }
      this.demandes.next(d);
    });
    this.charger();
  }

  protected charger(): void {
    this.chargement.set(true);
    this.erreurPage.set('');
    this.service.hypotheses().subscribe({
      next: (h) => {
        this.hypotheses.set(h);
        this.valeursParDefaut();
        this.chargement.set(false);
      },
      error: (refus: HttpErrorResponse) => {
        this.erreurPage.set(refus.error?.message ?? CHARGEMENT_IMPOSSIBLE);
        this.chargement.set(false);
      },
    });
  }

  /** Scénario 4 : « Revenir aux valeurs par défaut » remet les 4 taux et frais en vigueur (selon le mode choisi). */
  protected valeursParDefaut(): void {
    const h = this.hypotheses();
    const g = this.gestion();
    if (!h || !g) {
      return;
    }
    this.rendementFondsEuros.set(texte(h.rendementFondsEurosPct));
    this.fraisFondsEuros.set(texte(h.fraisFondsEurosPct));
    this.rendementUc.set(texte(g.rendementUcPct));
    this.fraisUc.set(texte(g.fraisUcPct));
  }

  /** Scénario 3 : changer de mode reprend la part en fonds en euros, le rendement et les frais des unités de compte. */
  protected choisirMode(mode: Mode): void {
    this.mode.set(mode);
    const g = this.gestion();
    if (g) {
      this.rendementUc.set(texte(g.rendementUcPct));
      this.fraisUc.set(texte(g.fraisUcPct));
    }
  }

  /** Message à afficher sous un champ : contrôle de l'écran, sinon refus du serveur. */
  protected erreur(champ: string): string {
    return this.erreurs()[champ] ?? this.erreursServeur()[champ] ?? '';
  }

  /** Simuler (bouton ou touche Entrée) : calcul immédiat, sans attendre le délai. */
  protected simulerMaintenant(event: Event): void {
    event.preventDefault();
    const d = this.demande();
    if (d) {
      this.calcul.set(true);
      this.service.simuler(d).subscribe({ next: (r) => { this.calcul.set(false); this.resultat.set(r); }, error: () => this.calcul.set(false) });
    }
  }

  /** Scénario 6 : la simulation est gardée dans ce navigateur, puis connexion (ou ouverture de compte) et souscription. */
  protected ouvrir(): void {
    const d = this.demande();
    const r = this.resultat();
    if (!d || !r) {
      return;
    }
    garderSimulation({ versementInitial: d.versementInitial, versementProgramme: d.versementProgramme, frequence: d.frequence, dureeAns: d.dureeAns, capital: r.capital });
    void this.router.navigateByUrl(this.dansEspace ? SOUSCRIPTION : `/connexion?suite=${encodeURIComponent(SOUSCRIPTION)}`);
  }

  private limite(e: Record<string, string>, champ: string, saisie: string, max: number, frais: boolean): void {
    const v = lireMontant(saisie);
    if (saisie.trim() === '' || Number.isNaN(v) || v < 0) {
      e[champ] = `${frais ? 'Les frais doivent être compris' : 'Le rendement doit être compris'} entre 0 et ${taux(max)}.`;
    } else if (v > max) {
      e[champ] = `${frais ? 'Les frais maximum sont' : 'Le rendement maximum est'} de ${taux(max)}.`;
    }
  }
}
