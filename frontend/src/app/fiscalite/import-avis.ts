import { HttpErrorResponse } from '@angular/common/http';
import { Component, ElementRef, computed, inject, input, output, signal, viewChild } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { lireMontant } from '../souscription/souscription-page';
import { montant } from '../suivi/suivi';
import {
  LU_SUR_IMAGE,
  MESSAGE_70_ANS,
  Methode,
  NON_RECONNU,
  TROP_FLOU,
  ValeursAvis,
  calculerTmi,
  economieEstimee,
  estAvis,
  lireValeurs,
  messageAnneePassee,
  refusFichier,
  ressembleAvis,
} from './avis-imposition';
import { FiscaliteService, SituationFiscale, TMI } from './fiscalite';
import { BIBLIOTHEQUES, Bibliotheques, lireAvis } from './lecture-avis';

type Etape = 'choix' | 'lecture' | 'confirmation' | 'aide';

const ENREGISTREMENT_IMPOSSIBLE = 'Votre situation fiscale n’a pas pu être enregistrée. Réessayez.';
const CHOISIR_DECLARANT = 'Choisissez « déclarant 1 » ou « déclarant 2 » avant d’enregistrer.';
const ESTIMATION =
  'Estimation : le montant est surestimé si la déduction vous fait passer dans la tranche inférieure. La déduction n’est pas automatique : c’est vous qui la déclarez.';

