import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { GestionService, LIBELLE_MODE, LigneContrat, Produit } from '../gestion/gestion';
import { EstimationFiscaleBloc } from '../fiscalite/estimation-fiscale';
import { ErreurChamp } from '../pedagogie/erreur-champ';
import { SignatureSms } from '../signature/signature-sms';
import { lireMontant } from '../souscription/souscription-page';
import { jourMois, montant } from '../suivi/suivi';
import { SupportEligible, SupportsService } from '../supports/supports';
import { Choix, FONDS_EUROS, LigneCalculee, MESSAGE_FONDS_EUROS, Saisie, calculer, convertir, messageMinimumActuelle, selonParts } from './repartition';
import {
  DemandeRepartition, MESSAGE_MINIMUM, MINIMUM, PreparationVersement, VersementLibre, VersementLibreService,
} from './versement-libre';

type Etape = 'choix' | 'montant' | 'recapitulatif' | 'confirmation';
type ZoneErreur = 'page' | 'montant' | 'code';

const NOMS: Record<Produit, string> = { PER: 'PER', AV: 'Assurance vie' };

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

// AV-03 (CU-332) et PER-05 (CU-350) : « Verser sur mon contrat » (?contrat=<numéro>), décisions PO du 02/12/2026.
// V1 : montant → récapitulatif (compte débité, répartition, date d'investissement prévue, « Sans frais ») → signature
// par code SMS (composant partagé avec la souscription) → confirmation, avec le lien « Suivre mon contrat ». Rien n'est
// débité avant un code valide. V2 : 60 € minimum, contrôlé ici et par le serveur. Sans contrat dans l'adresse (action
// rapide « Verser ») : la cliente choisit d'abord son contrat. Refus du serveur affichés mot pour mot.
@Component({
  selector: 'app-versement-libre-page',
  imports: [RouterLink, ErreurChamp, SignatureSms, EstimationFiscaleBloc],
  template: `
    <div class="page versement-libre">
      <h1>Verser sur mon contrat</h1>
      @if (chargement()) {
        <p data-test="chargement">Chargement…</p>
      } @else if (echecChargement()) {
        <!-- Recette PO du 04/12/2026 : une erreur au chargement n'affiche que le message et « Réessayer ». -->
        <section class="carte" data-test="echec-chargement">
          <p class="alerte" role="alert" data-test="erreur-page">{{ erreur() }}</p>
          <button class="btn p" type="button" data-test="reessayer" (click)="charger()">Réessayer</button>
        </section>
      } @else {
        @if (erreur() && zoneErreur() === 'page') {
          <p class="alerte" role="alert" data-test="erreur-page">{{ erreur() }}</p>
        }
        @switch (etape()) {
          @case ('choix') {
            <section class="carte" data-test="choix-contrat">
              <h2>Sur quel contrat voulez-vous verser ?</h2>
              @if (contrats().length) {
                <ul class="contrats">
                  @for (c of contrats(); track c.numeroContrat) {
                    <li><a class="btn o" routerLink="/versement-libre" [queryParams]="{ contrat: c.numeroContrat }">{{ nom(c.produit) }} · {{ c.numeroContrat }}</a></li>
                  }
                </ul>
              } @else {
                <p data-test="aucun-contrat">Vous n'avez pas encore de PER ni d'assurance vie.</p>
              }
            </section>
          }
          @case ('montant') {
            @if (preparation(); as p) {
              <form class="carte" data-test="etape-montant" (submit)="continuer($event)">
                <h2>{{ nom(p.produit) }} · {{ p.numeroContrat }}</h2>
                <p>Prélevé sur votre compte courant Hi-Tech Bank <span class="compte">{{ p.compte }}</span>
                  (solde : <span class="montant">{{ euros(p.soldeCentimes / 100) }}</span>).</p>
                <label>Montant du versement (60 € minimum)
                  <input id="montant" data-test="montant" inputmode="decimal" [value]="saisie()" (input)="saisie.set(valeur($event))"
                    [attr.aria-invalid]="!!messageMontant()" [attr.aria-describedby]="messageMontant() ? 'montant-erreur' : null" />
                </label>
                <app-erreur-champ pour="montant" data-test="erreur-montant" [message]="messageMontant()" />
                @if (etatLibre(); as e) {
                  <fieldset class="repartition" data-test="repartition-libre">
                    <legend>Répartition de votre versement</legend>
                    @if (!e.profilValide) {
                      <p class="info" data-test="profil-a-revalider">Votre profil investisseur est à revalider : votre versement est placé sur le fonds en euros. <a routerLink="/profil" data-test="mettre-a-jour-profil">Mettez à jour votre profil</a> pour choisir vos supports.</p>
                    } @else {
                      @for (c of choixPossibles(); track c) {
                        <label class="choix"><input type="radio" name="choix" [attr.data-test]="'choix-' + c" [checked]="choix() === c" (change)="choixSaisi.set(c)" /> {{ libelleChoix(c) }}</label>
                      }
                      @if (messageActuelle()) {
                        <p class="alerte" role="alert" data-test="actuelle-indisponible">{{ messageActuelle() }}</p>
                      }
                      @switch (choix()) {
                        @case ('FONDS_EUROS') {
                          <p class="info" data-test="message-fonds-euros">{{ messageFondsEuros }}</p>
                        }
                        @case ('ACTUELLE') {
                          <ul class="lignes" data-test="lignes-actuelles">
                            @for (l of e.actuelle; track l.codeSupport; let i = $index) {
                              <li>{{ l.nom }}@if (l.nonCote) {{{ ' ' }}<span class="etiquette">non coté</span>} : {{ pourcent(l.partPct) }}@if (montantsActuels()[i] !== undefined) {{{ ' · ' }}<span class="montant">{{ euros(montantsActuels()[i]) }}</span>}</li>
                            }
                          </ul>
                        }
                        @case ('NOUVELLE') {
                          <div class="bascule" role="group" aria-label="Saisie de la répartition">
                            <button type="button" data-test="saisie-pourcentage" [class.actif]="saisieRepartition() === 'POURCENTAGE'" [attr.aria-pressed]="saisieRepartition() === 'POURCENTAGE'" (click)="basculer('POURCENTAGE')">En %</button>
                            <button type="button" data-test="saisie-montant" [class.actif]="saisieRepartition() === 'MONTANT'" [attr.aria-pressed]="saisieRepartition() === 'MONTANT'" (click)="basculer('MONTANT')">En €</button>
                          </div>
                          <ul class="lignes" data-test="lignes-nouvelles">
                            @for (l of lignes(); track $index; let i = $index) {
                              <li>
                                <select [attr.data-test]="'support-' + i" [attr.aria-label]="'Support, ligne ' + (i + 1)" (change)="changerLigne(i, 'codeSupport', valeur($event))">
                                  <option value="" [selected]="!l.codeSupport">Choisissez un support</option>
                                  <option [value]="fondsEuros" [selected]="l.codeSupport === fondsEuros">Fonds en euros</option>
                                  @for (s of supports(); track s.codeIsin) {
                                    <option [value]="s.codeIsin" [selected]="l.codeSupport === s.codeIsin">{{ s.nom }}{{ s.nonCote ? ' — non coté' : '' }}</option>
                                  }
                                </select>
                                @if (nonCote(l.codeSupport)) {
                                  <span class="etiquette" [attr.data-test]="'non-cote-' + i">non coté</span>
                                }
                                <input class="court" inputmode="decimal" [attr.data-test]="'valeur-' + i" [attr.aria-label]="(saisieRepartition() === 'POURCENTAGE' ? 'Part en %' : 'Montant en €') + ', ligne ' + (i + 1)" [value]="l.valeur" (input)="changerLigne(i, 'valeur', valeur($event))" />
                                {{ saisieRepartition() === 'POURCENTAGE' ? '%' : '€' }}
                                @if (calcul().lignes[i]; as c) {
                                  <span class="calcule" [attr.data-test]="'calcule-' + i">{{ saisieRepartition() === 'POURCENTAGE' ? euros(c.montant) : pourcent(c.partPct) }}</span>
                                }
                                @if (lignes().length > 1) {
                                  <button type="button" class="lien" [attr.data-test]="'retirer-' + i" [attr.aria-label]="libelleRetirer(i, l.codeSupport)" (click)="retirerLigne(i)">Retirer</button>
                                }
                              </li>
                            }
                          </ul>
                          <button type="button" class="lien" data-test="ajouter-ligne" (click)="ajouterLigne()">Ajouter un support</button>
                          @if (messageRepartition()) {
                            <p class="alerte" role="alert" data-test="erreur-repartition">{{ messageRepartition() }}</p>
                          }
                        }
                      }
                    }
                  </fieldset>
                }
                <button class="btn p" type="submit" data-test="continuer" [disabled]="!peutContinuer() || envoi()">Continuer</button>
              </form>
            }
          }
          @case ('recapitulatif') {
            @if (versement(); as v) {
              <section class="carte" data-test="recapitulatif">
                <h2>Récapitulatif</h2>
                <dl>
                  <dt>Contrat</dt><dd>{{ nom(v.produit) }} · {{ v.numeroContrat }} · gestion {{ mode(v) }}</dd>
                  <dt>Montant</dt><dd data-test="recap-montant"><span class="montant">{{ euros(v.montant) }}</span>
                    <button class="lien" type="button" data-test="modifier" (click)="modifier()">Modifier</button></dd>
                  <dt>Compte débité</dt><dd data-test="recap-compte">Compte courant Hi-Tech Bank <span class="compte">{{ v.compte }}</span></dd>
                  <dt>Date d'investissement prévue</dt><dd data-test="recap-date">{{ jour(v.dateInvestissementPrevue) }}</dd>
                  <dt>Frais</dt><dd data-test="sans-frais">Sans frais</dd>
                  @if (v.nonDeductible) {
                    <dt>Fiscalité</dt><dd data-test="non-deductible">Non déductible du revenu</dd>
                  }
                </dl>
                <table data-test="repartition">
                  <caption>Répartition de votre versement</caption>
                  <thead><tr><th scope="col">Support</th>@if (avecParts(v)) {<th scope="col">Part</th>}<th scope="col">Montant</th></tr></thead>
                  <tbody>
                    @for (l of v.repartition; track l.codeSupport) {
                      <tr><td>{{ l.nom }}@if (l.nonCote) {{{ ' ' }}<span class="etiquette">non coté</span>}</td>@if (avecParts(v)) {<td data-test="recap-part">{{ l.partPct === null || l.partPct === undefined ? '' : pourcent(l.partPct) }}</td>}<td class="montant">{{ euros(l.montant) }}</td></tr>
                    }
                  </tbody>
                </table>
                <app-estimation-fiscale [estimation]="v.estimationFiscale" />
              </section>
              <section class="carte" data-test="signature">
                <h2>Signer mon versement</h2>
                <app-signature-sms [codeEnvoye]="!!v.codeEnvoyeLe" [envoi]="envoi()" [erreur]="zoneErreur() === 'code' ? erreur() : ''"
                  libelleSigner="Signer et verser" (codeDemande)="envoyerCode()" (signe)="signer($event)" />
                @if (message()) {
                  <p class="info" role="status" data-test="message">{{ message() }}</p>
                }
              </section>
            }
          }
          @case ('confirmation') {
            @if (versement(); as v) {
              <section class="carte" data-test="confirmation">
                <h2>Votre versement est enregistré</h2>
                <p>Versement de <span class="montant">{{ euros(v.montant) }}</span> sur votre {{ nom(v.produit) }} {{ v.numeroContrat }},
                  prélevé sur votre compte courant. Investissement prévu le {{ jour(v.dateInvestissementPrevue) }}.</p>
                <p>Il apparaît dans « En cours » jusqu'à son investissement.</p>
                <app-estimation-fiscale [estimation]="v.estimationFiscale" />
                <a class="btn p" data-test="suivre" routerLink="/suivi" [queryParams]="{ contrat: v.numeroContrat }">Suivre mon contrat</a>
              </section>
            }
          }
        }
      }
    </div>
  `,
  styles: `
    .versement-libre { display: grid; gap: 16px; }
    form, .carte { display: grid; gap: 12px; justify-items: start; }
    label { display: grid; gap: 4px; font-weight: 700; }
    dl { display: grid; grid-template-columns: max-content 1fr; gap: 6px 16px; margin: 0; }
    dt { font-weight: 700; }
    dd { margin: 0; }
    table { border-collapse: collapse; min-width: 280px; }
    caption { text-align: left; font-weight: 700; padding-bottom: 6px; }
    th, td { text-align: left; padding: 4px 12px 4px 0; border-bottom: 1px solid #eef1f5; }
    .montant, .compte { white-space: nowrap; }
    .etiquette { font-size: 12px; padding: 1px 6px; border-radius: 6px; background: #f2f4f7; }
    .contrats { list-style: none; padding: 0; margin: 0; display: grid; gap: 8px; }
    .alerte { padding: 10px 14px; border-radius: 10px; background: #fef3f2; color: #b42318; font-weight: 700; }
    .info { padding: 10px 14px; border-radius: 10px; background: #eef6ff; }
    .repartition { display: grid; gap: 8px; border: 1px solid #eef1f5; border-radius: 10px; padding: 12px 16px; }
    legend { font-weight: 700; }
    .choix { display: flex; gap: 8px; align-items: center; font-weight: 400; }
    .lignes { list-style: none; padding: 0; margin: 0; display: grid; gap: 8px; }
    .lignes li { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
    .court { width: 90px; }
    .calcule { color: #475467; }
    .bascule { display: flex; gap: 4px; }
    .bascule .actif { font-weight: 700; text-decoration: underline; }
  `,
})
export class VersementLibrePage {
  private readonly service = inject(VersementLibreService);
  private readonly gestion = inject(GestionService);
  private readonly catalogue = inject(SupportsService);
  private readonly contrat = inject(ActivatedRoute).snapshot.queryParamMap.get('contrat');
  /**
   * Un identifiant par versement : une nouvelle saisie remplace la précédente, un double envoi ne débite qu'une fois.
   * Versement abandonné (code expiré sans signature, PO 03/12/2026) : nouvel identifiant, la tentative suivante crée
   * un nouveau versement.
   */
  private id = crypto.randomUUID();

