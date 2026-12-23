import { HttpErrorResponse } from '@angular/common/http';
import { Component, OnInit, computed, inject, signal, viewChild } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { ErreurChamp, idErreur } from '../pedagogie/erreur-champ';
import { lireMontant } from '../souscription/souscription-page';
import { jourMois, montant } from '../suivi/suivi';
import { AnneeVersements, FiscaliteService, Situation, SituationFiscale, TMI } from './fiscalite';
import { ImportAvis } from './import-avis';

const CHARGEMENT_IMPOSSIBLE = 'Votre situation fiscale n’a pas pu être chargée. Réessayez.';
/** Recette PO du 04/12/2026 : avertissement non bloquant au-dessus de ce montant. */
export const SEUIL_PLAFOND_ELEVE = 100_000;
export const PLAFOND_ELEVE = "Ce montant semble élevé. Vérifiez le plafond indiqué sur votre avis d'imposition.";
const ANNEE_ILLISIBLE = 'Vos versements n’ont pas pu être chargés. Réessayez.';
const ENREGISTREMENT_IMPOSSIBLE = 'Votre situation fiscale n’a pas pu être enregistrée. Réessayez.';

// PER-08 (CU-315), décision A (PO, 04/12/2026) : page « Ma situation fiscale ». Plafond et TMI en vigueur avec leur date,
// historique daté (jamais effacé), versements PER de l'année avec leurs parts, plafond restant et économie estimée
// (TMI en vigueur). CU-572 : une année passée se choisit dans la carte des versements. Ouverte depuis le suivi d'un PER, l'invitation des récapitulatifs et la page « Mon profil ».
@Component({
  selector: 'app-situation-fiscale-page',
  imports: [ErreurChamp, ImportAvis, RouterLink],
  template: `
    <div class="page situation-fiscale">
      <h1>Ma situation fiscale</h1>
      @if (chargement()) {
        <p data-test="chargement">Chargement…</p>
      } @else if (echecChargement()) {
        <section class="carte" data-test="echec-chargement">
          <p class="alerte" role="alert" data-test="erreur-page">{{ erreurPage() }}</p>
          <button class="btn p" type="button" data-test="reessayer" (click)="charger()">Réessayer</button>
        </section>
      } @else if (situation(); as s) {
        <!-- CU-545 (PER-26) : import de l'avis d'imposition, ouvert depuis « Mon profil » (?import=avis). -->
        <app-import-avis [anneeEnCours]="s.annee" [aideVisible]="anneeChoisie() === s.annee" (enregistre)="afficher($event); avisEnregistre.set(true)" />
        <!-- CU-570 : import lancé depuis le profil ; le produit de la souscription en cours est gardé. -->
        @if (depuisProfil && avisEnregistre()) {
          <a class="btn p retour-profil" routerLink="/profil" [queryParams]="{ produit }" data-test="retour-profil">Revenir à mon profil</a>
        }
        <section class="carte" data-test="en-vigueur">
          <h2>Ma situation en vigueur</h2>
          @if (s.enVigueur; as v) {
            <dl>
              <dt>Plafond épargne retraite</dt><dd data-test="plafond">{{ euros(v.plafondEuros) }}</dd>
              <dt>Versements concernés</dt><dd data-test="annee-plafond">{{ v.anneePlafond }}</dd>
              <dt>Taux marginal d'imposition (TMI)</dt><dd data-test="tmi">{{ v.tmi }} %</dd>
              <dt>Mis à jour</dt><dd data-test="date-saisie">{{ quand(v.saisieLe) }}{{ v.origine === 'QUESTIONNAIRE' ? ' (questionnaire investisseur)' : v.origine === 'AVIS_IMPOSITION' ? ' (avis d’imposition)' : '' }}</dd>
            </dl>
          } @else {
            <p data-test="sans-situation">Vous n’avez pas encore renseigné votre plafond d’épargne retraite.</p>
          }
        </section>

        <section class="carte" data-test="annee">
          <h2>Mes versements PER {{ anneeChoisie() }}</h2>
          <label for="annee-versements">Année
            <select id="annee-versements" name="annee-versements" data-test="choix-annee" (change)="choisirAnnee(nombre($event)!)">
              @for (a of s.annees; track a) {
                <option [value]="a" [selected]="anneeChoisie() === a">{{ a }}</option>
              }
            </select>
          </label>
          <p class="visuellement-cache" role="status" data-test="annonce-annee">{{ annonce() }}</p>
          @if (erreurAnnee()) {
            <p class="alerte" role="alert" data-test="erreur-annee-versements">{{ erreurAnnee() }}</p>
            <button class="btn p" type="button" data-test="reessayer-annee" (click)="choisirAnnee(anneeChoisie()!)">Réessayer</button>
          } @else if (anneeAffichee(); as a) {
            @if (a === s && s.message) {
              <p class="info" role="status" data-test="message-fiscal">{{ s.message }}</p>
            }
            @if (a.versements.length) {
              <table role="table" data-test="versements">
                <caption>Versements signés en {{ a.annee }}</caption>
                <thead><tr role="row"><th role="columnheader" scope="col">Date</th><th role="columnheader" scope="col">Contrat</th><th role="columnheader" scope="col">Montant</th><th role="columnheader" scope="col">Part déductible</th><th role="columnheader" scope="col">Part non déductible</th></tr></thead>
                <tbody>
                  @for (v of a.versements; track $index) {
                    <tr role="row"><td role="cell" data-nom="Date">{{ jour(v.dateEncaissement) }}</td><td role="cell" data-nom="Contrat">{{ v.numeroContrat }}</td><td role="cell" data-nom="Montant" class="montant">{{ euros(v.montant) }}
                        @if (v.montantRembourse) {
                          <span class="rembourse" data-test="rembourse">{{ v.montantRembourse >= v.montant ? 'Remboursé' : 'Remboursé en partie : ' + euros(v.montantRembourse) }}</span>
                        }</td>
                      <td role="cell" data-nom="Part déductible" class="montant">{{ euros(v.partDeductible) }}</td><td role="cell" data-nom="Part non déductible" class="montant">{{ euros(v.partNonDeductible) }}</td></tr>
                  }
                </tbody>
              </table>
            } @else {
              <p data-test="aucun-versement">Aucun versement PER signé en {{ a.annee }}.</p>
            }
            <dl>
              <dt>Total déductible (estimation)</dt><dd data-test="total-deductible">{{ euros(a.totalDeductible) }}</dd>
              @if (a === s && s.plafondRestant !== null) {
                <dt>Plafond restant (estimation)</dt><dd data-test="plafond-restant">{{ euros(s.plafondRestant) }}</dd>
              }
              <dt>Économie d'impôt estimée (estimation)</dt><dd data-test="economie">{{ euros(a.economieEstimee) }}</dd>
            </dl>
            @if (a !== s) {
              <p class="information" data-test="explication-tmi">Économie estimée avec la TMI enregistrée à chaque versement.</p>
            }
            <p class="information" data-test="information-fiscale">{{ a.information }}</p>
          } @else {
            <p>Chargement…</p>
          }
        </section>

        <section class="carte">
          <h2>Mettre à jour ma situation</h2>
          <form (submit)="$event.preventDefault(); enregistrer()" novalidate data-test="formulaire">
            <label for="plafond">Plafond épargne retraite (€)
              <span class="aide">Total imprimé sur votre avis d’imposition : il peut dépasser 37 680 €.</span>
              <input id="plafond" name="plafond" type="text" inputmode="decimal" autocomplete="off" data-test="saisie-plafond"
                [value]="plafond()" (input)="plafond.set(valeur($event))"
                [attr.aria-invalid]="!!erreurs()['plafondEuros']" [attr.aria-describedby]="descriptionPlafond()" />
            </label>
            <app-erreur-champ pour="plafond" data-test="erreur-plafond" [message]="erreurs()['plafondEuros']" />
            @if (plafondEleve()) {
              <!-- Recette PO du 04/12/2026 : avertissement seulement, l'enregistrement reste possible. -->
              <p class="info" role="status" id="plafond-eleve" data-test="avertissement-plafond">{{ messagePlafondEleve }}</p>
            }
            <label for="annee">Année des versements concernés (sur votre avis : « plafond pour les cotisations versées en … »)
              <select id="annee" name="annee" data-test="saisie-annee" (change)="annee.set(nombre($event))"
                [attr.aria-invalid]="!!erreurs()['anneePlafond']" [attr.aria-describedby]="erreurs()['anneePlafond'] ? id('annee') : null">
                <option value="" [selected]="annee() === null">Choisissez</option>
                @for (a of annees(s.annee); track a) {
                  <option [value]="a" [selected]="annee() === a">{{ a }}</option>
                }
              </select>
            </label>
            <app-erreur-champ pour="annee" data-test="erreur-annee" [message]="erreurs()['anneePlafond']" />
            <label for="tmi">Taux marginal d'imposition (TMI)
              <select id="tmi" name="tmi" data-test="saisie-tmi" (change)="tmi.set(nombre($event))"
                [attr.aria-invalid]="!!erreurs()['tmi']" [attr.aria-describedby]="erreurs()['tmi'] ? id('tmi') : null">
                <option value="" [selected]="tmi() === null">Choisissez</option>
                @for (t of taux; track t) {
                  <option [value]="t" [selected]="tmi() === t">{{ t }} %</option>
                }
              </select>
            </label>
            <app-erreur-champ pour="tmi" data-test="erreur-tmi" [message]="erreurs()['tmi']" />
            @if (erreurPage()) {
              <p class="alerte" role="alert" data-test="erreur-page">{{ erreurPage() }}</p>
            }
            <button class="btn p" type="submit" data-test="enregistrer" [disabled]="envoi()">Enregistrer</button>
            @if (confirmation()) {
              <p class="info" role="status" data-test="enregistre">{{ confirmation() }}</p>
            }
          </form>
        </section>

        @if (s.historique.length) {
          <section class="carte" data-test="historique">
            <h2>Historique</h2>
            <table role="table">
              <caption>Valeurs successives, de la plus récente à la plus ancienne</caption>
              <thead><tr role="row"><th role="columnheader" scope="col">Date</th><th role="columnheader" scope="col">Plafond</th><th role="columnheader" scope="col">Versements concernés</th><th role="columnheader" scope="col">TMI</th><th role="columnheader" scope="col">Origine</th></tr></thead>
              <tbody>
                @for (h of s.historique; track $index) {
                  <tr role="row"><td role="cell" data-nom="Date">{{ quand(h.saisieLe) }}
                      @if (estEnVigueur(h, $first)) {
                        <span class="en-vigueur" data-test="ligne-en-vigueur">En vigueur</span>
                      }</td><td role="cell" data-nom="Plafond" class="montant">{{ euros(h.plafondEuros) }}</td><td role="cell" data-nom="Versements concernés">{{ h.anneePlafond ?? '—' }}</td>
                    <td role="cell" data-nom="TMI">{{ h.tmi === null ? '—' : h.tmi + ' %' }}</td><td role="cell" data-nom="Origine">{{ origine(h) }}</td></tr>
                }
              </tbody>
            </table>
          </section>
        }
      }
    </div>
  `,
  styles: `
    .situation-fiscale { display: grid; gap: 16px; }
    .retour-profil { justify-self: start; }
    .carte, form { display: grid; gap: 12px; justify-items: start; }
    label { display: grid; gap: 4px; font-weight: 700; }
    .aide { font-weight: 400; font-size: 13px; color: #475467; }
    dl { display: grid; grid-template-columns: max-content 1fr; gap: 6px 16px; margin: 0; }
    dt { font-weight: 700; }
    dd { margin: 0; }
    table { border-collapse: collapse; min-width: 280px; }
    caption { text-align: left; font-weight: 700; padding-bottom: 6px; }
    .en-vigueur { display: inline-block; font-size: 12px; font-weight: 700; padding: 1px 6px; border-radius: 6px; background: #eef6ff; white-space: nowrap; }
    .rembourse { display: block; white-space: normal; font-size: 13px; }
    th, td { text-align: left; padding: 4px 12px 4px 0; border-bottom: 1px solid #eef1f5; }
    .montant { white-space: nowrap; }
    .alerte { padding: 10px 14px; border-radius: 10px; background: #fef3f2; color: #b42318; font-weight: 700; }
    .info { padding: 10px 14px; border-radius: 10px; background: #eef6ff; }
    .information { font-size: 13px; color: #475467; }
    /* CU-574 : sur téléphone, valeur sous son libellé et tableaux en liste, chaque valeur précédée de son nom. */
    @media (max-width: 720px) {
      .situation-fiscale, .carte, form, label { grid-template-columns: minmax(0, 1fr); }
      .carte h2 { font-size: 24px; }
      label, input, select { max-width: 100%; box-sizing: border-box; }
      dl { grid-template-columns: minmax(0, 1fr); gap: 2px; }
      dd { margin-bottom: 8px; }
      thead { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
      table, caption, tbody { display: block; }
      table { width: 100%; min-width: 0; }
      tbody tr { display: flex; flex-direction: column; gap: 2px; padding: 8px 0; border-bottom: 1px solid #eef1f5; }
      tbody td, tbody .montant { padding: 0; border: 0; white-space: normal; }
      /* Le nom est déjà lu avec l'en-tête du tableau : pas répété aux lecteurs d'écran. */
      tbody td::before { content: attr(data-nom) ' : ' / ''; font-weight: 700; }
    }
  `,
})
export class SituationFiscalePage implements OnInit {
  private readonly service = inject(FiscaliteService);
  private readonly route = inject(ActivatedRoute);
  private readonly importAvis = viewChild(ImportAvis);

