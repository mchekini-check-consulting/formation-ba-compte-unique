import { HttpErrorResponse } from '@angular/common/http';
import { NgTemplateOutlet } from '@angular/common';
import { Component, ElementRef, Injector, afterNextRender, computed, inject, signal } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { Observable, catchError, concat, map, of, switchMap, timer } from 'rxjs';
import { BoutonFicheAssurance } from '../fiche-assurance/bouton-fiche-assurance';
import { eurosAuCentime, pourcentage } from '../livret-a/parametres';
import { ErreurChamp, idErreur } from '../pedagogie/erreur-champ';
import { EntetePublique } from '../simulateurs/entete-publique';
import { STYLE_SIMULATEUR } from '../simulateurs/style-simulateur';
import { lireMontant } from '../souscription/souscription-page';
import { AchatImmo, DemandeImmo, EstimationNotaire, Garantie, HypothesesImmo, NatureLogement, ResultatImmo, SimulateurImmoService, TypeBien, UsageBien } from './simulateur-immo';

const CHARGEMENT_IMPOSSIBLE = 'Le simulateur n’a pas pu être chargé. Réessayez.';
const CALCUL_IMPOSSIBLE = 'La simulation n’a pas pu être calculée. Réessayez dans un instant.';
const ESTIMATION_IMPOSSIBLE = 'L’estimation n’a pas pu être calculée. Réessayez plus tard, ou saisissez le montant de votre notaire.';
const NOTAIRE_A_SAISIR = 'Indiquez le montant donné par votre notaire, ou revenez à l’estimation';
/** Attente après la dernière frappe avant d'estimer les frais de notaire. */
const ATTENTE_MS = 300;
const MONTANT_INVALIDE = 'Indiquez un montant en euros, par exemple 15 000 ou 15 000,50';

export const BIENS: { code: TypeBien; libelle: string }[] = [
  { code: 'ANCIEN', libelle: 'Bien ancien' },
  { code: 'NEUF', libelle: 'Bien neuf' },
  { code: 'CONSTRUCTION', libelle: 'Construction' },
];
export const USAGES: { code: UsageBien; libelle: string }[] = [
  { code: 'RESIDENCE_PRINCIPALE', libelle: 'Ma résidence principale' },
  { code: 'RESIDENCE_SECONDAIRE', libelle: 'Ma résidence secondaire' },
  { code: 'LOCATION', libelle: 'Un logement à louer' },
];
export const NATURES: { code: NatureLogement; libelle: string }[] = [
  { code: 'LOYER', libelle: 'Un loyer' },
  { code: 'PRET_GARDE', libelle: 'Un prêt que je garde' },
  { code: 'PRET_SOLDE', libelle: 'Un prêt qui sera soldé' },
];

/** Même présentation pour les deux garanties ; aucune n'est recommandée. */
export const GARANTIES: { code: Garantie; libelle: string; phrase: string; ensuite: string }[] = [
  { code: 'CAUTION', libelle: 'Caution', phrase: 'Un organisme paie la banque si vous ne remboursez plus, puis vous réclame la somme.', ensuite: 'La part rendue n’est pas déduite du TAEG.' },
  { code: 'HYPOTHEQUE', libelle: 'Hypothèque', phrase: 'La banque peut faire vendre le logement si vous ne remboursez plus.', ensuite: 'Des frais s’ajoutent si vous revendez le logement avant la fin du prêt.' },
];

/** Champs en euros, dans l'ordre de l'écran. */
const MONTANTS = ['prix', 'travaux', 'fraisAgence', 'fraisNotaire', 'apport', 'revenus', 'creditsGardes', 'logement'] as const;
type Champ = (typeof MONTANTS)[number] | 'dureeAns' | 'departement';

type EtatEstimation = { etat: 'vide' | 'calcul' } | { etat: 'estimee'; frais: EstimationNotaire } | { etat: 'impossible'; message: string };

const sansAccents = (texte: string): string => texte.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase().replace(/[^a-z0-9]+/g, ' ').trim();

