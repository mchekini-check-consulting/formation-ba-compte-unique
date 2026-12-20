import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, effect, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';
import { Subject, catchError, debounceTime, of, switchMap } from 'rxjs';
import { FiscaliteService } from '../fiscalite/fiscalite';
import { euros } from '../livret-a/parametres';
import { ErreurChamp, idErreur } from '../pedagogie/erreur-champ';
import { ProfilGestion } from '../simulateur-av/simulateur-av';
import { DELAI_RECALCUL_MS, Mode, PROFILS, taux } from '../simulateur-av/simulateur-av-page';
import { EntetePublique } from '../simulateurs/entete-publique';
import { BarreCapital, GraphiqueCapital } from '../simulateurs/graphique-capital';
import { STYLE_SIMULATEUR } from '../simulateurs/style-simulateur';
import { lireMontant } from '../souscription/souscription-page';
import {
  DemandePer, GestionPer, HypothesesPer, ResultatPer, SimulateurPerService, TypeSortie, garderSimulationPer,
} from './simulateur-per';

const CHARGEMENT_IMPOSSIBLE = 'Le simulateur n’a pas pu être chargé. Réessayez.';
const CALCUL_IMPOSSIBLE = 'La simulation n’a pas pu être calculée. Réessayez dans un instant.';
export const SITUATION_NON_REPRISE = 'Votre situation fiscale n’a pas pu être reprise : saisissez votre plafond.';
const SOUSCRIPTION = '/souscrire?produit=PER';
/** Plafonds reportés proposés à la saisie : ceux des années encore utilisables cette année (au plus 5 ans). */
const REPORT_MAX_ANS = 5;

export const SORTIES: { code: TypeSortie; libelle: string }[] = [
  { code: 'CAPITAL', libelle: 'En capital' },
  { code: 'RENTE', libelle: 'En rente' },
  { code: 'MIXTE', libelle: 'Mixte : une partie en capital, le reste en rente' },
];

/** Valeur d'un palier d'une liste « clé=valeur;… » (la clé la plus grande qui ne dépasse pas cle). */
export function palier(liste: string, cle: number): number {
  const paliers = liste.split(';').map((p) => p.split('=').map((x) => Number(x.trim()))).sort((a, b) => a[0] - b[0]);
  let valeur = paliers[0]?.[1] ?? 0;
  for (const [debut, v] of paliers) {
    if (debut <= cle) {
      valeur = v;
    }
  }
  return valeur;
}

const texte = (n: number): string => String(n).replace('.', ',');
const valeur = (event: Event): string => (event.target as HTMLInputElement).value;
const entier = (saisie: string): number => (/^\d{1,3}$/.test(saisie.trim()) ? Number(saisie.trim()) : Number.NaN);
/** Vrai si la valeur est un nombre compris entre min et max (bornes incluses). */
const entre = (v: number, min: number, max: number): boolean => v >= min && v <= max;

/** Message d'un versement hors limites (vide : 0 €), ou chaîne vide s'il est valable. */
function erreurVersement(libelle: string, saisie: string, max: number): string {
  const v = saisie.trim() === '' ? 0 : lireMontant(saisie);
  if (Number.isNaN(v) || v < 0) {
    return `${libelle} doit être de 0 € ou plus.`;
  }
  return v > max ? `${libelle} ne doit pas dépasser ${euros(max)}.` : '';
}

// CU-555 (PER-27), CU-556 (PER-28), CU-557 (PER-29) : simulateur PER, un seul composant pour deux entrées (BA,
// 17/12/2026) : /simulateur-per pour un visiteur sans session (carte de la landing page) et la même adresse dans l'espace
// (rubrique Simulateurs, lien « Simuler » de Découvrir le PER), pré-remplie avec « Ma situation fiscale ». Même socle
// que le simulateur d'assurance vie : recalcul DELAI_RECALCUL_MS après la dernière saisie, en-tête, graphique et mise
// en page communs ; une saisie hors limites affiche son message et aucun résultat.
@Component({
  selector: 'app-simulateur-per-page',
  imports: [EntetePublique, ErreurChamp, GraphiqueCapital],
  templateUrl: './simulateur-per-page.html',
  styles: STYLE_SIMULATEUR,
})
export class SimulateurPerPage {
  private readonly service = inject(SimulateurPerService);
  private readonly fiscalite = inject(FiscaliteService);
  private readonly router = inject(Router);