  protected readonly depuisProfil = this.route.snapshot.queryParamMap.get('import') === 'avis';
  protected readonly produit = ((p) => (p === 'PER' || p === 'AV' ? p : null))(this.route.snapshot.queryParamMap.get('produit'));
  protected readonly avisEnregistre = signal(false);
  protected readonly taux = TMI;
  protected readonly chargement = signal(true);
  protected readonly echecChargement = signal(false);
  protected readonly situation = signal<SituationFiscale | null>(null);
  /** CU-572 : année de la carte des versements ; passée, elle est lue à part (jamais deux réponses affichées à la fois). */
  protected readonly anneeChoisie = signal<number | null>(null);
  protected readonly anneePassee = signal<AnneeVersements | null>(null);
  protected readonly erreurAnnee = signal('');
  protected readonly annonce = signal('');
  protected readonly anneeAffichee = computed<AnneeVersements | null>(() => {
    const s = this.situation();
    return s?.annee === this.anneeChoisie() ? s : this.anneePassee();
  });
  private lectureAnnee?: Subscription;
  protected readonly plafond = signal('');
  protected readonly annee = signal<number | null>(null);
  protected readonly tmi = signal<number | null>(null);
  protected readonly erreurs = signal<Record<string, string>>({});
  protected readonly erreurPage = signal('');
  protected readonly confirmation = signal('');
  protected readonly envoi = signal(false);
  protected readonly euros = montant;
  protected readonly id = idErreur;
  protected readonly messagePlafondEleve = PLAFOND_ELEVE;
  /** Plafond saisi lisible et supérieur à 100 000 € : avertissement non bloquant. */
  protected readonly plafondEleve = computed(() => lireMontant(this.plafond()) > SEUIL_PLAFOND_ELEVE);
  /** Erreur et avertissement liés au champ pour les lecteurs d'écran (recette PO du 04/12/2026). */
  protected readonly descriptionPlafond = computed(() => {
    const ids = [this.erreurs()['plafondEuros'] ? idErreur('plafond') : '', this.plafondEleve() ? 'plafond-eleve' : ''].filter(Boolean);
    return ids.length ? ids.join(' ') : null;
  });