  protected readonly chargement = signal(true);
  protected readonly etape = signal<Etape>('choix');
  protected readonly contrats = signal<LigneContrat[]>([]);
  protected readonly preparation = signal<PreparationVersement | null>(null);
  protected readonly versement = signal<VersementLibre | null>(null);
  protected readonly saisie = signal('');
  protected readonly envoi = signal(false);
  protected readonly erreur = signal('');
  protected readonly message = signal('');
  protected readonly zoneErreur = signal<ZoneErreur>('page');
  /** Chargement de la page en échec (contrat ou liste des contrats) : message et « Réessayer » seulement. */
  protected readonly echecChargement = signal(false);

  // GL-01 (CU-525), décisions PO du 03/12/2026 : répartition d'un versement en gestion libre (interrupteur
  // « repartition-gestion-libre »). Le serveur refait le calcul et fait foi ; ici, les mêmes règles pour guider la saisie.
  protected readonly fondsEuros = FONDS_EUROS;
  protected readonly messageFondsEuros = MESSAGE_FONDS_EUROS;
  protected readonly supports = signal<SupportEligible[]>([]);
  protected readonly choixSaisi = signal<Choix | null>(null);
  protected readonly saisieRepartition = signal<Saisie>('POURCENTAGE');
  protected readonly lignes = signal<LigneSaisie[]>([{ codeSupport: FONDS_EUROS, valeur: '' }]);
  protected readonly etatLibre = computed(() => {
    const etat = this.preparation()?.repartitionLibre;
    return etat?.active ? etat : null;
  });
  private readonly montantVerse = computed(() => {
    const valeur = lireMontant(this.saisie());
    return Number.isNaN(valeur) || valeur < MINIMUM ? null : valeur;
  });
  /** Montants de la répartition actuelle pour le montant saisi (vide tant que le montant n'est pas valable). */
  protected readonly montantsActuels = computed(() => {
    const e = this.etatLibre();
    const total = this.montantVerse();
    if (!e || !e.actuelle.length || total === null) {
      return [] as number[];
    }
    return selonParts(total, e.actuelle.map((l) => l.codeSupport), e.actuelle.map((l) => l.partPct)).map((l) => l.montant);
  });
  /** Pourquoi « Selon ma répartition actuelle » n'est pas proposée : support retiré ou inadapté, ou ligne sous le minimum. */
  protected readonly messageActuelle = computed(() => {
    const e = this.etatLibre();
    if (!e || !e.actuelle.length) {
      return '';
    }
    if (e.actuelleIndisponible) {
      return e.actuelleIndisponible;
    }
    return this.montantsActuels().some((m) => Math.round(m * 100) < Math.round(e.minimumParSupport * 100)) ? messageMinimumActuelle(e.minimumParSupport) : '';
  });
  protected readonly choixPossibles = computed<Choix[]>(() => {
    const e = this.etatLibre();
    if (!e || !e.profilValide) {
      return ['FONDS_EUROS'];
    }
    if (!e.actuelle.length) {
      return ['FONDS_EUROS', 'NOUVELLE'];
    }
    return this.messageActuelle() ? ['NOUVELLE'] : ['ACTUELLE', 'NOUVELLE'];
  });
  /** Choix de la cliente s'il est encore possible, sinon le premier proposé (actuelle, ou fonds en euros par défaut). */
  protected readonly choix = computed<Choix>(() => {
    const saisi = this.choixSaisi();
    return saisi && this.choixPossibles().includes(saisi) ? saisi : this.choixPossibles()[0];
  });
  protected readonly calcul = computed<{ lignes: LigneCalculee[]; erreur: string }>(() => {
    const e = this.etatLibre();
    const total = this.montantVerse();
    if (!e || this.choix() !== 'NOUVELLE' || total === null) {
      return { lignes: [], erreur: '' };
    }
    const lignes = this.lignes();
    return calculer(total, this.saisieRepartition(), lignes.map((l) => l.codeSupport), lignes.map((l) => lireMontant(l.valeur)), e.minimumParSupport);
  });
  /** Message sous la nouvelle répartition, dès que toutes les lignes ont une valeur (pas pendant la saisie). */
  protected readonly messageRepartition = computed(() =>
    this.lignes().every((l) => l.valeur.trim() !== '') ? this.calcul().erreur : '',
  );