  protected readonly dansEspace = inject(ActivatedRoute).snapshot.data['dansEspace'] === true;
  protected readonly profils = PROFILS;
  protected readonly sorties = SORTIES;
  protected readonly euros = euros;
  protected readonly taux = taux;
  protected readonly id = idErreur;
  protected readonly valeur = valeur;

  protected readonly chargement = signal(true);
  protected readonly erreurPage = signal('');
  protected readonly hypotheses = signal<HypothesesPer | null>(null);
  protected readonly resultat = signal<ResultatPer | null>(null);
  protected readonly calcul = signal(false);
  protected readonly erreursServeur = signal<Record<string, string>>({});
  /** Espace : plafond et TMI repris de « Ma situation fiscale » (modifiables). */
  protected readonly situationReprise = signal(false);
  /** Espace : « Ma situation fiscale » indisponible ou vide (recette 17/12/2026) : la cliente saisit son plafond. */
  protected readonly situationNonReprise = signal(false);

  protected readonly ageActuel = signal('40');
  protected readonly ageDepart = signal('');
  protected readonly versementInitial = signal('5000');
  protected readonly versementMensuel = signal('100');
  protected readonly versementAnnuel = signal('0');
  protected readonly plafondAnnee = signal('');
  protected readonly plafondsDetailles = signal(false);
  protected readonly reports = signal<Record<number, string>>({});
  protected readonly revenuProfessionnel = signal('');
  protected readonly conjoint = signal(false);
  protected readonly plafondConjoint = signal('');
  protected readonly ageConjoint = signal('');
  protected readonly tmi = signal(30);
  protected readonly modePrecis = signal(false);
  protected readonly revenuImposable = signal('');
  protected readonly parts = signal('1');
  protected readonly mode = signal<Mode>('EQUILIBRE');
  protected readonly partLibre = signal(50);
  protected readonly rendementFondsEuros = signal('');
  protected readonly rendementUc = signal('');
  protected readonly fraisFondsEuros = signal('');
  protected readonly fraisUc = signal('');
  protected readonly sortie = signal<TypeSortie>('CAPITAL');
  protected readonly partCapital = signal('40');
  protected readonly tmiRetraite = signal(11);

  protected readonly gestion = computed<GestionPer | null>(() => {
    const h = this.hypotheses();
    const mode = this.mode();
    return !h ? null : mode === 'LIBRE' ? h.gestionLibre : (h.profils.find((p) => p.profil === mode) ?? null);
  });
  protected readonly libelleGestion = computed(() =>
    this.mode() === 'LIBRE' ? 'gestion libre' : `gestion pilotée, profil ${PROFILS[this.mode() as ProfilGestion]}`);
  /** Grille de sécurisation du profil choisi, du palier le plus éloigné du départ au plus proche. */
  protected readonly grilleProfil = computed(() => {
    const paliers = (this.hypotheses()?.grille ?? []).filter((g) => g.profil === this.mode()).sort((a, b) => b.anneesMin - a.anneesMin);
    return paliers.map((g, i) => ({
      ...g,
      libelle: g.anneesMin > 0 ? `à partir de ${g.anneesMin} ans avant le départ` : `à moins de ${paliers[i - 1]?.anneesMin ?? 1} ans du départ`,
    }));
  });

  /** Années dont le plafond non utilisé est encore reportable cette année (selon la durée de report de son année). */
  protected readonly anneesReport = computed(() => {
    const h = this.hypotheses();
    if (!h) {
      return [];
    }
    const annees: number[] = [];
    for (let a = h.anneeEnCours - REPORT_MAX_ANS; a < h.anneeEnCours; a++) {
      if (a + palier(h.fiscalite.reportParAnneePlafond, a) >= h.anneeEnCours) {
        annees.push(a);
      }
    }
    return annees;
  });

  protected readonly erreurs = computed<Record<string, string>>(() => {
    const h = this.hypotheses();
    if (!h) {
      return {};
    }
    const e: Record<string, string> = {};
    this.erreursAges(e, h.limites);
    this.erreursMontants(e, h.limites);
    this.erreursOptions(e, h.limites);
    return e;
  });