  ngOnInit(): void {
    this.charger();
  }

  protected charger(): void {
    this.chargement.set(true);
    this.echecChargement.set(false);
    this.erreurPage.set('');
    this.service.situation().subscribe({
      next: (s) => {
        this.afficher(s);
        this.chargement.set(false);
        if (this.depuisProfil) {
          setTimeout(() => this.importAvis()?.ouvrir());
        }
      },
      error: (refus: HttpErrorResponse) => {
        this.erreurPage.set(refus.error?.message ?? CHARGEMENT_IMPOSSIBLE);
        this.echecChargement.set(true);
        this.chargement.set(false);
      },
    });
  }

  /** CU-572 : la demande précédente est abandonnée : seule la dernière année choisie s'affiche. */
  protected choisirAnnee(annee: number): void {
    this.lectureAnnee?.unsubscribe();
    this.anneeChoisie.set(annee);
    this.anneePassee.set(null);
    this.erreurAnnee.set('');
    this.annonce.set('');
    const affichee = () => this.annonce.set(`Versements PER de ${annee} affichés.`);
    if (annee === this.situation()!.annee) {
      affichee();
      return;
    }
    this.lectureAnnee = this.service.versements(annee).subscribe({
      next: (v) => {
        this.anneePassee.set(v);
        affichee();
      },
      error: (refus: HttpErrorResponse) => this.erreurAnnee.set(refus.error?.message ?? ANNEE_ILLISIBLE),
    });
  }