  /** V2 : message sous le champ dès que la saisie est sous le minimum, ou le refus du serveur pour le montant. */
  protected readonly messageMontant = computed(() => {
    const texte = this.saisie().trim();
    const valeur = lireMontant(texte);
    if (texte !== '' && (Number.isNaN(valeur) || valeur < MINIMUM)) {
      return Number.isNaN(valeur) ? 'Saisissez un montant en euros et centimes.' : MESSAGE_MINIMUM;
    }
    return this.zoneErreur() === 'montant' ? this.erreur() : '';
  });
  protected readonly peutContinuer = computed(() => {
    if (this.montantVerse() === null) {
      return false;
    }
    // GL-01 : « Continuer » désactivé tant que la nouvelle répartition est incomplète ou fausse (total, minimum).
    return this.choix() !== 'NOUVELLE' || (this.calcul().lignes.length > 0 && this.calcul().erreur === '');
  });

  protected readonly euros = montant;
  protected readonly jour = jourMois;

  constructor() {
    this.charger();
  }

  /** Charge le contrat de l'adresse, ou la liste des contrats ; relancé par « Réessayer ». */
  protected charger(): void {
    this.chargement.set(true);
    this.echecChargement.set(false);
    this.erreur.set('');
    if (this.contrat) {
      this.service.preparer(this.contrat).subscribe({
        next: (p) => {
          this.preparation.set(p);
          if (p.repartitionLibre?.active && p.repartitionLibre.profilValide) {
            // CAT-01B : supports éligibles au profil ; en cas d'échec, seul le fonds en euros est proposé.
            this.catalogue.lister(p.produit).subscribe({ next: (d) => this.supports.set(d.supports), error: () => this.supports.set([]) });
          }
          this.etape.set('montant');
          this.chargement.set(false);
        },
        error: (refus: HttpErrorResponse) => {
          this.refuser(refus, 'page');
          this.echecChargement.set(true);
          this.chargement.set(false);
        },
      });
    } else {
      this.gestion.contrats().subscribe({
        next: (c) => {
          this.contrats.set(c);
          this.chargement.set(false);
        },
        error: (refus: HttpErrorResponse) => {
          this.refuser(refus, 'page');
          this.echecChargement.set(true);
          this.chargement.set(false);
        },
      });
    }
  }