  protected readonly demande = computed<DemandePer | null>(() => {
    if (!this.hypotheses() || Object.keys(this.erreurs()).length) {
      return null;
    }
    const libre = this.mode() === 'LIBRE';
    const montant = (s: string): number => (s.trim() === '' ? 0 : lireMontant(s));
    const reports = this.plafondsDetailles()
      ? this.anneesReport().map((annee) => ({ annee, montant: montant(this.reports()[annee] ?? '') })).filter((r) => r.montant > 0)
      : [];
    return {
      ageActuel: entier(this.ageActuel()),
      ageDepart: entier(this.ageDepart()),
      versementInitial: montant(this.versementInitial()),
      versementMensuel: montant(this.versementMensuel()),
      versementAnnuel: montant(this.versementAnnuel()),
      plafondAnnee: lireMontant(this.plafondAnnee()),
      plafondsDetailles: this.plafondsDetailles(),
      reports,
      revenuProfessionnel: this.revenuProfessionnel().trim() === '' ? null : lireMontant(this.revenuProfessionnel()),
      utiliserPlafondConjoint: this.conjoint(),
      plafondConjoint: this.conjoint() ? lireMontant(this.plafondConjoint()) : null,
      ageConjoint: this.conjoint() ? entier(this.ageConjoint()) : null,
      tmi: this.tmi(),
      modePrecis: this.modePrecis(),
      revenuImposable: this.modePrecis() ? lireMontant(this.revenuImposable()) : null,
      parts: this.modePrecis() ? lireMontant(this.parts()) : null,
      profil: libre ? null : (this.mode() as ProfilGestion),
      partFondsEurosPct: libre ? this.partLibre() : null,
      rendementFondsEurosPct: lireMontant(this.rendementFondsEuros()),
      rendementUcPct: lireMontant(this.rendementUc()),
      fraisFondsEurosPct: lireMontant(this.fraisFondsEuros()),
      fraisUcPct: lireMontant(this.fraisUc()),
      sortie: this.sortie(),
      partCapitalPct: this.sortie() === 'MIXTE' ? lireMontant(this.partCapital()) : null,
      tmiRetraite: this.tmiRetraite(),
    };
  });

  /** Graphique : versements cumulés et gains à la fin de chaque année. */
  protected readonly barres = computed<BarreCapital[]>(() => {
    let cumul = 0;
    return (this.resultat()?.annees ?? []).map((a) => {
      cumul += a.verse;
      return { annee: a.annee, verse: cumul, gains: a.capital - cumul, capital: a.capital };
    });
  });

  /** Messages du calcul, sauf « Détailler mes plafonds » : ce lien est déjà sous le champ du plafond (précision 2). */
  protected readonly messages = computed(() => (this.resultat()?.messages ?? []).filter((m) => m.code !== 'DETAILLER_PLAFONDS'));

