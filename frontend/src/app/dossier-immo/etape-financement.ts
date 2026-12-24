import { Component, computed, input, linkedSignal, output } from '@angular/core';
import { eurosAuCentime } from '../livret-a/parametres';
import { ErreurChamp, idErreur } from '../pedagogie/erreur-champ';
import { STYLE_SIMULATEUR } from '../simulateurs/style-simulateur';
import { ChampSaisie, MONTANT_INVALIDE, montantSaisi, saisieModifiee } from './champs';
import { Dossier, ORIGINES_APPORT, OrigineApport, texteMontant } from './dossier-immo';

const DUREE_INVALIDE = 'Indiquez une durée en années, de 10 à 25';

export interface SaisieFinancement {
  apport: number | null;
  origines: OrigineApport[];
  dureeAns: number | null;
}

// CU-600, étape 3 : apport, origines et durée. Montant du prêt = coût total - apport, contrôlé par le serveur.
@Component({
  selector: 'app-etape-financement',
  imports: [ChampSaisie, ErreurChamp],
  template: `
    <form (submit)="valider($event)" novalidate data-test="formulaire">
      @if (dossier().coutTotal; as t) { <p>Coût total de votre projet : <strong>{{ euros(t) }}</strong></p> }
      <app-champ-saisie cle="apport" libelle="Apport (€), facultatif" aide="La somme que vous payez vous-même, sans emprunter." [valeur]="apport()" [erreur]="erreurs()['apport']" (changement)="apport.set($event)" />
      @if (avecApport()) {
        <fieldset data-test="origines" [attr.aria-describedby]="erreurs()['origines'] ? id('origines') : null">
          <legend>D’où vient cet apport ? Plusieurs réponses possibles.</legend>
          @for (o of liste; track o.code) {
            <label class="choix"><input type="checkbox" [checked]="origines().includes(o.code)" (change)="basculer(o.code)" [attr.aria-invalid]="!!erreurs()['origines']" [attr.data-test]="'origine-' + o.code" /> {{ o.libelle }}</label>
          }
        </fieldset>
        <app-erreur-champ pour="origines" [message]="erreurs()['origines']" />
      }
      <app-champ-saisie cle="dureeAns" mode="numeric" libelle="Durée souhaitée (années)" aide="De 10 à 25 ans." [valeur]="duree()" [erreur]="erreurs()['dureeAns']" (changement)="duree.set($event)" />
      @if (montant(); as m) { <p class="info" role="status" data-test="montant-pret">Montant du prêt : <strong>{{ euros(m) }}</strong></p> }
      <app-erreur-champ pour="montant" [message]="erreurs()['montant']" />
      <ng-content />
    </form>
  `,
  styles: STYLE_SIMULATEUR,
})
export class EtapeFinancement {
  readonly dossier = input.required<Dossier>();
  readonly refus = input<Record<string, string>>({});
  readonly enregistrer = output<SaisieFinancement>();
  readonly erreurLocale = output<void>();

  protected readonly liste = ORIGINES_APPORT;
  protected readonly euros = eurosAuCentime;
  protected readonly id = idErreur;
  protected readonly apport = linkedSignal(() => texteMontant(this.dossier().apport || null));
  protected readonly duree = linkedSignal(() => texteMontant(this.dossier().dureeAns));
  protected readonly origines = linkedSignal(() => this.dossier().origines);
  protected readonly erreurs = linkedSignal(() => this.refus());
  protected readonly avecApport = computed(() => (montantSaisi(this.apport()) ?? 0) > 0);
  protected readonly montant = computed(() => {
    const total = this.dossier().coutTotal;
    const montant = total === null ? 0 : total - (montantSaisi(this.apport()) ?? 0);
    return montant > 0 ? montant : null;
  });
  readonly modifiee = saisieModifiee(() => this.dossier(), () => [this.apport(), this.duree(), ORIGINES_APPORT.filter((o) => this.origines().includes(o.code))]);

  protected basculer(code: OrigineApport): void {
    this.origines.update((o) => (o.includes(code) ? o.filter((c) => c !== code) : [...o, code]));
  }

  protected valider(event: Event): void {
    event.preventDefault();
    const [apport, dureeAns] = [montantSaisi(this.apport()), montantSaisi(this.duree())];
    const erreurs: Record<string, string> = {};
    if (Number.isNaN(apport)) {
      erreurs['apport'] = MONTANT_INVALIDE;
    }
    if (Number.isNaN(dureeAns)) {
      erreurs['dureeAns'] = DUREE_INVALIDE;
    }
    this.erreurs.set(erreurs);
    if (Object.keys(erreurs).length) {
      this.erreurLocale.emit();
    } else {
      this.enregistrer.emit({ apport, origines: this.avecApport() ? this.origines() : [], dureeAns });
    }
  }
}