// CU-589 : /simulateur-credit-immobilier, pour une visiteuse (en-tête public) et dans l'espace de la cliente. Calcul au
// clic sur « Simuler » seulement : chaque simulation d'une cliente est enregistrée. Une saisie modifiée efface le résultat.
@Component({
  selector: 'app-simulateur-immo-page',
  imports: [BoutonFicheAssurance, EntetePublique, ErreurChamp, NgTemplateOutlet],
  templateUrl: './simulateur-immo-page.html',
  styles: STYLE_SIMULATEUR + `
    .comparaison { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 190px), 1fr)); gap: 12px; }
    .garantie { min-width: 0; display: grid; gap: 8px; align-content: start; border: 1px solid #e5eaf3; border-radius: 12px; padding: 12px 14px; }
    .garantie h3 { margin: 0; font-size: 16px; } .garantie p { margin: 0; } .garantie dl { grid-template-columns: minmax(0, 1fr); gap: 2px; } .garantie dd { margin-bottom: 6px; }
  `,
})
export class SimulateurImmoPage {
  private readonly service = inject(SimulateurImmoService);
  private readonly hote = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  protected readonly dansEspace = inject(ActivatedRoute).snapshot.data['dansEspace'] === true;
  protected readonly biens = BIENS;
  protected readonly usages = USAGES;
  protected readonly natures = NATURES;
  protected readonly garanties = GARANTIES;
  protected readonly euros = eurosAuCentime;
  protected readonly taux = pourcentage;
  protected readonly id = idErreur;
  /** Taux de taxes jamais arrondi : « 6,3185 % ». */
  protected readonly tauxExact = (t: number) => `${String(t).replace('.', ',')} %`;
  protected readonly texteGarantie = (code: Garantie) => GARANTIES.find((g) => g.code === code)!;

  protected readonly chargement = signal(true);
  protected readonly hypotheses = signal<HypothesesImmo | null>(null);
  protected readonly calcul = signal(false);
  protected readonly resultat = signal<ResultatImmo | null>(null);
  protected readonly erreurs = signal<Record<string, string>>({});
  /** Prêt non proposé, simulateur indisponible ou trop de demandes. */
  protected readonly message = signal('');
  protected readonly nonPropose = signal(false);

  protected readonly typeBien = signal<TypeBien | null>(null);
  protected readonly usage = signal<UsageBien | null>(null);
  protected readonly nature = signal<NatureLogement | null>(null);
  protected readonly proprietaireRecent = signal<boolean | null>(null);
  protected readonly garantie = signal<Garantie>('CAUTION');
  /** La cliente a remplacé l'estimation par le montant de son notaire. */
  protected readonly notaireRemplace = signal(false);
  /** Le logement a changé depuis la saisie de ce montant : il est gardé, avec un rappel. */
  protected readonly notaireARevoir = signal(false);
  protected readonly saisies = signal<Record<Champ, string>>({
    prix: '', travaux: '', fraisAgence: '', fraisNotaire: '', apport: '', dureeAns: '', departement: '', revenus: '', creditsGardes: '', logement: '',
  });

  /** Un montant de logement est déclaré : loyer ou crédit immobilier, à préciser par la cliente (jamais deviné). */
  protected readonly logementDeclare = computed(() => (this.hypotheses()?.declaration?.logement ?? 0) > 0);
  /** Montant saisi, repris dans la question ; vide, à 0 € ou illisible : pas de question (la réponse déjà donnée est gardée). */
  protected readonly logementAPreciser = computed(() => {
    const logement = this.logementDeclare() ? (this.montant('logement') ?? 0) : 0;
    return logement > 0 ? logement : null;
  });

  /** Département choisi par son numéro, son nom, ou les deux (proposition de la liste) ; null s'il n'est pas reconnu. */
  protected readonly departement = computed(() => {
    const saisi = sansAccents(this.saisies().departement);
    const trouve = this.hypotheses()?.departements.find((d) => [d.code, d.nom, `${d.code} ${d.nom}`].some((t) => sansAccents(t) === saisi));
    return trouve?.code ?? null;
  });

  protected readonly premierAchatPossible = computed(() => this.typeBien() === 'ANCIEN' && this.usage() === 'RESIDENCE_PRINCIPALE');