  protected nom(produit: Produit): string {
    return NOMS[produit];
  }

  protected mode(v: VersementLibre): string {
    return LIBELLE_MODE[v.mode].toLowerCase();
  }

  protected continuer(event: Event): void {
    event.preventDefault();
    if (!this.peutContinuer() || this.envoi()) {
      return;
    }
    this.appeler(this.service.saisir(this.id, this.preparation()!.numeroContrat, lireMontant(this.saisie()), this.demandeRepartition()), 'montant', '');
  }

  protected libelleChoix(choix: Choix): string {
    return LIBELLES_CHOIX[choix];
  }

  protected pourcent(valeur: number): string {
    return `${valeur.toLocaleString('fr-FR', { maximumFractionDigits: 2 })}\u00a0%`;
  }

  protected avecParts(v: VersementLibre): boolean {
    return v.repartition.some((l) => l.partPct !== null && l.partPct !== undefined);
  }

  /** Nom accessible de « Retirer » : la ligne et son support (recette PO du 04/12/2026). */
  protected libelleRetirer(index: number, code: string): string {
    const nom = code === FONDS_EUROS ? 'Fonds en euros' : this.supports().find((s) => s.codeIsin === code)?.nom;
    return `Retirer la ligne ${index + 1}${nom ? ', ' + nom : ''}`;
  }

