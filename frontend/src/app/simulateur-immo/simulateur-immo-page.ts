import { HttpErrorResponse } from '@angular/common/http';
import { NgTemplateOutlet } from '@angular/common';
import { Component, ElementRef, Injector, afterNextRender, computed, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { eurosAuCentime, pourcentage } from '../livret-a/parametres';
import { ErreurChamp, idErreur } from '../pedagogie/erreur-champ';
import { EntetePublique } from '../simulateurs/entete-publique';
import { STYLE_SIMULATEUR } from '../simulateurs/style-simulateur';
import { lireMontant } from '../souscription/souscription-page';
import { DemandeImmo, HypothesesImmo, NatureLogement, ResultatImmo, SimulateurImmoService, TypeBien, UsageBien } from './simulateur-immo';

const CHARGEMENT_IMPOSSIBLE = 'Le simulateur n’a pas pu être chargé. Réessayez.';
const CALCUL_IMPOSSIBLE = 'La simulation n’a pas pu être calculée. Réessayez dans un instant.';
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

/** Champs en euros, dans l'ordre de l'écran. */
const MONTANTS = ['prix', 'travaux', 'frais', 'apport', 'revenus', 'creditsGardes', 'logement'] as const;
type Champ = (typeof MONTANTS)[number] | 'dureeAns';

// CU-589 : /simulateur-credit-immobilier, pour une visiteuse (en-tête public) et dans l'espace de la cliente. Calcul au
// clic sur « Simuler » seulement : chaque simulation d'une cliente est enregistrée. Une saisie modifiée efface le résultat.
@Component({
  selector: 'app-simulateur-immo-page',
  imports: [EntetePublique, ErreurChamp, NgTemplateOutlet],
  templateUrl: './simulateur-immo-page.html',
  styles: STYLE_SIMULATEUR,
})
export class SimulateurImmoPage {
  private readonly service = inject(SimulateurImmoService);
  private readonly hote = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  protected readonly dansEspace = inject(ActivatedRoute).snapshot.data['dansEspace'] === true;
  protected readonly biens = BIENS;
  protected readonly usages = USAGES;
  protected readonly natures = NATURES;
  protected readonly euros = eurosAuCentime;
  protected readonly taux = pourcentage;
  protected readonly id = idErreur;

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
  protected readonly saisies = signal<Record<Champ, string>>({
    prix: '', travaux: '', frais: '', apport: '', dureeAns: '', revenus: '', creditsGardes: '', logement: '',
  });

  /** Un montant de logement est déclaré : loyer ou crédit immobilier, à préciser par la cliente (jamais deviné). */
  protected readonly logementDeclare = computed(() => (this.hypotheses()?.declaration?.logement ?? 0) > 0);
  /** Montant saisi, repris dans la question ; vide, à 0 € ou illisible : pas de question (la réponse déjà donnée est gardée). */
  protected readonly logementAPreciser = computed(() => {
    const logement = this.logementDeclare() ? (this.montant('logement') ?? 0) : 0;
    return logement > 0 ? logement : null;
  });

  /** Prix + travaux + frais - apport ; vide tant que le prix manque ou qu'un montant est illisible. */
  protected readonly montantDuPret = computed(() => {
    const [prix, travaux, frais, apport] = (['prix', 'travaux', 'frais', 'apport'] as const).map((c) => this.montant(c) ?? 0);
    const montant = prix + travaux + frais - apport;
    return prix > 0 && montant > 0 ? montant : null;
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
    this.modifier();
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
    const illisibles = Object.fromEntries(MONTANTS.filter((c) => Number.isNaN(this.montant(c))).map((c) => [c, MONTANT_INVALIDE]));
    const envoye = (c: (typeof MONTANTS)[number]) => (illisibles[c] ? -1 : this.montant(c));
    const duree = Number(this.saisies().dureeAns.trim().replace(',', '.') || Number.NaN);
    const demande: DemandeImmo = {
      projet: { typeBien: this.typeBien(), usage: this.usage(), prix: envoye('prix'), travaux: envoye('travaux'), frais: envoye('frais'), apport: envoye('apport') },
      dureeAns: Number.isFinite(duree) ? duree : null,
      charges: {
        revenus: envoye('revenus'), creditsGardes: envoye('creditsGardes'), logement: envoye('logement'),
        nature: this.logementDeclare() ? this.nature() : 'LOYER',
      },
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