  /** Logement à estimer ; null tant qu'une information manque, et toujours pour une construction. */
  private readonly achat = computed<AchatImmo | null>(() => {
    const [typeBien, prix, departement] = [this.typeBien(), this.montant('prix'), this.departement()];
    if (!typeBien || typeBien === 'CONSTRUCTION' || !prix || (typeBien === 'ANCIEN' && !departement)) {
      return null;
    }
    return { typeBien, usage: this.usage(), prix, departement: typeBien === 'ANCIEN' ? departement : null, proprietaireRecent: this.reponseProprietaire() };
  }, { equal: (a, b) => JSON.stringify(a) === JSON.stringify(b) });

  /** Une estimation qui ne correspond plus à la saisie disparaît tout de suite ; la suivante attend la fin de la frappe. */
  protected readonly estimation = toSignal(toObservable(this.achat).pipe(switchMap((achat) => (achat ? this.estimer(achat) : of<EtatEstimation>({ etat: 'vide' })))), {
    initialValue: { etat: 'vide' } as EtatEstimation,
  });

  /** Construction, montant du notaire, ou estimation impossible : la cliente saisit les frais. */
  protected readonly notaireSaisi = computed(() => this.typeBien() === 'CONSTRUCTION' || this.notaireRemplace() || this.estimation().etat === 'impossible');

  /** Prix + travaux + frais - apport ; vide tant que le prix ou les frais de notaire manquent, ou qu'un montant est illisible. */
  protected readonly montantDuPret = computed(() => {
    const [prix, travaux, agence, apport] = (['prix', 'travaux', 'fraisAgence', 'apport'] as const).map((c) => this.montant(c) ?? 0);
    const e = this.estimation();
    const notaire = this.notaireSaisi() ? this.montant('fraisNotaire') : e.etat === 'estimee' ? e.frais.total : null;
    const montant = prix + travaux + agence + (notaire ?? 0) - apport;
    return notaire !== null && prix > 0 && montant > 0 ? montant : null;
  });

  constructor() {
    this.charger();
  }

  protected charger(): void {
    this.chargement.set(true);
    this.message.set('');
    this.service.hypotheses(this.dansEspace).subscribe({
      next: (h) => {
        this.hypotheses.set(h);
        const d = h.declaration;
        if (d) {
          const texte = (n: number) => String(n).replace('.', ',');
          this.saisies.update((s) => ({ ...s, revenus: texte(d.revenus), creditsGardes: texte(d.creditsGardes), logement: d.logement > 0 ? texte(d.logement) : '' }));
        }
        this.chargement.set(false);
      },
      error: (refus: HttpErrorResponse) => {
        this.message.set(refus.error?.message ?? CHARGEMENT_IMPOSSIBLE);
        this.chargement.set(false);
      },
    });
  }

  protected saisir(champ: Champ, event: Event): void {
    this.saisies.update((s) => ({ ...s, [champ]: (event.target as HTMLInputElement).value }));
    if (champ === 'fraisNotaire') {
      this.notaireRemplace.set(true);
      this.notaireARevoir.set(false);
    } else if (champ === 'prix' || champ === 'departement') {
      this.logementModifie();
    }
    this.modifier();
  }

  protected choisirBien(code: string): void {
    this.typeBien.set((code || null) as TypeBien | null);
    this.logementModifie();
    this.modifier();
  }

  protected saisirNotaire(): void {
    this.notaireRemplace.set(true);
    this.modifier();
    this.viser('#fraisNotaire');
  }

  protected revenirEstimation(): void {
    this.saisies.update((s) => ({ ...s, fraisNotaire: '' }));
    this.notaireRemplace.set(false);
    this.notaireARevoir.set(false);
    this.modifier();
    this.viser('[data-test="saisir-notaire"]');
  }

  /** Une réponse ou un montant change : le résultat affiché ne correspond plus à la saisie. */
  protected modifier(): void {
    this.resultat.set(null);
    this.erreurs.set({});
    this.message.set('');
    this.nonPropose.set(false);
  }