  protected nonCote(code: string): boolean {
    return this.supports().some((s) => s.codeIsin === code && s.nonCote);
  }

  protected changerLigne(index: number, champ: keyof LigneSaisie, valeur: string): void {
    this.lignes.update((lignes) => lignes.map((l, i) => (i === index ? { ...l, [champ]: valeur } : l)));
  }

  protected ajouterLigne(): void {
    this.lignes.update((lignes) => [...lignes, { codeSupport: '', valeur: '' }]);
  }

  protected retirerLigne(index: number): void {
    this.lignes.update((lignes) => lignes.filter((_, i) => i !== index));
  }

  /** Bascule % ↔ € : les valeurs déjà saisies sont converties pour le montant versé (vidées si le montant manque). */
  protected basculer(vers: Saisie): void {
    if (vers === this.saisieRepartition()) {
      return;
    }
    const lignes = this.lignes();
    const nombres = lignes.map((l) => (l.valeur.trim() === '' ? Number.NaN : lireMontant(l.valeur)));
    const converties = nombres.every((n) => Number.isNaN(n))
      ? nombres
      : convertir(this.montantVerse() ?? Number.NaN, vers, lignes.map((l) => l.codeSupport), nombres);
    this.saisieRepartition.set(vers);
    this.lignes.set(lignes.map((l, i) => ({ ...l, valeur: Number.isNaN(converties[i]) ? '' : converties[i].toFixed(2).replace('.', ',') })));
  }

