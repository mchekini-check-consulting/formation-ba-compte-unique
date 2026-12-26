import { Component, computed, inject, signal } from '@angular/core';
import { euros } from '../livret-a/parametres';
import { ErreurChamp, idErreur } from '../pedagogie/erreur-champ';
import { ComparaisonOffres, LigneComparaison } from '../simulateurs/comparaison-offres';
import { EntetePublique } from '../simulateurs/entete-publique';
import { GraphiqueCapital } from '../simulateurs/graphique-capital';
import { PageSimulateur, STYLE_COMPARAISON } from '../simulateurs/page-simulateur';
import { SaisieChiffres } from '../simulateurs/saisie-chiffres';
import { STYLE_SIMULATEUR } from '../simulateurs/style-simulateur';
import { lireMontant } from '../souscription/souscription';
import { DemandeAv, Frequence, HypothesesAv, ProfilGestion, ResultatAv, SimulateurAvService, garderSimulation } from './simulateur-av';

const SOUSCRIPTION = '/souscrire?produit=AV';

export const FREQUENCES: { code: Frequence; libelle: string }[] = [
  { code: 'AUCUNE', libelle: 'Aucune' },
  { code: 'MENSUELLE', libelle: 'Mensuelle' },
  { code: 'TRIMESTRIELLE', libelle: 'Trimestrielle' },
];

// CU-548 (AV-18) et CU-549 (AV-19) : simulateur d'assurance vie, un seul composant pour deux entrées (BA, 17/12/2026) :
// /simulateur-assurance-vie pour un visiteur sans session (carte de la landing page), et la même adresse dans l'espace
// (rubrique Simulateurs, lien « Simuler » de Découvrir l'assurance vie), dans le gabarit de l'espace. CU-708 : comparaison
// avec les frais d'une autre banque, calcul au clic sur « Simuler » (PageSimulateur).
@Component({
  selector: 'app-simulateur-av-page',
  imports: [ComparaisonOffres, EntetePublique, ErreurChamp, GraphiqueCapital, SaisieChiffres],
  templateUrl: './simulateur-av-page.html',
  styles: [STYLE_SIMULATEUR, STYLE_COMPARAISON],
})
export class SimulateurAvPage extends PageSimulateur<HypothesesAv, DemandeAv, ResultatAv> {
  protected override readonly service = inject(SimulateurAvService);
  protected readonly frequences = FREQUENCES;
  protected readonly id = idErreur;

  protected readonly versementInitial = signal('');
  protected readonly versementProgramme = signal('');
  protected readonly frequence = signal<Frequence>('AUCUNE');
  protected readonly duree = signal('');
  protected readonly couple = signal(false);

  protected readonly partFondsEuros = computed(() =>
    this.mode() === 'LIBRE' ? this.partLibre() : (this.gestion()?.partFondsEurosPct ?? 0));

  protected override readonly erreurs = computed<Record<string, string>>(() => {
    const l = this.hypotheses()?.limites;
    if (!l) {
      return {};
    }
    const e = this.erreursTaux();
    const initial = lireMontant(this.versementInitial());
    if (!(initial >= l.versementInitialMin)) {
      e['versementInitial'] = `Le versement initial doit être d’au moins ${euros(l.versementInitialMin)}.`;
    } else if (initial > l.versementMax) {
      e['versementInitial'] = `Le versement initial ne doit pas dépasser ${euros(l.versementMax)}.`;
    }
    const programme = lireMontant(this.versementProgramme());
    if (this.frequence() !== 'AUCUNE' && !(programme > 0)) {
      e['versementProgramme'] = 'Saisissez un versement programmé supérieur à 0 €, ou choisissez « Aucune ».';
    } else if (this.frequence() !== 'AUCUNE' && programme > l.versementMax) {
      e['versementProgramme'] = `Le versement programmé ne doit pas dépasser ${euros(l.versementMax)}.`;
    }
    const duree = Number(this.duree() || Number.NaN);
    if (!(duree >= l.dureeMinAns && duree <= l.dureeMaxAns)) {
      e['dureeAns'] = `La durée doit être comprise entre ${l.dureeMinAns} et ${l.dureeMaxAns} ans.`;
    }
    return e;
  });

  protected override readonly demande = computed<DemandeAv | null>(() => {
    if (!this.hypotheses() || Object.keys(this.erreurs()).length) {
      return null;
    }
    const libre = this.mode() === 'LIBRE';
    return {
      versementInitial: lireMontant(this.versementInitial()),
      versementProgramme: this.frequence() === 'AUCUNE' ? 0 : lireMontant(this.versementProgramme()),
      frequence: this.frequence(),
      dureeAns: Number(this.duree()),
      profil: libre ? null : (this.mode() as ProfilGestion),
      partFondsEurosPct: libre ? this.partLibre() : null,
      ...this.lireTaux(),
      couple: this.couple(),
    };
  });

  protected readonly lignes = computed<LigneComparaison[]>(() => {
    const c = this.comparaison();
    if (!c) {
      return [];
    }
    const { avecVosValeurs: vous, avecNosFrais: nous } = c;
    const ans = vous.sortie.ancienneteAns;
    return [
      { cle: 'capital', libelle: `Capital estimé dans ${ans} an${ans > 1 ? 's' : ''}`, vous: vous.capital, nous: nous.capital },
      { cle: 'verse', libelle: 'Versements cumulés', vous: vous.versementsCumules, nous: nous.versementsCumules },
      { cle: 'investi', libelle: 'Montant investi', vous: vous.montantInvesti, nous: nous.montantInvesti },
      { cle: 'frais', libelle: 'Frais estimés (gestion et versement)', vous: vous.fraisEstimes, nous: nous.fraisEstimes },
      { cle: 'capital-net', libelle: 'Capital net après impôt', vous: vous.sortie.capitalNet, nous: nous.sortie.capitalNet },
    ];
  });

  constructor() {
    super();
    this.charger();
  }

  /** Scénario 6, CU-708 : versements, fréquence et durée gardés dans ce navigateur, puis connexion et souscription. */
  protected ouvrir(): void {
    const d = this.demande();
    if (d) {
      garderSimulation({ versementInitial: d.versementInitial, versementProgramme: d.versementProgramme, frequence: d.frequence, dureeAns: d.dureeAns });
      this.allerSouscrire(SOUSCRIPTION);
    }
  }
}