  protected enregistrer(): void {
    this.envoi.set(true);
    this.erreurs.set({});
    this.erreurPage.set('');
    this.confirmation.set('');
    this.service.saisir({ plafondEuros: this.plafond(), anneePlafond: this.annee(), tmi: this.tmi() }).subscribe({
      next: (s) => {
        this.envoi.set(false);
        this.afficher(s);
        this.confirmation.set('Votre situation fiscale est enregistrée. L’ancienne valeur est conservée dans l’historique.');
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        const champs = refus.error?.champs ?? {};
        this.erreurs.set(champs);
        if (!Object.keys(champs).length) {
          this.erreurPage.set(refus.error?.message ?? ENREGISTREMENT_IMPOSSIBLE);
        }
      },
    });
  }

  /** Années proposées : celle de l'avis en cours et la précédente (décision D). */
  protected annees(anneeEnCours: number): number[] {
    return [anneeEnCours, anneeEnCours - 1];
  }

  /** CU-545 : origine affichée dans l'historique. */
  /** CU-576 : la saisie ou l'avis en vigueur ; sans aucun des deux, le questionnaire le plus récent (première ligne). */
  protected estEnVigueur(h: Situation, premiere: boolean): boolean {
    const enVigueur = this.situation()?.enVigueur;
    return !!enVigueur && (enVigueur.origine === 'QUESTIONNAIRE' ? premiere : h.id === enVigueur.id);
  }

