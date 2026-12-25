import { Component, ElementRef, Injector, afterNextRender, computed, inject, input, linkedSignal, output } from '@angular/core';
import { dateLongue, eurosAuCentime } from '../livret-a/parametres';
import { ErreurChamp } from '../pedagogie/erreur-champ';
import { STYLE_SIMULATEUR } from '../simulateurs/style-simulateur';
import { ChampChoix, ChampJour, ChampSaisie, DATE_INVALIDE, avec, dateSaisie, illisibles, montantSaisi, saisieModifiee, texteDate } from './champs';
import { texteMontant } from './dossier-immo';
import { CONTRATS, Situation } from './situation';

interface LigneSalaire {
  /** Vide pour un salaire ajouté : le serveur lui en donne un. */
  numero: number | null;
  montant: string;
  contrat: string;
  debut: string;
}

// CU-602, étape 4 : revenus nets par mois, avant impôt. Moyennes et part des loyers comptée : calculées par le serveur.
@Component({
  selector: 'app-etape-revenus',
  imports: [ChampChoix, ChampJour, ChampSaisie, ErreurChamp],
  template: `
    <form (submit)="valider($event)" novalidate data-test="formulaire">
      @if (revenus().declaration.aVerifier) {
        <p class="alerte" data-test="a-verifier">Vous avez rempli cette partie le {{ jour(revenus().declaration.le!) }}, il y a plus de 12 mois. Vérifiez vos réponses avant de les enregistrer.</p>
      } @else if (revenus().declaration.le) {
        <p class="info" data-test="reprise">Réponses reprises de votre déclaration du {{ jour(revenus().declaration.le!) }}. Elles sont communes à tous vos dossiers.</p>
      }
      @if (situation().rappelConso; as r) {
        <div class="info" data-test="rappel-conso">
          <p>Pour rappel, vos montants déclarés pour un crédit à la consommation le {{ jour(r.declareeLe) }} :</p>
          <ul>
            <li>Revenus : {{ euros(r.revenusNets) }} par mois (revenus déclarés après impôt)</li>
            <li>Loyer ou crédit immobilier : {{ euros(r.loyerOuCreditImmobilier) }} par mois</li>
            <li>Crédits en cours : {{ euros(r.creditsEnCours) }} par mois</li>
          </ul>
          <p>Ils ne sont pas repris dans le calcul : complétez le détail ci-dessous.</p>
        </div>
      }
      <p>Indiquez vos montants <strong>nets, avant impôt</strong>. Laissez vide ce qui ne vous concerne pas.</p>
      <h3>Mes salaires</h3>
      @for (s of salaires(); track $index; let i = $index) {
        <fieldset [attr.data-test]="'salaire-' + i">
          <legend>Salaire {{ i + 1 }}</legend>
          <app-champ-saisie [cle]="'salaires-' + i + '-montant'" libelle="Montant net par mois, avant impôt (€)" aide="Sans les primes annuelles." [valeur]="s.montant" [erreur]="erreurs()['salaires-' + i + '-montant']" (changement)="changer(i, 'montant', $event)" />
          <app-champ-choix [cle]="'salaires-' + i + '-contrat'" libelle="Type de contrat" [options]="contrats" [valeur]="s.contrat" [erreur]="erreurs()['salaires-' + i + '-contrat']" (changement)="changer(i, 'contrat', $event)" />
          <app-champ-jour [cle]="'salaires-' + i + '-debut'" libelle="Date de début du contrat" nom="date de début du contrat" [valeur]="s.debut" [erreur]="erreurs()['salaires-' + i + '-debut']" [anneeMin]="situation().annee - 50" [anneeMax]="situation().annee" (changement)="changer(i, 'debut', $event)" />
          <button type="button" class="lien" [attr.data-test]="'retirer-salaire-' + i" (click)="retirer(i)">Retirer ce salaire</button>
        </fieldset>
      }
      <button type="button" class="btn o" data-test="ajouter-salaire" (click)="ajouter()">Ajouter un salaire</button>
      <app-erreur-champ pour="salaires" [message]="erreurs()['salaires']" />

      <fieldset>
        <legend>Mes primes, montant total par année</legend>
        <p class="aide">Nous comptons la moyenne par mois. S’il manque une année, vos primes seront à étudier.</p>
        <div class="ligne">
          @for (a of anneesPrimes(); track a) {
            <app-champ-saisie [cle]="'primes-' + a" [libelle]="a + ' (€)'" [valeur]="primes()[a] ?? ''" [erreur]="erreurs()['primes-' + a]" (changement)="primes.set(avec(primes(), a, $event))" />
          }
        </div>
      </fieldset>
      <fieldset>
        <legend>Mon activité indépendante, revenu net par année</legend>
        <p class="aide">Nous comptons la moyenne par mois. S’il manque une année, ce revenu sera à étudier.</p>
        <div class="ligne">
          @for (a of anneesIndependant(); track a) {
            <app-champ-saisie [cle]="'independant-' + a" [libelle]="a + ' (€)'" [valeur]="independant()[a] ?? ''" [erreur]="erreurs()['independant-' + a]" (changement)="independant.set(avec(independant(), a, $event))" />
          }
        </div>
      </fieldset>
      <app-champ-saisie cle="pensionsRecues" libelle="Pensions reçues, par mois (€)" aide="Retraite, pension alimentaire ou autre pension." [valeur]="pensions()" [erreur]="erreurs()['pensionsRecues']" (changement)="pensions.set($event)" />
      <app-champ-saisie cle="loyersRecus" libelle="Loyers reçus, par mois (€)" aide="Les loyers des logements que vous louez déjà. Une partie seulement est comptée : elle est indiquée dans le récapitulatif." [valeur]="loyers()" [erreur]="erreurs()['loyersRecus']" (changement)="loyers.set($event)" />
      <ng-content />
    </form>
  `,
  styles: STYLE_SIMULATEUR + '.btn { justify-self: start; } .lien { text-align: left; } h3 { margin: 10px 0 0; } p { margin: 0; }',
})
export class EtapeRevenus {
  private readonly hote = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  readonly situation = input.required<Situation>();
  readonly refus = input<Record<string, string>>({});
  readonly enregistrer = output<object>();
  readonly erreurLocale = output<void>();

