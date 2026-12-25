import { NgTemplateOutlet } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { BoutonFonctionnalite } from '../fonctionnalites/bouton-fonctionnalite';
import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { LIBELLE_MODE, PROFILS, ouvertLe } from '../gestion/gestion';
import { Mention } from '../pedagogie/mention';
import { TauxFondsEuros } from '../supports/taux-fonds-euros';
import { DetailContrat, LIBELLES_FRAIS, LigneSupport, SuiviService, gainSigne, jourMois, montant, pourcentageSigne, sens } from './suivi';

type Etat = 'chargement' | 'affiche' | 'refuse' | 'indisponible';

// AV-09 (CU-334) et PER-10 (CU-317) : « Suivre mon contrat » (?contrat=<numéro>). Épargne par support (parts, PMP,
// somme investie, valeur actuelle, gain, variation, part du contrat), fonds en euros (taux et crédit des intérêts en
// paramètres), taux de frais du contrat (CU-529), historique des versements et versements en cours. Aucun calcul ici :
// tout vient de GET /suivi/contrats/{numero} (décisions PO du 02/12/2026, S1 à S10).
@Component({
  selector: 'app-suivi-page',
  imports: [Mention, NgTemplateOutlet, RouterLink, TauxFondsEuros, BoutonFonctionnalite],
  template: `
    <div class="page suivi">
      @switch (etat()) {
        @case ('chargement') {
          <p>Chargement…</p>
        }
        @case ('refuse') {
          <p class="erreur" role="alert" data-test="refus">Ce contrat n'est pas accessible.</p>
          <p><a routerLink="/espace" fragment="contrats">Revenir à mes contrats</a></p>
        }
        @case ('indisponible') {
          <p class="erreur" role="alert">Le suivi de votre contrat est momentanément indisponible. Réessayez plus tard.</p>
        }
        @case ('affiche') {
          @let d = detail()!;
          <h1>{{ d.produit === 'PER' ? 'Mon PER' : 'Mon assurance vie' }} <span class="numero">{{ d.numeroContrat }}</span></h1>
          <p class="lead">Gestion {{ gestion(d) }} · <span data-test="ouverture">{{ ouvertLe(d.produit, d.ouvertLe) }}</span></p>
          @if (d.produit === 'PER') {
            <!-- PER-08 (CU-315, décision A) : accès à « Ma situation fiscale » depuis le PER. -->
            <p data-test="lien-situation-fiscale">
              <app-bouton-fonctionnalite cle="situation-fiscale" classe="lien">Ma situation fiscale : plafond, TMI et part déductible</app-bouton-fonctionnalite>
            </p>
          }

          <div class="synthese" data-test="synthese">
            <div><span>Valeur de mon épargne au {{ jourMois(d.dateValorisation) }}</span><b data-test="total">{{ montant(d.total) }}</b></div>
            <div><span>Somme investie</span><b data-test="somme-investie">{{ montant(d.sommeInvestie) }}</b></div>
          </div>

          <h2>Mon épargne par support</h2>
          @if (d.reequilibrageDemandeLe) {
            <!-- CU-544 règle 6 : ordres d'arbitrage « demandé » ou « en cours », exécutés par la chaîne de nuit. -->
            <p class="reequilibrage" role="status" data-test="reequilibrage-en-cours">Rééquilibrage en cours depuis le {{ jourParis(d.reequilibrageDemandeLe) }}</p>
          }
          @if (d.supports.length === 0) {
            <p class="detail" data-test="sans-epargne">Aucun versement n'a encore été exécuté sur ce contrat.</p>
          } @else {
            <div class="defilement">
              <table class="supports" data-test="supports">
                <thead>
                  <tr>
                    <th scope="col">Support</th>
                    <th scope="col">Parts</th>
                    <th scope="col">Prix moyen d'achat</th>
                    <th scope="col">Somme investie</th>
                    <th scope="col">Valeur liquidative</th>
                    <th scope="col">Valeur actuelle</th>
                    <th scope="col">Gain</th>
                    <th scope="col">Variation</th>
                    <th scope="col">Part du contrat</th>
                  </tr>
                </thead>
                <tbody>
                  @for (l of d.supports; track l.codeSupport) {
                    <tr [attr.data-support]="l.codeSupport">
                      <th scope="row">
                        {{ l.nom }}
                        @if (l.retire) {
                          <span class="retire" data-test="retire">retiré du catalogue</span>
                        }
                      </th>
                      <td>{{ l.nombreParts == null ? '—' : parts(l.nombreParts) }}</td>
                      <td>@if (l.prixMoyen == null) {—} @else {<span class="montant">{{ montant(l.prixMoyen) }}</span>}</td>
                      <td><span class="montant">{{ montant(l.sommeInvestie) }}</span></td>
                      <td data-test="vl">@if (l.valeurLiquidative == null) {—} @else {<span class="montant">{{ montant(l.valeurLiquidative) }}</span> au {{ jourMois(l.dateVl!) }}}</td>
                      <td><span class="montant">{{ montant(l.valeurActuelle) }}</span></td>
                      <td [class]="sens(l.gain)" data-test="gain">@if (l.gain == null) {—} @else {<span class="montant">{{ gainSigne(l.gain) }}</span>{{ l.gainPct == null ? '' : ' (' + pourcentageSigne(l.gainPct) + ')' }}}</td>
                      <td [class]="sens(l.variationPct)" data-test="variation">{{ variation(l) }}@if (variation(l) !== '—' && l.gainDuJour != null) { · <span class="montant">{{ gainSigne(l.gainDuJour) }}</span>}</td>
                      <td data-test="part">{{ partDuContrat(l.partPct) }}</td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          }

          <h2>Fonds en euros</h2>
          <app-taux-fonds-euros [produit]="d.produit" />
          <app-mention cle="interets-fonds-euros" />

          <h2>Unités de compte</h2>
          <app-mention cle="perte-capital-uc" />
          <app-mention cle="performances-passees" />
          @if (d.produit === 'PER') {
            <app-mention cle="gains-per" />
          }

          @if (d.frais.length) {
            <h2>Frais de mon contrat</h2>
            <ul class="frais" data-test="frais">
              @for (f of d.frais; track f.type) {
                <li>{{ libellesFrais[f.type] }} : <b>{{ taux(f.tauxPct) }} par an</b></li>
              }
            </ul>
          }

          @if (d.arbitrages?.length) {
            <!-- AV-08 (CU-339) / PER-12 (CU-319) : arbitrages demandés par la cliente (pas ceux d'un rééquilibrage). -->
            <h2>Mes arbitrages</h2>
            <div class="defilement">
            <table class="versements" data-test="arbitrages">
              <thead><tr><th scope="col">Supports</th><th scope="col">Montant</th><th scope="col">Statut</th><th scope="col">Dates</th></tr></thead>
              <tbody>
                @for (a of d.arbitrages; track a.id) {
                  <tr [attr.data-arbitrage]="a.id">
                    <td>{{ a.nomDepart }} → {{ a.nomArrivee }}</td>
                    <td><span class="montant">{{ montant(a.montant) }}</span>@if (a.estimation) {{{ " " }}<span class="motif">estimation</span>}</td>
                    <td data-test="statut-arbitrage">{{ statutArbitrage(a.statut) }}@if (a.motif) {<span class="motif" data-test="motif-arbitrage">{{ a.motif }}. Le montant est de nouveau disponible sur le support de départ.</span>}@if (a.achatAVenir) {<span class="motif" data-test="achat-a-venir">Vente effectuée, achat à venir. Ce montant n'est pas compté dans la valeur de l'épargne en attendant.</span>}</td>
                    <td>Exécution prévue {{ a.aPartirDu ? 'à partir du' : 'le' }} {{ jourMois(a.dateExecutionPrevue) }}@if (a.dateValeur) { · date de valeur le {{ jourMois(a.dateValeur) }}}</td>
                  </tr>
                }
              </tbody>
            </table>
            </div>
          }

          @if (d.rachats?.length) {
            <!-- AV-11 (CU-340) : estimation, puis montants réels de chaque virement. -->
            <h2>Mes rachats</h2>
            @for (r of d.rachats; track r.id) {
              <section [attr.data-rachat]="r.id">
                <h3>Rachat de <span class="montant">{{ montant(r.estimation.montant) }}</span>, demandé le {{ jourParis(r.demandeLe) }}</h3>
                <p class="detail">Exécution prévue {{ r.aPartirDu ? 'à partir du' : 'le' }} {{ jourMois(r.dateExecutionPrevue) }}.</p>
                <div class="defilement">
                <table class="versements" data-test="rachat-supports">
                  <thead><tr><th scope="col">Support</th><th scope="col">Montant</th><th scope="col">Statut</th></tr></thead>
                  <tbody>
                    @for (s of r.supports; track s.codeSupport) {
                      <tr>
                        <td>{{ s.nom }}</td>
                        <td><span class="montant">{{ montant(s.montant) }}</span>@if (s.estimation) {{{ " " }}<span class="motif">estimation</span>}</td>
                        <td data-test="statut-rachat">{{ statutArbitrage(s.statut) }}@if (s.motif) {<span class="motif" data-test="motif-rachat">{{ s.motif }}. Rien n'est versé pour ce support : le montant est de nouveau disponible.</span>}</td>
                      </tr>
                    }
                  </tbody>
                </table>
                </div>
                <div class="defilement">
                <table class="versements" data-test="rachat-montants">
                  <thead><tr><th scope="col">Montants</th><th scope="col">Racheté</th><th scope="col">Gains</th><th scope="col">Abattement</th><th scope="col">Impôt</th><th scope="col">Prélèvements sociaux</th><th scope="col">Net</th></tr></thead>
                  <tbody>
                    <tr data-test="rachat-estimation"><td>Estimation à la demande</td><ng-container *ngTemplateOutlet="montants; context: { $implicit: r.estimation }" /></tr>
                    @for (v of r.virements; track $index) {
                      <tr data-test="rachat-virement"><td>{{ v.verseLe ? 'Réel, viré le ' + jourMois(v.verseLe) : 'Réel, virement en cours' }}</td><ng-container *ngTemplateOutlet="montants; context: { $implicit: v.montants }" /></tr>
                    }
                  </tbody>
                </table>
                </div>
              </section>
            }
            <ng-template #montants let-m>
              <td><span class="montant">{{ montant(m.montant) }}</span></td><td><span class="montant">{{ montant(m.gains) }}</span></td>
              <td><span class="montant">{{ montant(m.abattement) }}</span></td>
              <td>@if (m.impot === null) {Non prélevé (barème)} @else {<span class="montant">{{ montant(m.impot) }}</span>}</td>
              <td><span class="montant">{{ montant(m.prelevementsSociaux) }}</span></td><td><strong class="montant">{{ montant(m.net) }}</strong></td>
            </ng-template>
          }

          <h2>Mes versements</h2>
          @if (d.versementsEnCours.length) {
            <h3>En cours</h3>
            <div class="defilement">
            <table class="versements" data-test="versements-en-cours">
              <thead><tr><th scope="col">Support</th><th scope="col">Montant</th><th scope="col">Dates</th></tr></thead>
              <tbody>
                @for (v of d.versementsEnCours; track v.id) {
                  <tr><td>{{ v.support }}</td><td><span class="montant">{{ montant(v.montant) }}</span></td><td>Versé le {{ v.verseLe ? jourMois(v.verseLe) : jourParis(v.demandeLe) }} · investissement prévu le {{ jourMois(v.dateExecutionPrevue) }}</td></tr>
                }
              </tbody>
            </table>
            </div>
            <p class="detail">Les versements en cours ne sont comptés ni dans la valeur de l'épargne ni dans la somme investie.</p>
          }
          @if (d.versementsRejetes.length) {
            <!-- PO 02/12/2026 (V9) : versement rejeté à l'exécution, remboursé sur le compte courant. -->
            <h3>Rejetés</h3>
            <div class="defilement">
            <table class="versements" data-test="versements-rejetes">
              <thead><tr><th scope="col">Support</th><th scope="col">Montant</th><th scope="col">Exécution prévue le</th><th scope="col">Statut</th></tr></thead>
              <tbody>
                @for (v of d.versementsRejetes; track v.id) {
                  <tr><td>{{ v.support }}</td><td><span class="montant">{{ montant(v.montant) }}</span></td><td>{{ jourMois(v.dateExecutionPrevue) }}</td>
                    <td>{{ v.rembourse ? 'Rejeté – remboursé' : 'Rejeté' }}@if (v.motif) {{{ ' ' }}<span class="motif">{{ v.motif }}</span>}</td></tr>
                }
              </tbody>
            </table>
            </div>
          }
          @if (d.versements.length) {
            <div class="defilement">
            <table class="versements" data-test="versements">
              <thead><tr><th scope="col">Dates</th><th scope="col">Support</th><th scope="col">Montant</th></tr></thead>
              <tbody>
                @for (v of d.versements; track $index) {
                  <!-- PO 04/12/2026 : date du versement (encaissement) et date d'investissement. -->
                  <tr><td>{{ v.verseLe ? 'Versé le ' + jourMois(v.verseLe) + ' · investi le ' + jourMois(v.date) : 'Investi le ' + jourMois(v.date) }}</td><td>{{ v.support }}</td><td><span class="montant">{{ montant(v.montant) }}</span></td></tr>
                }
              </tbody>
            </table>
            </div>
          } @else if (d.versementsEnCours.length || d.versementsRejetes.length) {
            <!-- PO 02/12/2026 : versement en cours (ou rejeté), aucun exécuté. -->
            <p class="detail" data-test="versements-a-venir">Vos versements apparaîtront ici une fois investis.</p>
          } @else {
            <!-- PO 02/12/2026 : ni versement exécuté ni versement en cours. -->
            <p class="detail" data-test="aucun-versement">Aucun versement pour le moment.</p>
          }
        }
      }
    </div>
  `,
  styles: `
    .numero { font-size: 0.6em; color: #5b6880; font-weight: 400; }
    .synthese { display: flex; gap: 24px; flex-wrap: wrap; margin: 12px 0 20px; }
    .synthese div { display: flex; flex-direction: column; }
    .synthese b { font-size: 22px; }
    .defilement { overflow-x: auto; }
    table { border-collapse: collapse; width: 100%; margin: 8px 0 16px; }
    th, td { text-align: left; padding: 6px 8px; border-bottom: 1px solid #e3e8f0; vertical-align: top; }
    .retire { display: block; font-size: 12px; font-weight: 400; color: #8a4b00; }
    .motif { display: block; font-size: 12px; color: #5b6880; }
    .reequilibrage { padding: 10px 12px; border-radius: 10px; background: #fff4e5; color: #8a4b00; }
    .hausse { color: #137333; }
    .baisse { color: #b3261e; }
    .frais { padding-left: 18px; }
    /* PO 02/12/2026 : un montant ne passe jamais à la ligne, dans aucune colonne. */
    .montant, .synthese b { white-space: nowrap; }
  `,
})
export class SuiviPage {
  protected readonly ouvertLe = ouvertLe;
  private readonly suivi = inject(SuiviService);
  protected readonly etat = signal<Etat>('chargement');
  protected readonly detail = signal<DetailContrat | null>(null);
  protected readonly libellesFrais = LIBELLES_FRAIS;
  protected readonly montant = montant;
  protected readonly gainSigne = gainSigne;
  protected readonly pourcentageSigne = pourcentageSigne;
  protected readonly jourMois = jourMois;
  protected readonly sens = sens;

