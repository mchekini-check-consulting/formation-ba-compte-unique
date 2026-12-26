import { Component, computed, inject, signal } from '@angular/core';
import { FiscaliteService } from '../fiscalite/fiscalite';
import { euros } from '../livret-a/parametres';
import { ErreurChamp } from '../pedagogie/erreur-champ';
import { ProfilGestion } from '../simulateur-av/simulateur-av';
import { ComparaisonOffres, LigneComparaison } from '../simulateurs/comparaison-offres';
import { EntetePublique } from '../simulateurs/entete-publique';
import { BarreCapital, GraphiqueCapital } from '../simulateurs/graphique-capital';
import { PageSimulateur, STYLE_COMPARAISON, texte } from '../simulateurs/page-simulateur';
import { SaisieChiffres } from '../simulateurs/saisie-chiffres';
import { STYLE_SIMULATEUR } from '../simulateurs/style-simulateur';
import { lireMontant } from '../souscription/souscription';
import { DemandePer, HypothesesPer, ResultatPer, SimulateurPerService, TypeSortie, garderSimulationPer } from './simulateur-per';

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
// que le simulateur d'assurance vie (PageSimulateur, CU-708) : calcul au clic sur « Simuler », comparaison avec les frais
// d'une autre banque, en-tête, graphique et mise en page communs.
@Component({
  selector: 'app-simulateur-per-page',
  imports: [ComparaisonOffres, EntetePublique, ErreurChamp, GraphiqueCapital, SaisieChiffres],
  templateUrl: './simulateur-per-page.html',
  styles: [STYLE_SIMULATEUR, STYLE_COMPARAISON],
})
export class SimulateurPerPage extends PageSimulateur<HypothesesPer, DemandePer, ResultatPer> {
  protected override readonly service = inject(SimulateurPerService);
  private readonly fiscalite = inject(FiscaliteService);
  protected readonly sorties = SORTIES;

  /** Espace : plafond et TMI repris de « Ma situation fiscale » (modifiables). */
  protected readonly situationReprise = signal(false);
  /** Espace : « Ma situation fiscale » indisponible ou vide (recette 17/12/2026) : la cliente saisit son plafond. */
  protected readonly situationNonReprise = signal(false);

  protected readonly ageActuel = signal('');
  protected readonly ageDepart = signal('');
  protected readonly versementInitial = signal('');
  protected readonly versementMensuel = signal('');
  protected readonly versementAnnuel = signal('');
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
  protected readonly sortie = signal<TypeSortie>('CAPITAL');
  protected readonly partCapital = signal('40');
  protected readonly tmiRetraite = signal(11);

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

  protected override readonly erreurs = computed<Record<string, string>>(() => {
    const h = this.hypotheses();
    if (!h) {
      return {};
    }
    const e = this.erreursTaux();
    this.erreursAges(e, h.limites);
    this.erreursMontants(e, h.limites);
    this.erreursOptions(e, h.limites);
    return e;
  });

  protected override readonly demande = computed<DemandePer | null>(() => {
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
      ...this.lireTaux(),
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

  /** CU-708 : le montant net dépend de la sortie choisie (capital, rente par mois, ou les deux). */
  protected readonly lignes = computed<LigneComparaison[]>(() => {
    const c = this.comparaison();
    if (!c) {
      return [];
    }
    const { avecVosValeurs: vous, avecNosFrais: nous } = c;
    const lignes = [
      { cle: 'capital', libelle: `Capital estimé à ${this.demande()?.ageDepart} ans`, vous: vous.capital, nous: nous.capital },
      { cle: 'verse', libelle: 'Versements cumulés', vous: vous.versementsCumules, nous: nous.versementsCumules },
      { cle: 'investi', libelle: 'Montant investi', vous: vous.montantInvesti, nous: nous.montantInvesti },
      { cle: 'frais', libelle: 'Frais estimés (gestion et versement)', vous: vous.fraisEstimes, nous: nous.fraisEstimes },
    ];
    if (vous.sortie.capital && nous.sortie.capital) {
      const part = this.demande()?.partCapitalPct;
      const libelle = `Capital net après impôt${typeof part === 'number' ? ` (partie en capital, ${texte(part)}\u00a0%)` : ''}`;
      lignes.push({ cle: 'capital-net', libelle, vous: vous.sortie.capital.capitalNet, nous: nous.sortie.capital.capitalNet });
    }
    if (vous.sortie.rente && nous.sortie.rente) {
      lignes.push({ cle: 'rente-nette', libelle: 'Rente nette par mois', vous: vous.sortie.rente.renteNetteMensuelle, nous: nous.sortie.rente.renteNetteMensuelle });
    }
    return lignes;
  });

  constructor() {
    super();
    this.charger();
  }

  protected override chargee(h: HypothesesPer): void {
    this.ageDepart.set(String(h.limites.ageDepartDefaut));
    this.plafondAnnee.set(texte(h.plafondMinimum));
    if (this.dansEspace) {
      this.reprendreSituationFiscale();
    }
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

  /** Précision 2 (BA, 17/12/2026) : détailler les plafonds année par année, comme sur l'avis d'imposition. */
  protected detailler(): void {
    this.plafondsDetailles.set(true);
    queueMicrotask(() => document.getElementById(`report-${this.anneesReport()[0]}`)?.focus());
  }

  protected changerReport(annee: number, event: Event): void {
    this.reports.update((r) => ({ ...r, [annee]: this.valeur(event) }));
  }

  /** « Ouvrir mon PER », CU-708 : versements et âge de départ gardés dans ce navigateur, puis connexion et souscription. */
  protected ouvrir(): void {
    const d = this.demande();
    if (d) {
      garderSimulationPer({ versementInitial: d.versementInitial, versementMensuel: d.versementMensuel, versementAnnuel: d.versementAnnuel, ageDepart: d.ageDepart });
      this.allerSouscrire(SOUSCRIPTION);
    }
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

}
