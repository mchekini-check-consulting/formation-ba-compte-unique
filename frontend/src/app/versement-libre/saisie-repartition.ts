import { Component, Signal, computed, input, signal } from '@angular/core';
import { lireMontant } from '../souscription/souscription';
import { montant } from '../suivi/suivi';
import { SupportEligible } from '../supports/supports';
import { Choix, FONDS_EUROS, LigneCalculee, MESSAGE_FONDS_EUROS, Saisie, calculer, convertir, messageMinimumActuelle, selonParts } from './repartition';
import { DemandeRepartition, RepartitionLibre } from './versement-libre';

const LIBELLES_CHOIX: Record<Choix, string> = {
  FONDS_EUROS: 'Fonds en euros',
  ACTUELLE: 'Selon ma répartition actuelle',
  NOUVELLE: 'Nouvelle répartition',
};

/** Une ligne de la nouvelle répartition, telle que saisie. */
interface LigneSaisie {
  codeSupport: string;
  valeur: string;
}

/**
 * GL-01 (CU-525) : répartition en cours de saisie, partagée par le versement libre et la souscription (CU-528). Gardée
 * par la page, pour survivre au passage d'une étape à l'autre. Le serveur refait le calcul et fait foi.
 */
export class Repartition {
  readonly choixSaisi = signal<Choix | null>(null);
  readonly saisieRepartition = signal<Saisie>('POURCENTAGE');
  readonly lignes = signal<LigneSaisie[]>([{ codeSupport: FONDS_EUROS, valeur: '' }]);

  /** Montants de la répartition actuelle pour le montant saisi (vide tant que le montant n'est pas valable). */
  readonly montantsActuels = computed(() => {
    const e = this.regles();
    const total = this.montant();
    if (!e || !e.actuelle.length || total === null) {
      return [] as number[];
    }
    return selonParts(total, e.actuelle.map((l) => l.codeSupport), e.actuelle.map((l) => l.partPct)).map((l) => l.montant);
  });
  /** Pourquoi « Selon ma répartition actuelle » n'est pas proposée : support retiré ou inadapté, ou ligne sous le minimum. */
  readonly messageActuelle = computed(() => {
    const e = this.regles();
    if (!e || !e.actuelle.length) {
      return '';
    }
    if (e.actuelleIndisponible) {
      return e.actuelleIndisponible;
    }
    return this.montantsActuels().some((m) => Math.round(m * 100) < Math.round(e.minimumParSupport * 100)) ? messageMinimumActuelle(e.minimumParSupport) : '';
  });
  readonly choixPossibles = computed<Choix[]>(() => {
    const e = this.regles();
    if (!e || !e.profilValide) {
      return ['FONDS_EUROS'];
    }
    if (!e.actuelle.length) {
      return ['FONDS_EUROS', 'NOUVELLE'];
    }
    if (e.actuelleIndisponible) {
      // CU-567 (PO 22/12/2026) : support retiré ou inadapté, le fonds en euros est aussi proposé.
      return ['NOUVELLE', 'FONDS_EUROS'];
    }
    return this.messageActuelle() ? ['NOUVELLE'] : ['ACTUELLE', 'NOUVELLE'];
  });
  /** Choix de la cliente s'il est encore possible, sinon le premier proposé (actuelle, ou fonds en euros par défaut). */
  readonly choix = computed<Choix>(() => {
    const saisi = this.choixSaisi();
    return saisi && this.choixPossibles().includes(saisi) ? saisi : this.choixPossibles()[0];
  });
  readonly calcul = computed<{ lignes: LigneCalculee[]; erreur: string }>(() => {
    const e = this.regles();
    const total = this.montant();
    if (!e || this.choix() !== 'NOUVELLE' || total === null) {
      return { lignes: [], erreur: '' };
    }
    const lignes = this.lignes();
    return calculer(total, this.saisieRepartition(), lignes.map((l) => l.codeSupport), lignes.map((l) => lireMontant(l.valeur)), e.minimumParSupport);
  });
  /** Message sous la nouvelle répartition, dès que toutes les lignes ont une valeur (pas pendant la saisie). */
  readonly messageRepartition = computed(() =>
    this.lignes().every((l) => l.valeur.trim() !== '') ? this.calcul().erreur : '',
  );
  /** Faux tant que la nouvelle répartition est incomplète ou fausse (total, minimum). */
  readonly valide = computed(() => this.choix() !== 'NOUVELLE' || (this.calcul().lignes.length > 0 && this.calcul().erreur === ''));

  constructor(private readonly montant: Signal<number | null>, readonly regles: Signal<RepartitionLibre | null>) {}