  constructor() {
    const numero = inject(ActivatedRoute).snapshot.queryParamMap.get('contrat') ?? '';
    if (!numero) {
      this.etat.set('refuse');
      return;
    }
    this.suivi.detail(numero).subscribe({
      next: (d) => {
        this.detail.set(d);
        this.etat.set('affiche');
      },
      error: (erreur: HttpErrorResponse) => {
        // 401 : retour à la connexion par l'intercepteur sessionFermee (CU-169).
        if (erreur.status === 403) {
          this.etat.set('refuse');
        } else if (erreur.status !== 401) {
          this.etat.set('indisponible');
        }
      },
    });
  }

  protected gestion(d: DetailContrat): string {
    return d.mode === 'LIBRE' ? 'libre' : `${LIBELLE_MODE[d.mode].toLowerCase()} · profil ${PROFILS[d.profil]}`;
  }

  /** S2 : « +0,78 % (Variation du 01/12 au 02/12) · +25,20 € » ; « — » si une seule VL est connue. */
  protected variation(l: LigneSupport): string {
    if (l.variationPct == null || l.variationDepuis == null || l.dateVl == null) {
      return '—';
    }
    // Le gain du jour est ajouté par le gabarit, dans un montant insécable.
    return `${pourcentageSigne(l.variationPct)} (Variation du ${jourMois(l.variationDepuis, false)} au ${jourMois(l.dateVl, false)})`;
  }

  protected parts(valeur: number): string {
    return valeur.toLocaleString('fr-FR', { maximumFractionDigits: 6 });
  }

  protected partDuContrat(valeur: number): string {
    return `${valeur.toFixed(2).replace('.', ',')} %`;
  }

  protected taux(valeur: number): string {
    return `${valeur.toFixed(2).replace('.', ',')} %`;
  }

  /** « Demandé », « En cours », « Exécuté », « Rejeté ». */
  protected statutArbitrage(statut: string): string {
    return statut.charAt(0).toUpperCase() + statut.slice(1);
  }

  /** Date d'une demande, à Paris : « 02/12/2026 ». */
  protected jourParis(iso: string): string {
    return new Date(iso).toLocaleDateString('fr-FR', { timeZone: 'Europe/Paris' });
  }
}