  private readonly demandes = new Subject<DemandePer | null>();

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
        this.ageDepart.set(String(h.limites.ageDepartDefaut));
        this.plafondAnnee.set(texte(h.plafondMinimum));
        this.valeursParDefaut();
        this.chargement.set(false);
        if (this.dansEspace) {
          this.reprendreSituationFiscale();
        }
      },
      error: (refus: HttpErrorResponse) => {
        this.erreurPage.set(refus.error?.message ?? CHARGEMENT_IMPOSSIBLE);
        this.chargement.set(false);
      },
    });
  }

  /** PER-28 règle 8 : cliente connectée, plafond disponible et TMI de « Ma situation fiscale », modifiables. */
  private reprendreSituationFiscale(): void {
    this.fiscalite.situation().subscribe({
      next: (s) => {
        const plafond = s.plafondRestant ?? s.enVigueur?.plafondEuros ?? null;
        if (plafond !== null) {
          this.plafondAnnee.set(texte(plafond));
          this.situationReprise.set(true);
        } else {
          this.situationNonReprise.set(true);
        }
        const tmi = s.enVigueur?.tmi;
        if (tmi !== null && tmi !== undefined && this.hypotheses()?.tmis.includes(tmi)) {
          this.tmi.set(tmi);
          this.situationReprise.set(true);
        }
      },
      // Situation indisponible (interrupteur, erreur) : valeurs par défaut gardées, la cliente est prévenue.
      error: () => this.situationNonReprise.set(true),
    });
  }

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

  protected choisirMode(mode: Mode): void {
    this.mode.set(mode);
    const g = this.gestion();
    if (g) {
      this.rendementUc.set(texte(g.rendementUcPct));
      this.fraisUc.set(texte(g.fraisUcPct));
    }
  }

  /** Précision 2 (BA, 17/12/2026) : détailler les plafonds année par année, comme sur l'avis d'imposition. */
  protected detailler(): void {
    this.plafondsDetailles.set(true);
    queueMicrotask(() => document.getElementById(`report-${this.anneesReport()[0]}`)?.focus());
  }

  protected changerReport(annee: number, event: Event): void {
    this.reports.update((r) => ({ ...r, [annee]: valeur(event) }));
  }

  protected erreur(champ: string): string {
    return this.erreurs()[champ] ?? this.erreursServeur()[champ] ?? '';
  }

  protected simulerMaintenant(event: Event): void {
    event.preventDefault();
    const d = this.demande();
    if (d) {
      this.calcul.set(true);
      this.service.simuler(d).subscribe({ next: (r) => { this.calcul.set(false); this.resultat.set(r); }, error: () => this.calcul.set(false) });
    }
  }

  /** « Ouvrir mon PER » : simulation gardée dans ce navigateur, puis connexion (ou ouverture de compte) et souscription. */
  protected ouvrir(): void {
    const d = this.demande();
    const r = this.resultat();
    if (!d || !r) {
      return;
    }
    garderSimulationPer({ versementInitial: d.versementInitial, versementMensuel: d.versementMensuel, ageDepart: d.ageDepart, capital: r.capital });
    void this.router.navigateByUrl(this.dansEspace ? SOUSCRIPTION : `/connexion?suite=${encodeURIComponent(SOUSCRIPTION)}`);
  }

  private erreursAges(e: Record<string, string>, l: HypothesesPer['limites']): void {
    const actuel = entier(this.ageActuel());
    const depart = entier(this.ageDepart());
    if (!(actuel >= l.ageActuelMin && actuel <= l.ageActuelMax)) {
      e['ageActuel'] = `Votre âge doit être compris entre ${l.ageActuelMin} et ${l.ageActuelMax} ans.`;
    }
    if (!(depart >= l.ageDepartMin && depart <= l.ageDepartMax)) {
      e['ageDepart'] = `L’âge de départ doit être compris entre ${l.ageDepartMin} et ${l.ageDepartMax} ans.`;
    } else if (depart <= actuel) {
      e['ageDepart'] = 'L’âge de départ doit être supérieur à votre âge actuel.';
    }
  }

  private erreursMontants(e: Record<string, string>, l: HypothesesPer['limites']): void {
    const montants: [string, string, string][] = [['versementInitial', 'Le versement initial', this.versementInitial()],
      ['versementMensuel', 'Le versement mensuel', this.versementMensuel()], ['versementAnnuel', 'Le versement annuel', this.versementAnnuel()]];
    for (const [champ, libelle, saisie] of montants) {
      const message = erreurVersement(libelle, saisie, l.versementMax);
      if (message) {
        e[champ] = message;
      }
    }
    if (!e['versementInitial'] && montants.every(([, , s]) => !(lireMontant(s) > 0))) {
      e['versementInitial'] = 'Saisissez au moins un versement.';
    }
    if (!(lireMontant(this.plafondAnnee()) >= 0)) {
      e['plafondAnnee'] = 'Saisissez votre plafond disponible (0 € ou plus).';
    }
  }

  private erreursOptions(e: Record<string, string>, l: HypothesesPer['limites']): void {
    if (this.modePrecis()) {
      this.erreursModePrecis(e);
    }
    if (this.conjoint()) {
      this.erreursConjoint(e, l);
    }
    if (this.sortie() === 'MIXTE' && !entre(lireMontant(this.partCapital()), 0, 100)) {
      e['partCapitalPct'] = 'La part en capital doit être comprise entre 0 et 100 %.';
    }
    this.limite(e, 'rendementFondsEurosPct', this.rendementFondsEuros(), l.rendementMaxPct, false);
    this.limite(e, 'rendementUcPct', this.rendementUc(), l.rendementMaxPct, false);
    this.limite(e, 'fraisFondsEurosPct', this.fraisFondsEuros(), l.fraisMaxPct, true);
    this.limite(e, 'fraisUcPct', this.fraisUc(), l.fraisMaxPct, true);
  }

  private erreursModePrecis(e: Record<string, string>): void {
    if (!(lireMontant(this.revenuImposable()) > 0)) {
      e['revenuImposable'] = 'Saisissez le revenu net imposable de votre foyer.';
    }
    if (!entre(lireMontant(this.parts()), 1, 20)) {
      e['parts'] = 'Le nombre de parts doit être compris entre 1 et 20.';
    }
  }

  private erreursConjoint(e: Record<string, string>, l: HypothesesPer['limites']): void {
    if (!(lireMontant(this.plafondConjoint()) >= 0)) {
      e['plafondConjoint'] = 'Saisissez le plafond disponible de votre conjoint (0 € ou plus).';
    }
    if (!(entier(this.ageConjoint()) >= l.ageActuelMin)) {
      e['ageConjoint'] = `L’âge de votre conjoint doit être compris entre ${l.ageActuelMin} et 120 ans.`;
    }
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
