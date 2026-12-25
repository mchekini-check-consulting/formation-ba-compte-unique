import { UsageBien } from '../simulateur-immo/simulateur-immo';
import { Dossier, NatureBien } from './dossier-immo';

// CU-605 : plan de financement, calculé par le serveur aux taux du jour.

export interface ContenuPlan {
  natureBien: NatureBien;
  usage: UsageBien;
  prix: number;
  travaux: number;
  fraisAgence: number;
  fraisNotaire: number;
  /** Total des quatre coûts, égal à l'apport plus le prêt. */
  coutProjet: number;
  apport: number;
  montant: number;
  dureeAns: number;
  decalageMois: number;
  jourPrelevement: number | null;
  /** Vide sans décalage. */
  mensualitePendant: number | null;
  mensualite: number;
  coutTotal: number;
  taegPct: number;
  tauxNominalPct: number;
  /** Coût de l'assurance, par mois, et sa part dans le TAEG. */
  assuranceMensuelle: number;
  tauxAnnuelAssurancePct: number;
  garantiePct: number;
  tauxUsurePct: number;
  fraisDossier: number;
  fraisGarantie: number;
  /** Apport, frais de dossier et garantie. */
  aPrevoir: number;
}

export interface Plan {
  /** Raison si le plan ne peut être ni changé ni validé. */
  lecture: string | null;
  /** Vide si « indisponible » donne une raison. */
  plan: ContenuPlan | null;
  indisponible: string | null;
  decalagePossible: boolean;
  /** Décalage choisi que le projet ne permet plus, 0 sinon. */
  decalageRetire: number;
  effetDecalage: { cout: number; tauxPlusEleve: boolean } | null;
  durees: { dureeAns: number; mensualitePendant: number | null; mensualite: number; coutTotal: number; taegPct: number; choisie: boolean; depasseUsure: boolean }[];
  tauxEffortPct: number | null;
  effortACalculer: string | null;
  messageEffort: string | null;
  messageUsure: string | null;
  messageEpargne: string | null;
  /** aRevalider : raisons, vide si le plan est toujours « Validé ». */
  valide: { le: string; contenu: ContenuPlan; aRevalider: string[] } | null;
}

export interface EnsemblePlan {
  dossier: Dossier;
  plan: Plan;
}

export interface ChoixPlan {
  dureeAns: number | null;
  decalageMois: number | null;
  jourPrelevement: number | null;
}