// CU-545 (PER-26), plan validé par le PO le 11/12/2026 : importer son avis d'imposition (PDF) dans « Ma situation
// fiscale ». L'avis est lu dans le navigateur (texte du PDF, sinon OCR avec progression) ; plafond, année et TMI sont
// proposés, modifiables ; rien n'est enregistré sans « Enregistrer ». Seuls plafond, année, TMI et méthode de lecture
// partent au serveur. Ensuite : aide au versement (plafond restant, montant envisagé jamais enregistré, économie estimée).
@Component({
  selector: 'app-import-avis',
  template: `
    <section class="carte import" id="import-avis" data-test="import-avis" aria-labelledby="titre-import">
      <h2 id="titre-import">Importer mon avis d'imposition (PDF)</h2>
      <p class="aide">Votre avis est lu sur votre appareil : il n’est ni envoyé ni conservé. Seuls le plafond, l’année et la TMI sont enregistrés, après votre confirmation.</p>
      <label class="btn o fichier">Choisir mon avis d'imposition (PDF)
        <input #fichier type="file" accept="application/pdf,.pdf" data-test="fichier-avis" (change)="choisir($event)" [disabled]="etape() === 'lecture'" />
      </label>

      @if (etape() === 'lecture') {
        <p role="status" data-test="lecture">{{ progression() === null ? 'Lecture de votre avis…' : 'Lecture de l’image de votre avis…' }}</p>
        @if (progression() !== null) {
          <progress max="100" [value]="progression()" data-test="progression" aria-label="Progression de la lecture">{{ progression() }} %</progress>
        }
      }
      @if (refus()) {
        <p class="alerte" role="alert" data-test="refus-avis">{{ refus() }}</p>
      }

      @if (etape() === 'confirmation') {
        <form (submit)="$event.preventDefault(); enregistrer()" novalidate data-test="confirmation-avis">
          @if (methode() === 'OCR') {
            <p class="info" role="status" data-test="lu-sur-image">{{ luSurImage }}</p>
          }
          <p>Vérifiez les valeurs trouvées sur votre avis. Vous pouvez les modifier.</p>
          @if (plafonds().length > 1) {
            <fieldset data-test="choix-declarant">
              <legend>Votre plafond sur l’avis du foyer</legend>
              @for (p of plafonds(); track $index) {
                <label class="choix"><input type="radio" name="declarant" [value]="$index + 1" [checked]="declarant() === $index + 1"
                  (change)="choisirDeclarant($index + 1)" [attr.data-test]="'declarant-' + ($index + 1)" />
                  Déclarant {{ $index + 1 }} : {{ euros(p) }}</label>
              }
            </fieldset>
            @if (!declarantChoisi()) {
              <p class="aide" data-test="declarant-a-choisir">{{ messageDeclarant }}</p>
            }
          }
          <label for="plafond-avis">Plafond épargne retraite (€)
            <input id="plafond-avis" name="plafond" type="text" inputmode="decimal" autocomplete="off" data-test="plafond-avis"
              [value]="plafond()" (input)="plafond.set(valeur($event))" />
          </label>
          @if (plafonds().length === 0 && plafond() === '') {
            @if (plafondIllisible()) {
              <p class="aide" data-test="plafond-illisible">Plafond illisible sur votre avis : saisissez-le.</p>
            } @else {
              <p class="aide" data-test="plafond-introuvable">Plafond introuvable sur votre avis : saisissez-le.</p>
            }
          }
          <label for="annee-avis">Année des versements concernés
            <input id="annee-avis" name="annee" type="number" inputmode="numeric" data-test="annee-avis"
              [value]="annee() ?? ''" (input)="annee.set(nombre($event))" />
          </label>
          @if (messageAnnee(); as m) {
            <p class="info" role="status" data-test="annee-passee">{{ m }}</p>
          }
          <label for="tmi-avis">Taux marginal d'imposition (TMI)
            <select id="tmi-avis" name="tmi" data-test="tmi-avis" (change)="tmi.set(nombre($event))">
              <option value="" [selected]="tmi() === null">Choisissez</option>
              @for (t of taux; track t) {
                <option [value]="t" [selected]="tmi() === t">{{ t }} %</option>
              }
            </select>
          </label>
          @if (tmiCalculee() === null) {
            <p class="aide" data-test="tmi-a-saisir">TMI non calculée : choisissez-la.</p>
          } @else {
            <p class="aide" data-test="tmi-estimee">TMI estimée avec le barème des revenus {{ anneeRevenus() }} (sans plafonnement du quotient familial ni décote).</p>
          }
          @if (erreur()) {
            <p class="alerte" role="alert" data-test="erreur-import">{{ erreur() }}</p>
          }
          <div class="actions">
            <button class="btn p" type="submit" data-test="enregistrer-avis" [disabled]="envoi() || !declarantChoisi()">Enregistrer</button>
            <button class="btn o" type="button" data-test="annuler-avis" (click)="annuler()">Annuler</button>
          </div>
        </form>
      }

      @if (aideVisible() && etape() === 'aide' && enregistree(); as s) {
        <div class="aide-versement" data-test="aide-versement">
          <p class="info" role="status" data-test="avis-enregistre">Votre situation fiscale est enregistrée depuis votre avis d'imposition.</p>
          <!-- 70 ans ou plus (PER-08, décision G) : aucun versement déductible, ligne masquée comme sur la page. -->
          @if (!s.apres70Ans) {
            <dl>
              <dt>Plafond restant {{ s.annee }} (estimation)</dt>
              <dd data-test="aide-plafond-restant">{{ s.plafondRestant === null ? '—' : euros(s.plafondRestant) }}</dd>
            </dl>
          }
          <label for="envisage">Montant que j'envisage de verser (€)
            <input id="envisage" name="envisage" type="text" inputmode="decimal" autocomplete="off" data-test="montant-envisage"
              [value]="envisage()" (input)="envisage.set(valeur($event))" />
          </label>
          <p data-test="economie-avis"><b>{{ envisageLu() === null ? 'Économie d’impôt maximale' : 'Économie d’impôt' }} estimée : {{ euros(economie()) }}</b></p>
          @if (s.apres70Ans) {
            <p class="info" role="status" data-test="message-70-ans">{{ message70Ans }}</p>
          }
          <!-- Recette dev CU-545 : mention masquée quand l'économie affichée est 0 € (cas 70 ans). -->
          @if (economie() !== 0) {
            <p class="aide" data-test="mention-estimation">{{ estimation }}</p>
          }
        </div>
      }
    </section>
  `,
  styles: `
    .import { display: grid; gap: 12px; justify-items: start; }
    form, .aide-versement { display: grid; gap: 12px; justify-items: start; }
    label { display: grid; gap: 4px; font-weight: 700; }
    .fichier input { font-weight: 400; }
    .choix { display: flex; gap: 8px; align-items: center; font-weight: 400; }
    fieldset { border: 1px solid #d0d5dd; border-radius: 10px; padding: 8px 14px; }
    .aide { font-weight: 400; font-size: 13px; color: #475467; }
    .actions { display: flex; gap: 8px; }
    dl { display: grid; grid-template-columns: max-content 1fr; gap: 6px 16px; margin: 0; }
    dt { font-weight: 700; }
    dd { margin: 0; }
    progress { width: 280px; }
    .alerte { padding: 10px 14px; border-radius: 10px; background: #fef3f2; color: #b42318; font-weight: 700; }
    .info { padding: 10px 14px; border-radius: 10px; background: #eef6ff; }
    @media (max-width: 720px) {
      .import, form, .aide-versement, label { grid-template-columns: minmax(0, 1fr); }
      h2 { font-size: 24px; }
      label, input, select, progress { max-width: 100%; box-sizing: border-box; }
      .btn.fichier { display: grid; white-space: normal; }
      .fichier input { width: 100%; }
      fieldset { max-width: 100%; min-width: 0; box-sizing: border-box; }
      .actions { flex-wrap: wrap; }
      dl { grid-template-columns: minmax(0, 1fr); gap: 2px; }
    }
  `,
})
export class ImportAvis {
  private readonly service = inject(FiscaliteService);
  private readonly champFichier = viewChild<ElementRef<HTMLInputElement>>('fichier');