  /** Reprend un choix déjà enregistré. */
  reprendre(demande: DemandeRepartition): void {
    this.choixSaisi.set(demande.choix);
    if (demande.lignes) {
      this.saisieRepartition.set(demande.saisie ?? 'POURCENTAGE');
      this.lignes.set(demande.lignes.map((l) => ({ codeSupport: l.codeSupport, valeur: l.valeur.toFixed(2).replace('.', ',') })));
    }
  }

  changerLigne(index: number, champ: keyof LigneSaisie, valeur: string): void {
    this.lignes.update((lignes) => lignes.map((l, i) => (i === index ? { ...l, [champ]: valeur } : l)));
  }

  /** CU-567 : vide les supports qui ne sont plus proposés ; les parts saisies restent. */
  viderSupportsAbsents(supports: SupportEligible[]): void {
    const proposes = new Set([FONDS_EUROS, ...supports.map((s) => s.codeIsin)]);
    this.lignes.update((lignes) => lignes.map((l) => (proposes.has(l.codeSupport) ? l : { ...l, codeSupport: '' })));
  }

  ajouterLigne(): void {
    this.lignes.update((lignes) => [...lignes, { codeSupport: '', valeur: '' }]);
  }

  retirerLigne(index: number): void {
    this.lignes.update((lignes) => lignes.filter((_, i) => i !== index));
  }

  /** Bascule % ↔ € : les valeurs déjà saisies sont converties pour le montant versé (vidées si le montant manque). */
  basculer(vers: Saisie): void {
    if (vers === this.saisieRepartition()) {
      return;
    }
    const lignes = this.lignes();
    const nombres = lignes.map((l) => (l.valeur.trim() === '' ? Number.NaN : lireMontant(l.valeur)));
    const converties = nombres.every((n) => Number.isNaN(n))
      ? nombres
      : convertir(this.montant() ?? Number.NaN, vers, lignes.map((l) => l.codeSupport), nombres);
    this.saisieRepartition.set(vers);
    this.lignes.set(lignes.map((l, i) => ({ ...l, valeur: Number.isNaN(converties[i]) ? '' : converties[i].toFixed(2).replace('.', ',') })));
  }

  /** Choix envoyé au serveur, qui refait le calcul. */
  demande(): DemandeRepartition {
    const choix = this.choix();
    if (choix !== 'NOUVELLE') {
      return { choix, saisie: null, lignes: null };
    }
    return {
      choix,
      saisie: this.saisieRepartition(),
      lignes: this.lignes().map((l) => ({ codeSupport: l.codeSupport, valeur: lireMontant(l.valeur) })),
    };
  }
}

