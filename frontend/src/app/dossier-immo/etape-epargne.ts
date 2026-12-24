import { Component, ElementRef, Injector, afterNextRender, computed, inject, input, linkedSignal, output } from '@angular/core';
import { dateLongue, eurosAuCentime } from '../livret-a/parametres';
import { ErreurChamp } from '../pedagogie/erreur-champ';
import { STYLE_SIMULATEUR } from '../simulateurs/style-simulateur';
import { ChampChoix, ChampSaisie, avec, illisibles, montantSaisi, saisieModifiee } from './champs';
import { texteMontant } from './dossier-immo';
import { CompteBanque, LIBELLE_COMPTE, Situation, TYPES_EPARGNE } from './situation';

interface LigneEpargne {
  id: number | null;
  type: string;
  montant: string;
  utilise: string;
}

// CU-602, étape 6 : épargne utilisée pour ce projet et foyer. Aucun mouvement d'argent.
@Component({
  selector: 'app-etape-epargne',
  imports: [ChampChoix, ChampSaisie, ErreurChamp],
  template: `
    <form (submit)="valider($event)" novalidate data-test="formulaire">
      @if (epargne().declaration.aVerifier) {
        <p class="alerte" data-test="a-verifier">Vous avez rempli cette partie le {{ jour(epargne().declaration.le!) }}, il y a plus de 12 mois. Vérifiez vos réponses avant de les enregistrer.</p>
      } @else if (epargne().declaration.le) {
        <p class="info" data-test="reprise">Réponses reprises de votre déclaration du {{ jour(epargne().declaration.le!) }}. Elles sont communes à tous vos dossiers.</p>
      }
      <p>Indiquez l’épargne que vous pensez utiliser pour ce projet. <strong>Aucun argent ne bouge</strong> : c’est une simple indication.</p>
      <h3>Mes comptes chez Hi-Tech Bank</h3>
      @if (situation().messageComptes) { <p class="alerte" data-test="message-comptes">{{ situation().messageComptes }}</p> }
      @for (c of epargne().comptes; track c.cle) {
        <app-champ-saisie [cle]="'comptes-' + c.cle" [libelle]="nom(c) + ' : montant à utiliser (€)'" [aide]="'Solde : ' + euros(c.solde)" [valeur]="utilises()[c.cle] ?? ''" [erreur]="erreurs()['comptes-' + c.cle]" (changement)="utilises.set(avec(utilises(), c.cle, $event))" />
      }
      @if (!epargne().perPropose) { <p class="aide" data-test="sans-per">Un PER peut être utilisé seulement pour acheter sa résidence principale : il n’est pas proposé pour ce projet.</p> }
      <h3>Mon épargne dans d’autres banques</h3>
      @for (e of epargnes(); track $index; let i = $index) {
        <fieldset [attr.data-test]="'epargne-' + i">
          <legend>Épargne {{ i + 1 }}</legend>
          <app-champ-choix [cle]="'epargnes-' + i + '-type'" libelle="Type d’épargne" [options]="types()" [valeur]="e.type" [erreur]="erreurs()['epargnes-' + i + '-type']" (changement)="changer(i, 'type', $event)" />
          <app-champ-saisie [cle]="'epargnes-' + i + '-montant'" libelle="Montant total (€)" [valeur]="e.montant" [erreur]="erreurs()['epargnes-' + i + '-montant']" (changement)="changer(i, 'montant', $event)" />
          <app-champ-saisie [cle]="'epargnes-' + i + '-utilise'" libelle="Montant à utiliser pour ce projet (€), facultatif" [valeur]="e.utilise" [erreur]="erreurs()['epargnes-' + i + '-utilise']" (changement)="changer(i, 'utilise', $event)" />
          <button type="button" class="lien" [attr.data-test]="'retirer-epargne-' + i" (click)="retirer(i)">Retirer cette épargne de ma situation</button>
        </fieldset>
      }
      <button type="button" class="btn o" data-test="ajouter-epargne" (click)="ajouter()">Ajouter une épargne</button>
      <app-erreur-champ pour="epargnes" [message]="erreurs()['epargnes']" />
      <h3>Mon foyer</h3>
      <app-champ-saisie cle="adultes" mode="numeric" libelle="Nombre d’adultes, vous compris" [valeur]="adultes()" [erreur]="erreurs()['adultes']" (changement)="adultes.set($event)" />
      <app-champ-saisie cle="enfants" mode="numeric" libelle="Nombre d’enfants à charge" [valeur]="enfants()" [erreur]="erreurs()['enfants']" (changement)="enfants.set($event)" />
      <ng-content />
    </form>
  `,
  styles: STYLE_SIMULATEUR + '.btn { justify-self: start; } .lien { text-align: left; } h3 { margin: 10px 0 0; } p { margin: 0; }',
})
export class EtapeEpargne {
  private readonly hote = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  readonly situation = input.required<Situation>();
  readonly refus = input<Record<string, string>>({});
  readonly enregistrer = output<object>();
  readonly erreurLocale = output<void>();