  /** Année en cours (date métier), pour le message sur l'année du plafond. */
  readonly anneeEnCours = input.required<number>();
  /** CU-572 : aide au versement cachée (saisie gardée) pendant l'affichage d'une année passée. */
  readonly aideVisible = input(true);
  /** Bibliothèques de lecture (doublures dans les tests). */
  readonly bibliotheques = input<Bibliotheques>(BIBLIOTHEQUES);
  /** Situation enregistrée : la page se met à jour (en vigueur, historique). */
  readonly enregistre = output<SituationFiscale>();

  protected readonly taux = TMI;
  protected readonly euros = montant;
  protected readonly luSurImage = LU_SUR_IMAGE;
  protected readonly message70Ans = MESSAGE_70_ANS;
  protected readonly estimation = ESTIMATION;
  protected readonly messageDeclarant = CHOISIR_DECLARANT;

  protected readonly etape = signal<Etape>('choix');
  protected readonly progression = signal<number | null>(null);
  protected readonly refus = signal('');
  protected readonly erreur = signal('');
  protected readonly envoi = signal(false);
  protected readonly methode = signal<Methode>('TEXTE');
  protected readonly plafonds = signal<number[]>([]);
  protected readonly plafondIllisible = signal(false);
  protected readonly declarant = signal<number | null>(null);
  protected readonly plafond = signal('');
  protected readonly annee = signal<number | null>(null);
  protected readonly anneeRevenus = signal<number | null>(null);
  protected readonly tmi = signal<number | null>(null);
  protected readonly tmiCalculee = signal<number | null>(null);
  protected readonly enregistree = signal<SituationFiscale | null>(null);
  protected readonly envisage = signal('');

  protected readonly messageAnnee = computed(() => messageAnneePassee(this.annee(), this.anneeEnCours()));
  protected readonly declarantChoisi = computed(() => this.plafonds().length < 2 || this.declarant() !== null);
  protected readonly envisageLu = computed(() => {
    const m = lireMontant(this.envisage());
    return this.envisage().trim() === '' || Number.isNaN(m) ? null : m;
  });
  protected readonly economie = computed(() => {
    const s = this.enregistree();
    return s ? economieEstimee(s.plafondRestant, s.enVigueur?.tmi ?? null, this.envisageLu(), !!s.apres70Ans) : 0;
  });

  /** Ouvre le choix du fichier (bouton « Importer mon avis » de la page Mon profil). */
  ouvrir(): void {
    this.champFichier()?.nativeElement.scrollIntoView?.({ block: 'center' });
    this.champFichier()?.nativeElement.focus();
  }