  protected readonly jour = (date: string) => dateLongue(date.slice(0, 10));
  protected readonly erreurs = linkedSignal(() => this.refus());
  protected readonly revenus = computed(() => this.situation().revenus);
  protected readonly contrats = CONTRATS;
  protected readonly avec = avec;
  protected readonly euros = eurosAuCentime;
  protected readonly salaires = linkedSignal<LigneSalaire[]>(() => this.revenus().salaires.map((s) => ({ numero: s.numero, montant: texteMontant(s.montant), contrat: s.contrat, debut: texteDate(s.debut) })));
  protected readonly primes = linkedSignal(() => this.textes(this.revenus().primes));
  protected readonly independant = linkedSignal(() => this.textes(this.revenus().independant));
  protected readonly pensions = linkedSignal(() => texteMontant(this.revenus().pensionsRecues));
  protected readonly loyers = linkedSignal(() => texteMontant(this.revenus().loyersRecus));
  protected readonly anneesPrimes = computed(() => this.annees(2));
  protected readonly anneesIndependant = computed(() => this.annees(3));
  readonly modifiee = saisieModifiee(() => this.situation(), () => [
    this.salaires(), this.pensions(), this.loyers(),
    this.anneesPrimes().map((a) => this.primes()[a] ?? ''), this.anneesIndependant().map((a) => this.independant()[a] ?? ''),
  ]);

  protected changer(i: number, champ: Exclude<keyof LigneSalaire, 'numero'>, valeur: string): void {
    this.salaires.update((l) => l.map((s, n) => (n === i ? { ...s, [champ]: valeur } : s)));
  }

  protected ajouter(): void {
    this.salaires.update((l) => [...l, { numero: null, montant: '', contrat: '', debut: '' }]);
    this.viser(`salaires-${this.salaires().length - 1}-montant`);
  }

  protected retirer(i: number): void {
    this.salaires.update((l) => l.filter((_, n) => n !== i));
    this.viser('ajouter-salaire');
  }

  protected valider(event: Event): void {
    event.preventDefault();
    const salaires = this.salaires().map((s) => ({ numero: s.numero, montant: montantSaisi(s.montant), contrat: s.contrat || null, debut: dateSaisie(s.debut) }));
    const primes = this.montants(this.primes(), this.anneesPrimes());
    const independant = this.montants(this.independant(), this.anneesIndependant());
    const [pensionsRecues, loyersRecus] = [montantSaisi(this.pensions()), montantSaisi(this.loyers())];
    const erreurs = illisibles({
      ...Object.fromEntries(salaires.map((s, i) => [`salaires-${i}-montant`, s.montant])),
      ...Object.fromEntries(Object.entries(primes).map(([a, m]) => [`primes-${a}`, m])),
      ...Object.fromEntries(Object.entries(independant).map(([a, m]) => [`independant-${a}`, m])),
      pensionsRecues, loyersRecus,
    });
    salaires.forEach((s, i) => {
      if (s.debut === '') {
        erreurs[`salaires-${i}-debut`] = DATE_INVALIDE;
      }
    });
    this.envoyer(erreurs, () => ({ salaires, primes, independant, pensionsRecues, loyersRecus }));
  }

  /** Les dernières années terminées, de la plus récente à la plus ancienne. */
  private annees(nombre: number): number[] {
    return Array.from({ length: nombre }, (_, i) => this.situation().annee - 1 - i);
  }

  private textes(montants: Record<string, number>): Record<string, string> {
    return Object.fromEntries(Object.entries(montants).map(([a, m]) => [a, texteMontant(m)]));
  }

  private montants(textes: Record<string, string>, annees: number[]): Record<string, number | null> {
    return Object.fromEntries(annees.map((a) => [a, montantSaisi(textes[a] ?? '')]));
  }

  private envoyer(erreurs: Record<string, string>, saisie: () => object): void {
    this.erreurs.set(erreurs);
    if (Object.keys(erreurs).length) {
      this.erreurLocale.emit();
    } else {
      this.enregistrer.emit(saisie());
    }
  }

  /** Une ligne ajoutée ou retirée : les erreurs, rangées par numéro de ligne, ne correspondent plus. */
  private viser(id: string): void {
    this.erreurs.set({});
    afterNextRender(() => this.hote.nativeElement.querySelector<HTMLElement>(`[data-test="${id}"]`)?.focus(), { injector: this.injector });
  }
}