  /** Choix envoyé avec le montant : rien hors gestion libre (le serveur applique alors les règles de la gestion). */
  private demandeRepartition(): DemandeRepartition | null {
    if (!this.etatLibre()) {
      return null;
    }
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

  protected modifier(): void {
    this.erreur.set('');
    this.message.set('');
    this.etape.set('montant');
  }

  protected envoyerCode(): void {
    this.appeler(this.service.envoyerCode(this.id), 'code', 'Un code vous a été envoyé par SMS.');
  }

  protected signer(code: string): void {
    this.appeler(this.service.signer(this.id, code), 'code', '');
  }

  protected valeur(event: Event): string {
    return (event.target as HTMLInputElement).value;
  }

  private appeler(appel: Observable<VersementLibre>, zone: ZoneErreur, texte: string): void {
    this.zoneErreur.set(zone);
    this.envoi.set(true);
    this.erreur.set('');
    this.message.set('');
    appel.subscribe({
      next: (v) => {
        this.envoi.set(false);
        this.versement.set(v);
        this.message.set(texte);
        this.etape.set(v.statut === 'SIGNE' ? 'confirmation' : 'recapitulatif');
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.refuser(refus, zone);
      },
    });
  }

  /** Refus du serveur mot pour mot (récapitulatif changé : la cliente le recalcule par « Modifier »). */
  private refuser(refus: HttpErrorResponse, zone: ZoneErreur): void {
    this.erreur.set(refus.error?.message ?? 'Votre demande n’a pas pu être enregistrée. Réessayez.');
    if (refus.status === 410 && this.preparation()) {
      // Versement abandonné : retour à l'étape « montant », montant conservé ; « Continuer » crée un nouveau versement.
      this.id = crypto.randomUUID();
      this.versement.set(null);
      this.message.set('');
      this.zoneErreur.set('page');
      this.etape.set('montant');
      return;
    }
    if (refus.status === 409 && zone === 'code') {
      // PER-08 (décision F) et GL-01 : versement changé depuis le récapitulatif ; le récapitulatif affiché est rechargé
      // (nouvelle estimation fiscale, code à redemander), le message du serveur reste affiché.
      this.service.consulter(this.id).subscribe({ next: (v) => this.versement.set(v), error: () => undefined });
    }
    // Un refus de profil ou de solde concerne tout le versement : affiché en haut de l'étape « montant ».
    this.zoneErreur.set(refus.status === 409 && zone === 'montant' ? 'page' : zone);
  }
}