  protected async choisir(event: Event): Promise<void> {
    const champ = event.target as HTMLInputElement;
    const fichier = champ.files?.[0];
    champ.value = '';
    if (!fichier) {
      return;
    }
    this.reinitialiser();
    const refus = await refusFichier(fichier);
    if (refus) {
      this.refus.set(refus);
      return;
    }
    this.etape.set('lecture');
    try {
      const lecture = await lireAvis(fichier, (p) => this.progression.set(Math.round(p * 100)), this.bibliotheques());
      if (!estAvis(lecture.lignes)) {
        this.refuser(lecture.methode === 'OCR' && ressembleAvis(lecture.lignes) ? TROP_FLOU : NON_RECONNU);
        return;
      }
      const valeurs = lireValeurs(lecture.lignes, { methode: lecture.methode, anneeEnCours: this.anneeEnCours() });
      if (lecture.methode === 'OCR' && rienDeLu(valeurs)) {
        this.refuser(TROP_FLOU);
        return;
      }
      // Le revenu et le nombre de parts ne servent qu'ici : ils ne sont ni gardés, ni affichés, ni envoyés.
      const bareme = valeurs.anneeRevenus === null ? null : await this.bareme(valeurs.anneeRevenus);
      const tmi = calculerTmi(valeurs.revenuNetImposable, valeurs.nombreParts, bareme);
      this.methode.set(lecture.methode);
      this.plafonds.set(valeurs.plafonds);
      this.plafondIllisible.set(valeurs.plafondIllisible);
      this.plafond.set(valeurs.plafonds.length === 1 ? this.texte(valeurs.plafonds[0]) : '');
      this.annee.set(valeurs.anneePlafond);
      this.anneeRevenus.set(valeurs.anneeRevenus);
      this.tmi.set(tmi);
      this.tmiCalculee.set(tmi);
      this.etape.set('confirmation');
    } catch {
      this.refuser();
    } finally {
      this.progression.set(null);
    }
  }

  protected choisirDeclarant(numero: number): void {
    this.declarant.set(numero);
    this.plafond.set(this.texte(this.plafonds()[numero - 1]));
    this.erreur.set('');
  }

  protected enregistrer(): void {
    if (!this.declarantChoisi()) {
      this.erreur.set(CHOISIR_DECLARANT);
      return;
    }
    this.envoi.set(true);
    this.erreur.set('');
    this.service
      .importer({ plafondEuros: this.plafond(), anneePlafond: this.annee(), tmi: this.tmi(), methode: this.methode() })
      .subscribe({
        next: (s) => {
          this.envoi.set(false);
          this.effacerValeurs();
          this.enregistree.set(s);
          this.etape.set('aide');
          this.enregistre.emit(s);
        },
        error: (refus: HttpErrorResponse) => {
          this.envoi.set(false);
          const champs: Record<string, string> = refus.error?.champs ?? {};
          this.erreur.set(Object.values(champs)[0] ?? refus.error?.message ?? ENREGISTREMENT_IMPOSSIBLE);
        },
      });
  }

  protected annuler(): void {
    this.reinitialiser();
  }

  protected valeur(event: Event): string {
    return (event.target as HTMLInputElement).value;
  }

  protected nombre(event: Event): number | null {
    const texte = (event.target as HTMLInputElement | HTMLSelectElement).value;
    return texte === '' ? null : Number(texte);
  }

  private async bareme(anneeRevenus: number) {
    try {
      return await firstValueFrom(this.service.bareme(anneeRevenus));
    } catch {
      return null; // année absente du paramètre : la cliente saisit sa TMI
    }
  }

  private texte(euros: number): string {
    return String(euros).replace('.', ',');
  }

  private refuser(message = NON_RECONNU): void {
    this.etape.set('choix');
    this.refus.set(message);
  }

  /** Après l'enregistrement, plus rien de l'avis ne reste en mémoire (seule la situation enregistrée est affichée). */
  private effacerValeurs(): void {
    this.plafonds.set([]);
    this.plafondIllisible.set(false);
    this.declarant.set(null);
    this.plafond.set('');
    this.annee.set(null);
    this.anneeRevenus.set(null);
    this.tmi.set(null);
    this.tmiCalculee.set(null);
  }

  private reinitialiser(): void {
    this.effacerValeurs();
    this.etape.set('choix');
    this.refus.set('');
    this.erreur.set('');
    this.enregistree.set(null);
    this.envisage.set('');
    this.methode.set('TEXTE');
  }
}

/** Image lue comme un avis mais dont aucune valeur utile n'est sûre : trop floue (rien à proposer à la cliente). */
function rienDeLu(v: ValeursAvis): boolean {
  return v.plafonds.length === 0 && v.anneePlafond === null && v.revenuNetImposable === null && v.nombreParts === null;
}