@Component({
  selector: 'app-saisie-repartition',
  template: `
    @for (c of etat().choixPossibles(); track c) {
      <label class="choix"><input type="radio" name="choix" [attr.data-test]="'choix-' + c" [checked]="etat().choix() === c" (change)="etat().choixSaisi.set(c)" /> {{ libelleChoix(c) }}</label>
    }
    @if (etat().messageActuelle()) {
      <p class="alerte" role="alert" data-test="actuelle-indisponible">{{ etat().messageActuelle() }}</p>
    }
    @switch (etat().choix()) {
      @case ('FONDS_EUROS') {
        <p class="info" data-test="message-fonds-euros">{{ messageFondsEuros }}</p>
      }
      @case ('ACTUELLE') {
        <ul class="lignes" data-test="lignes-actuelles">
          @for (l of etat().regles()!.actuelle; track l.codeSupport; let i = $index) {
            <li>{{ l.nom }}@if (l.nonCote) {{{ ' ' }}<span class="etiquette">non coté</span>} : {{ pourcent(l.partPct) }}@if (etat().montantsActuels()[i] !== undefined) {{{ ' · ' }}<span class="montant">{{ euros(etat().montantsActuels()[i]) }}</span>}</li>
          }
        </ul>
      }
      @case ('NOUVELLE') {
        <div class="bascule" role="group" aria-label="Saisie de la répartition">
          <button type="button" data-test="saisie-pourcentage" [class.actif]="etat().saisieRepartition() === 'POURCENTAGE'" [attr.aria-pressed]="etat().saisieRepartition() === 'POURCENTAGE'" (click)="etat().basculer('POURCENTAGE')">En %</button>
          <button type="button" data-test="saisie-montant" [class.actif]="etat().saisieRepartition() === 'MONTANT'" [attr.aria-pressed]="etat().saisieRepartition() === 'MONTANT'" (click)="etat().basculer('MONTANT')">En €</button>
        </div>
        <ul class="lignes" data-test="lignes-nouvelles">
          @for (l of etat().lignes(); track $index; let i = $index) {
            <li>
              <select [attr.data-test]="'support-' + i" [attr.aria-label]="'Support, ligne ' + (i + 1)" (change)="etat().changerLigne(i, 'codeSupport', valeur($event))">
                <option value="" [selected]="!l.codeSupport">Choisissez un support</option>
                <option [value]="fondsEuros" [selected]="l.codeSupport === fondsEuros">Fonds en euros</option>
                @for (s of supports(); track s.codeIsin) {
                  <option [value]="s.codeIsin" [selected]="l.codeSupport === s.codeIsin">{{ s.nom }}{{ s.nonCote ? ' — non coté' : '' }}</option>
                }
              </select>
              @if (nonCote(l.codeSupport)) {
                <span class="etiquette" [attr.data-test]="'non-cote-' + i">non coté</span>
              }
              <input class="court" inputmode="decimal" [attr.data-test]="'valeur-' + i" [attr.aria-label]="(etat().saisieRepartition() === 'POURCENTAGE' ? 'Part en %' : 'Montant en €') + ', ligne ' + (i + 1)" [value]="l.valeur" (input)="etat().changerLigne(i, 'valeur', valeur($event))" />
              {{ etat().saisieRepartition() === 'POURCENTAGE' ? '%' : '€' }}
              @if (etat().calcul().lignes[i]; as c) {
                <span class="calcule" [attr.data-test]="'calcule-' + i">{{ etat().saisieRepartition() === 'POURCENTAGE' ? euros(c.montant) : pourcent(c.partPct) }}</span>
              }
              @if (etat().lignes().length > 1) {
                <button type="button" class="lien" [attr.data-test]="'retirer-' + i" [attr.aria-label]="libelleRetirer(i, l.codeSupport)" (click)="etat().retirerLigne(i)">Retirer</button>
              }
            </li>
          }
        </ul>
        <button type="button" class="lien" data-test="ajouter-ligne" (click)="etat().ajouterLigne()">Ajouter un support</button>
        @if (etat().messageRepartition()) {
          <p class="alerte" role="alert" data-test="erreur-repartition">{{ etat().messageRepartition() }}</p>
        }
      }
    }
  `,
  styles: `
    :host { display: grid; grid-template-columns: minmax(0, 1fr); gap: 8px; min-width: 0; }
    label { display: grid; gap: 4px; font-weight: 700; }
    .choix { display: flex; gap: 8px; align-items: center; font-weight: 400; }
    .lignes { list-style: none; padding: 0; margin: 0; display: grid; grid-template-columns: minmax(0, 1fr); gap: 8px; }
    .lignes li { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
    .court { width: 90px; }
    .calcule { color: #475467; }
    .bascule { display: flex; gap: 4px; }
    .bascule .actif { font-weight: 700; text-decoration: underline; }
    .montant { white-space: nowrap; }
    .etiquette { font-size: 12px; padding: 1px 6px; border-radius: 6px; background: #f2f4f7; }
    .alerte { padding: 10px 14px; border-radius: 10px; background: #fef3f2; color: #b42318; font-weight: 700; }
    .info { padding: 10px 14px; border-radius: 10px; background: #eef6ff; }
    select { max-width: 100%; }
  `,
})
export class SaisieRepartition {
  readonly etat = input.required<Repartition>();
  readonly supports = input.required<SupportEligible[]>();
  protected readonly fondsEuros = FONDS_EUROS;
  protected readonly messageFondsEuros = MESSAGE_FONDS_EUROS;
  protected readonly euros = montant;

  protected libelleChoix(choix: Choix): string {
    return LIBELLES_CHOIX[choix];
  }

  protected pourcent(valeur: number): string {
    return `${valeur.toLocaleString('fr-FR', { maximumFractionDigits: 2 })}\u00a0%`;
  }

  protected valeur(event: Event): string {
    return (event.target as HTMLInputElement).value;
  }

  /** Nom accessible de « Retirer » : la ligne et son support (recette PO du 04/12/2026). */
  protected libelleRetirer(index: number, code: string): string {
    const nom = code === FONDS_EUROS ? 'Fonds en euros' : this.supports().find((s) => s.codeIsin === code)?.nom;
    return `Retirer la ligne ${index + 1}${nom ? ', ' + nom : ''}`;
  }

  protected nonCote(code: string): boolean {
    return this.supports().some((s) => s.codeIsin === code && s.nonCote);
  }
}