  protected origine(h: Situation): string {
    switch (h.origine) {
      case 'QUESTIONNAIRE':
        return 'Questionnaire investisseur';
      case 'AVIS_IMPOSITION':
        return h.methode === 'OCR' ? 'Avis d’imposition (image)' : 'Avis d’imposition (texte)';
      default:
        return 'Saisie';
    }
  }

  protected jour(date: string): string {
    return jourMois(date);
  }

  protected quand(date: string | null): string {
    return date ? jourMois(date) : '';
  }

  protected valeur(event: Event): string {
    return (event.target as HTMLInputElement).value;
  }

  protected nombre(event: Event): number | null {
    const texte = (event.target as HTMLSelectElement).value;
    return texte === '' ? null : Number(texte);
  }

  /**
   * Le formulaire repart des valeurs en vigueur : la cliente ne change que ce qui a changé. CU-572 : la carte des
   * versements revient à l'année en cours.
   */
  protected afficher(s: SituationFiscale): void {
    this.situation.set(s);
    this.choisirAnnee(s.annee);
    this.annonce.set('');
    const v = s.enVigueur;
    this.plafond.set(v ? String(v.plafondEuros).replace('.', ',') : '');
    this.annee.set(v && v.anneePlafond !== null && this.annees(s.annee).includes(v.anneePlafond) ? v.anneePlafond : null);
    this.tmi.set(v?.tmi ?? null);
  }
}