  protected simuler(event: Event): void {
    event.preventDefault();
    if (this.calcul()) {
      return;
    }
    this.modifier();
    // Un montant illisible part négatif : le serveur refuse sans calculer, avec les erreurs de tous les autres champs.
    const illisibles: Record<string, string> = Object.fromEntries(MONTANTS.filter((c) => Number.isNaN(this.montant(c))).map((c) => [c, MONTANT_INVALIDE]));
    if (!this.notaireSaisi()) {
      delete illisibles['fraisNotaire'];
    } else if (this.notaireRemplace() && this.typeBien() !== 'CONSTRUCTION' && this.montant('fraisNotaire') === null) {
      illisibles['fraisNotaire'] = NOTAIRE_A_SAISIR;
    }
    const envoye = (c: (typeof MONTANTS)[number]) => (illisibles[c] ? -1 : this.montant(c));
    const duree = Number(this.saisies().dureeAns.trim().replace(',', '.') || Number.NaN);
    const demande: DemandeImmo = {
      projet: {
        typeBien: this.typeBien(), usage: this.usage(), prix: envoye('prix'), travaux: envoye('travaux'), fraisAgence: envoye('fraisAgence'),
        fraisNotaire: this.notaireSaisi() ? envoye('fraisNotaire') : null, departement: this.departementEnvoye(),
        proprietaireRecent: this.reponseProprietaire(), apport: envoye('apport'),
      },
      dureeAns: Number.isFinite(duree) ? duree : null,
      charges: {
        revenus: envoye('revenus'), creditsGardes: envoye('creditsGardes'), logement: envoye('logement'),
        nature: this.logementDeclare() ? this.nature() : 'LOYER',
      },
      garantie: this.garantie(),
    };
    this.calcul.set(true);
    this.service.simuler(demande, this.dansEspace).subscribe({
      next: (r) => {
        this.calcul.set(false);
        this.resultat.set(r);
        this.viser('[data-test="resultat"] h2');
      },
      error: (refus: HttpErrorResponse) => {
        this.calcul.set(false);
        const champs = { ...refus.error?.champs, ...illisibles };
        if (Object.keys(champs).length) {
          this.refuser(champs);
        } else {
          this.nonPropose.set(refus.status === 422);
          this.message.set(refus.error?.message ?? CALCUL_IMPOSSIBLE);
        }
      },
    });
  }

  private estimer(achat: AchatImmo): Observable<EtatEstimation> {
    const demande = timer(ATTENTE_MS).pipe(
      switchMap(() => this.service.estimerFraisNotaire(achat)),
      map((frais): EtatEstimation => ({ etat: 'estimee', frais })),
      catchError((refus: HttpErrorResponse) =>
        // 400 : saisie à corriger, signalée sous son champ au clic sur « Simuler ».
        of<EtatEstimation>(refus.status === 400 ? { etat: 'vide' } : { etat: 'impossible', message: refus.error?.message ?? ESTIMATION_IMPOSSIBLE }),
      ),
    );
    return concat(of<EtatEstimation>({ etat: 'calcul' }), demande);
  }

  private logementModifie(): void {
    this.notaireARevoir.set(this.saisies().fraisNotaire.trim() !== '');
  }

  private reponseProprietaire(): boolean | null {
    return this.premierAchatPossible() ? this.proprietaireRecent() : null;
  }

  /** Une saisie non reconnue part telle quelle : le serveur la refuse sous son champ. */
  private departementEnvoye(): string | null {
    return this.typeBien() === 'ANCIEN' ? (this.departement() ?? (this.saisies().departement.trim() || null)) : null;
  }

  /** null : champ vide ; NaN : saisie illisible ou négative. */
  private montant(champ: (typeof MONTANTS)[number]): number | null {
    const saisie = this.saisies()[champ];
    return saisie.trim() ? lireMontant(saisie) : null;
  }

  private refuser(champs: Record<string, string>): void {
    this.erreurs.set(champs);
    this.viser('[aria-invalid="true"]');
  }

  private viser(selecteur: string): void {
    afterNextRender(() => this.hote.nativeElement.querySelector<HTMLElement>(selecteur)?.focus(), { injector: this.injector });
  }
}