  protected readonly jour = (date: string) => dateLongue(date.slice(0, 10));
  protected readonly erreurs = linkedSignal(() => this.refus());
  protected readonly epargne = computed(() => this.situation().epargne);
  protected readonly avec = avec;
  protected readonly euros = eurosAuCentime;
  protected readonly nom = (c: CompteBanque) => `${LIBELLE_COMPTE[c.type]} ${c.reference}`;
  protected readonly types = computed(() => TYPES_EPARGNE.filter((t) => this.epargne().perPropose || t.code !== 'PER'));
  protected readonly epargnes = linkedSignal<LigneEpargne[]>(() => this.epargne().epargnes.map((e) => ({ id: e.id, type: e.type, montant: texteMontant(e.montant), utilise: texteMontant(e.utilise || null) })));
  protected readonly utilises = linkedSignal<Record<string, string>>(() => Object.fromEntries(this.epargne().comptes.map((c) => [c.cle, texteMontant(c.utilise || null)])));
  protected readonly adultes = linkedSignal(() => texteMontant(this.epargne().adultes));
  protected readonly enfants = linkedSignal(() => texteMontant(this.epargne().enfants));
  readonly modifiee = saisieModifiee(() => this.situation(), () => [this.epargnes(), this.utilises(), this.adultes(), this.enfants()]);

  protected changer(i: number, champ: keyof LigneEpargne, valeur: string): void {
    this.epargnes.update((l) => l.map((e, n) => (n === i ? { ...e, [champ]: valeur } : e)));
  }

  protected ajouter(): void {
    this.epargnes.update((l) => [...l, { id: null, type: '', montant: '', utilise: '' }]);
    this.viser(`epargnes-${this.epargnes().length - 1}-type`);
  }

  protected retirer(i: number): void {
    this.epargnes.update((l) => l.filter((_, n) => n !== i));
    this.viser('ajouter-epargne');
  }

  protected valider(event: Event): void {
    event.preventDefault();
    const comptes = this.epargne().comptes.map((c) => ({ cle: c.cle, utilise: montantSaisi(this.utilises()[c.cle] ?? '') }));
    const epargnes = this.epargnes().map((e) => ({ id: e.id, type: e.type || null, montant: montantSaisi(e.montant), utilise: montantSaisi(e.utilise) }));
    const erreurs = illisibles({
      ...Object.fromEntries(comptes.map((c) => [`comptes-${c.cle}`, c.utilise])),
      ...Object.fromEntries(epargnes.flatMap((e, i) => [[`epargnes-${i}-montant`, e.montant], [`epargnes-${i}-utilise`, e.utilise]])),
    });
    this.envoyer(erreurs, () => ({ comptes, epargnes, adultes: this.entier(this.adultes()), enfants: this.entier(this.enfants()) }));
  }

  /** Nombre illisible : envoyé vide, le serveur demande de le corriger. */
  private entier(texte: string): number | null {
    return /^\d{1,2}$/.test(texte.trim()) ? Number(texte) : null;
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
