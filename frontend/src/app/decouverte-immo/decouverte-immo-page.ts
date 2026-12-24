import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { EMPTY, catchError, map, switchMap } from 'rxjs';
import { BoutonFonctionnalite } from '../fonctionnalites/bouton-fonctionnalite';
import { DossierImmoService } from '../dossier-immo/dossier-immo';
import { FonctionnalitesService } from '../fonctionnalites/fonctionnalites';
import { eurosAuCentime, pourcentage } from '../livret-a/parametres';
import { EntetePublique } from '../simulateurs/entete-publique';
import { STYLE_SIMULATEUR } from '../simulateurs/style-simulateur';
import { DecouverteImmo, DecouverteImmoService, versionDatee } from './decouverte-immo';

const CHARGEMENT_IMPOSSIBLE = 'La page n’a pas pu être chargée. Réessayez.';
const FICHIER = 'informations-pret-immobilier.pdf';

// CU-599 (IMMO-01) : /decouvrir-pret-immobilier, pour une visiteuse (en-tête public) et dans l'espace de la cliente. Suit
// l'interrupteur simulateur-credit-immo (refus 409 du backend). Rien à voir avec /decouvrir (PER et assurance vie).
@Component({
  selector: 'app-decouverte-immo-page',
  imports: [BoutonFonctionnalite, EntetePublique, RouterLink],
  template: `
    @if (!dansEspace) {
      <app-entete-publique suite="/decouvrir-pret-immobilier" />
    }
    <div [class.espace]="!dansEspace" [class.publique]="!dansEspace">
      <div class="page simulateur decouverte-immo">
        <div class="eyebrow">Crédits</div>
        <h1>Découvrir le prêt immobilier</h1>
        @if (contenu(); as c) {
          <div class="actions" data-test="actions">
            <app-bouton-fonctionnalite cle="simulateur-credit-immo" classe="btn p">Simuler mon projet</app-bouton-fonctionnalite>
            <app-bouton-fonctionnalite cle="demande-credit-immo" classe="btn o">{{ dossierEnCours() ? 'Reprendre' : 'Commencer' }} mon dossier</app-bouton-fonctionnalite>
          </div>
          @if (!dansEspace) {
            <p class="info" data-test="compte">Un compte est nécessaire pour déposer un dossier. <a routerLink="/" [state]="{ ouvrirCompte: true }" data-test="ouvrir-compte">Ouvrir mon compte</a></p>
          }
          @if (c.avertissement) { <p class="alerte" data-test="avertissement">{{ c.avertissement }}</p> }
          <div class="colonnes">
            @for (p of c.parties; track p.titre) {
              <section class="carte" data-test="partie">
                <h2>{{ p.titre }}</h2>
                @for (texte of p.paragraphes; track texte) { <p>{{ texte }}</p> }
                @if (p.etapes.length) {
                  <ol>@for (etape of p.etapes; track etape) { <li>{{ etape }}</li> }</ol>
                }
              </section>
            }
            <section class="carte" data-test="exemple">
              <h2>Un exemple</h2>
              @if (c.exemple; as e) {
                <p>Prêt de {{ euros(e.montant) }} sur {{ e.dureeAns }} ans, avec une caution, aux taux du jour.</p>
                <dl>
                  <dt>Mensualité, assurance comprise</dt><dd>{{ euros(e.mensualite) }}</dd>
                  <dt>TAEG</dt><dd>{{ taux(e.taegPct) }}</dd>
                  <dt>Coût total du crédit</dt><dd>{{ euros(e.coutTotal) }}</dd>
                  <dt>Montant total dû</dt><dd>{{ euros(e.totalDu) }}</dd>
                </dl>
                <p class="aide">TAEG : le coût total du crédit, exprimé en pourcentage par an. Exemple indicatif, qui ne vaut pas offre de prêt.</p>
              } @else {
                <p class="info">{{ c.exempleIndisponible }}</p>
              }
            </section>
          </div>
          <section class="carte" data-test="informations">
            <h2>Informations générales prévues par la loi</h2>
            <p class="aide" data-test="version">Articles L313-6 et R313-3 du Code de la consommation. {{ version(c) }}</p>
            @for (i of c.informations; track i.titre) {
              <h3>{{ i.titre }}</h3>
              @for (texte of i.paragraphes; track texte) { <p>{{ texte }}</p> }
            }
            <button class="btn p" type="button" data-test="telecharger" [disabled]="creation()" (click)="telecharger(c)">Télécharger ces informations (PDF)</button>
            @if (erreurPdf()) { <p class="alerte" role="alert" data-test="erreur-pdf">Le PDF n’a pas pu être créé. Réessayez.</p> }
          </section>
          <p class="info" data-test="engagement"><strong>{{ c.engagement }}</strong></p>
        } @else if (message()) {
          <section class="carte">
            <p class="erreur" role="alert" data-test="message">{{ message() }}</p>
            <button class="btn p" type="button" data-test="reessayer" (click)="charger()">Réessayer</button>
          </section>
        } @else {
          <p data-test="chargement">Chargement…</p>
        }
      </div>
    </div>
  `,
  styles: STYLE_SIMULATEUR + `
    .actions { display: flex; flex-wrap: wrap; gap: 12px; }
    h2 { font-size: 22px; margin-top: 0; } h3 { font-size: 16px; margin: 18px 0 4px; } .carte p { margin: 0 0 8px; }
    ol { margin: 0; padding-left: 20px; display: grid; gap: 6px; }
  `,
})
export class DecouverteImmoPage {
  private readonly service = inject(DecouverteImmoService);
  private readonly dossiers = inject(DossierImmoService);

  protected readonly dansEspace = inject(ActivatedRoute).snapshot.data['dansEspace'] === true;
  protected readonly euros = eurosAuCentime;
  protected readonly taux = pourcentage;
  protected readonly version = versionDatee;
  /** CU-600 : cliente connectée avec un dossier en cours ; sans réponse du serveur, « Commencer » mène à la même page. */
  protected readonly dossierEnCours = toSignal(this.dansEspace ? inject(FonctionnalitesService).etats().pipe(
    switchMap((etats) => (etats['demande-credit-immo'] ? this.dossiers.accueil() : EMPTY)),
    map((a) => a.dossiers.length > 0),
    catchError(() => EMPTY),
  ) : EMPTY, { initialValue: false });
  protected readonly contenu = signal<DecouverteImmo | null>(null);
  protected readonly message = signal('');
  protected readonly creation = signal(false);
  protected readonly erreurPdf = signal(false);

  constructor() {
    this.charger();
  }

  protected charger(): void {
    this.message.set('');
    this.service.lire().subscribe({
      next: (c) => this.contenu.set(c),
      error: (refus: HttpErrorResponse) => this.message.set(refus.error?.message ?? CHARGEMENT_IMPOSSIBLE),
    });
  }

  /** L'outil de création de PDF n'est chargé qu'au clic. */
  protected async telecharger(contenu: DecouverteImmo): Promise<void> {
    this.creation.set(true);
    this.erreurPdf.set(false);
    try {
      const { creerPdf } = await import('./informations-pdf');
      const adresse = URL.createObjectURL(new Blob([await creerPdf(contenu)], { type: 'application/pdf' }));
      const lien = document.createElement('a');
      lien.href = adresse;
      lien.download = FICHIER;
      lien.click();
      setTimeout(() => URL.revokeObjectURL(adresse));
    } catch {
      this.erreurPdf.set(true);
    } finally {
      this.creation.set(false);
    }
  }
}
