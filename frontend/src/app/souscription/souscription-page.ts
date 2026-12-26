import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, effect, inject, signal } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { BoutonFonctionnalite } from '../fonctionnalites/bouton-fonctionnalite';
import { CartesGestion, MODES } from '../gestion/cartes-gestion';
import { ModeGestion, PROFILS, ProfilGestion } from '../gestion/gestion';
import { BrouillonSouscription } from '../tunnel/brouillon';
import { SaisiesEnCours } from '../session/saisies-en-cours';
import { CleEtape, Tunnel, lienEtape } from '../tunnel/tunnel';
import { ErreurChamp } from '../pedagogie/erreur-champ';
import { EstimationFiscaleBloc } from '../fiscalite/estimation-fiscale';
import { SignatureSms } from '../signature/signature-sms';
import { Observable } from 'rxjs';
import { euros, eurosAuCentime } from '../livret-a/parametres';
import { LIBELLES_FRAIS } from '../suivi/suivi';
import { ListeSupports } from '../supports/liste-supports';
import { SupportsDisponibles, SupportsService } from '../supports/supports';
import { Repartition, SaisieRepartition } from '../versement-libre/saisie-repartition';
import { effacerSimulation, lireSimulation } from '../simulateur-av/simulateur-av';
import { effacerSimulationPer, lireSimulationPer } from '../simulateur-per/simulateur-per';
import { SaisieEnCours, enPart } from '../clause-deces/clause';
import { SaisieClause } from '../clause-deces/saisie-clause';
import { AbandonSouscription, MessageAbandon } from './abandon-souscription';
import { ChoixContrat, ChoixSouscription } from './choix-contrat';
import { DOCUMENTS_NON_LUS, ESTIMATION_CHANGEE, EstimationSimulation, EtapeACorriger, EtatSouscription, FRAIS_MIS_A_JOUR, GESTION_CHANGEE, ORIGINES, OrigineFonds, Produit, SouscriptionService, lireMontant } from './souscription';

type ZoneErreur = 'page' | 'versement' | 'gestion' | 'code';
/** Étapes du tunnel saisies sur cette page. */
type EtapeSaisie = 'versement' | 'gestion' | 'supports';
const ETAPES: Record<EtapeACorriger, EtapeSaisie> = { VERSEMENT: 'versement', GESTION: 'gestion', SUPPORTS: 'supports' };
type Etat = 'chargement' | 'affiche' | 'indisponible';

const TEXTES: Record<Produit, { titre: string; nom: string; versement: string; minimum: string; compartiment: string }> = {
  PER: {
    titre: 'Souscrire mon PER',
    nom: 'le PER',
    versement: 'Mon premier versement',
    minimum: 'Le premier versement minimum est de 100 €',
    compartiment: ', sur le compartiment 1 (versements volontaires)',
  },
  AV: {
    titre: 'Souscrire mon assurance vie',
    nom: 'l’assurance vie',
    versement: 'Mon versement initial',
    minimum: 'Le versement initial minimum est de 100 €',
    compartiment: '',
  },
};

export { lireMontant };

// CU-312 (PER-04) et CU-330 (AV-01) : souscrire son PER ou son assurance vie (?produit=PER|AV) après « Continuer » sur
// la page Découvrir. Profil non validé : renvoi vers le questionnaire. Premier versement (100 € au moins, depuis le
// compte courant) et origine des fonds, clause bénéficiaire facultative (quotes-parts à 100 %),
// CU-705 : cliente qui a déjà un contrat du produit : elle choisit d'abord entre verser dessus et en ouvrir un nouveau.
// Puis signature par code SMS (valable 5 minutes ; 3 codes erronés : 30 minutes de blocage). Refus : message du backend.
@Component({
  selector: 'app-souscription-page',
  imports: [BoutonFonctionnalite, RouterLink, Tunnel, ErreurChamp, SignatureSms, EstimationFiscaleBloc, CartesGestion, SaisieRepartition, ListeSupports, SaisieClause, ChoixContrat, AbandonSouscription, MessageAbandon],
  template: `
    <div class="page souscription">
      @if (choix()) {
        @if (abandonnee()) {
          <app-message-abandon />
        }
        <app-choix-contrat [etat]="donnees()!" (continuer)="suivre()" (abandonnee)="abandon($event)" />
      } @else if (abandonnee()) {
        <h1>{{ textes.titre }}</h1>
        <app-message-abandon />
        <p><a class="btn o" routerLink="/espace">Retour à mon espace</a></p>
      } @else {
      <app-tunnel [produit]="produit" [etape]="etapeTunnel()" [etat]="donnees()" [autonome]="false">
      <h1>{{ textes.titre }}</h1>

      @if (message()) {
        <p class="succes" role="status">{{ message() }}</p>
      }
      @if (erreur() && zoneErreur() === 'page') {
        <p class="erreur" role="alert">{{ erreur() }}</p>
      }

      @switch (etat()) {
        @case ('chargement') {
          <p>Chargement…</p>
        }
        @case ('indisponible') {
          <p class="erreur" role="alert">La souscription est momentanément indisponible. Réessayez plus tard.</p>
        }
        @case ('affiche') {
          @if (donnees()!.etape === 'SIGNEE') {
            <!-- Lot 5, étape 5 : confirmation (PER-04, AV-01, TECH-08). -->
            <section class="carte" data-test="signee">
              <h2>Votre contrat est ouvert</h2>
              <!-- PO 30/11 : sans le mode de gestion, qui peut avoir changé depuis la signature. -->
              <p>Contrat n° {{ donnees()!.numeroContrat }}</p>
              @if (donnees()!.montant !== null) {
                <p data-test="investi">Votre versement de {{ eurosAuCentime(donnees()!.montant!) }} sera investi à la prochaine valeur liquidative.</p>
              }
              <app-estimation-fiscale [estimation]="donnees()!.estimationFiscale" />
              <p>Vos documents : <a routerLink="/decouvrir" [queryParams]="{ produit, lecture: 1 }">document d’informations clés et fiche produit</a>.</p>
              <p class="boutons">
                <!-- CU-540 : ouvre le suivi du contrat souscrit. -->
                <a class="btn p" data-test="voir-contrat" routerLink="/suivi" [queryParams]="{ contrat: donnees()!.numeroContrat }">Voir mon contrat</a>
              </p>
            </section>
          } @else if (donnees()!.profil !== 'VALIDE') {
            <p class="carte" data-test="profil-requis">
              Votre profil investisseur doit être complété ou revalidé avant de souscrire.
              <a routerLink="/profil">Compléter mon profil</a>
            </p>
          } @else if (donnees()!.messageControle && !ouverte()) {
            <!-- CU-10 : PPE en attente, gel des avoirs (sans la raison), service sans réponse ou refus du responsable. -->
            <section class="carte" data-test="controle">
              <p role="status">{{ donnees()!.messageControle }}</p>
              @if (donnees()!.statutControle === 'REFUSE') {
                <p>Aucun contrat n’a été créé. <button class="lien" type="button" data-test="nouvelle-demande" (click)="ouvrir('versement')">Faire une nouvelle demande</button></p>
              }
            </section>
          } @else if (etapeTunnel() === 'versement') {
            @if (reprise() ? null : simulee; as s) {
              <!-- CU-548, CU-555 : simulation gardée dans ce navigateur, versement initial pré-rempli. CU-708 : capital
                   recalculé par le serveur ; l'encadré décrit la simulation, même si le montant est changé ensuite. -->
              <section class="info" data-test="votre-simulation">
                <h2>Votre simulation</h2>
                @if (estimation(); as e) {
                  <p>Capital estimé {{ s.echeance }} : <strong>{{ euros(e.capital) }}</strong>, avec {{ s.versements }}. Ce capital est recalculé avec les frais et les hypothèses de
                    Hi-Tech Bank@if (e.age !== null) { et votre âge ({{ e.age }} ans)}, en gestion pilotée, profil {{ libelleProfil(e.profil).toLowerCase() }}. Les frais et rendements saisis dans le simulateur ne sont pas repris.</p>
                } @else {
                  <p>Vous avez simulé {{ s.versements }}, {{ s.duree }}.@if (estimation() === null) { Le capital estimé n’a pas pu être recalculé.}</p>
                }
                @if (s.programme) {
                  <p data-test="programme-indisponible">Le versement programmé n’est pas encore disponible@if (estimation()) { : le capital estimé suppose qu’il sera mis en place}.</p>
                }
              </section>
            }
            <form class="carte" data-test="versement" (submit)="continuer($event)" (input)="erreur.set('')" (change)="erreur.set('')">
              <h2>{{ textes.versement }}</h2>
              <p>Prélevé sur votre compte courant Hi-Tech Bank à la signature{{ textes.compartiment }}.</p>
              <label>Montant (€)
                <input id="montant" data-test="montant" inputmode="decimal" [value]="montant()" (input)="saisirMontant($event)"
                  [attr.aria-invalid]="sousLeMinimum()" [attr.aria-describedby]="sousLeMinimum() ? 'montant-erreur' : null" />
              </label>
              @if (sousLeMinimum()) {
                <app-erreur-champ pour="montant" data-test="minimum" [message]="textes.minimum" />
              }
              <fieldset>
                <legend>Origine des fonds</legend>
                @for (origine of origines; track origine.code) {
                  <label class="choix">
                    <input type="radio" name="origine" [value]="origine.code" [checked]="origineFonds() === origine.code"
                      (change)="origineFonds.set(origine.code)" />
                    {{ origine.libelle }}
                  </label>
                }
              </fieldset>
              @if (origineFonds() === 'AUTRE') {
                <label>Précisez
                  <input data-test="precision" maxlength="200" [value]="precision()" (input)="precision.set(valeur($event))" />
                </label>
              }
              @if (clausePerdue()) {
                <!-- CU-343, PO 23/12/2026 : interrupteur désactivé après son choix ; jamais retiré sans le lui dire. -->
                <p class="info" data-test="clause-perdue">Votre choix de bénéficiaires n’est plus disponible pour le moment : si vous continuez sans désigner de personne, le capital entrera dans votre succession.</p>
              }
              @if (clauseSaisissable()) {
                <app-saisie-clause [etat]="clause" (modifiee)="erreur.set('')" />
              }
              <p>
                <app-bouton-fonctionnalite cle="versements-programmes" classe="lien">Programmer des versements</app-bouton-fonctionnalite>
              </p>
              @if (erreur() && zoneErreur() === 'versement') {
                <app-erreur-champ pour="versement" data-test="erreur-versement" [message]="erreur()" />
              }
              <button class="btn p" type="submit" data-test="continuer" [disabled]="!peutContinuer() || envoi()"
                [attr.aria-describedby]="erreur() && zoneErreur() === 'versement' ? 'versement-erreur' : null">Continuer</button>
            </form>
          } @else if (etapeTunnel() === 'gestion') {
            @if (donnees()!.gestion?.regles; as regles) {
              <!-- CU-528 : mode de gestion choisi avant la signature, pilotée présélectionnée. -->
              <form class="carte" data-test="gestion" (submit)="continuerGestion($event)">
                <h2>Ma gestion</h2>
                <p>Votre versement de <strong class="montant">{{ eurosAuCentime(donnees()!.montant!) }}</strong> sera investi selon votre choix.
                  <button class="lien" type="button" data-test="retour-versement" (click)="ouvrir('versement')">Modifier mon versement</button></p>
                <app-cartes-gestion [mode]="mode()" (modeChange)="changerGestion($event, profil())" [profil]="profil()" (profilChange)="changerGestion(mode(), $event)" [profilInvestisseur]="regles.profilInvestisseur" [mandat]="regles.mandat" />
                @if (mode() === 'LIBRE') {
                  <p class="info" data-test="libre-suite">Vous choisirez vos supports à l’étape suivante.</p>
                }
                @if (erreurGestion('GESTION')) {
                  <app-erreur-champ pour="gestion" data-test="erreur-gestion" [message]="erreurGestion('GESTION')" />
                }
                <button class="btn p" type="submit" data-test="continuer-gestion" [disabled]="envoi()">Continuer</button>
              </form>
            }
          } @else if (etapeTunnel() === 'supports') {
            <form class="carte" data-test="supports" (submit)="continuerSupports($event)">
              <h2>Mes supports</h2>
              <p>Répartissez votre versement de <strong class="montant">{{ eurosAuCentime(donnees()!.montant!) }}</strong>.
                <button class="lien" type="button" data-test="retour-gestion" (click)="ouvrir('gestion')">Modifier ma gestion</button></p>
              @if (supports() === undefined) {
                <p>Chargement…</p>
              } @else {
                @if (messageSupports()) {
                  <p class="info" role="status" data-test="message-supports">{{ messageSupports() }}</p>
                }
                <fieldset>
                  <legend>Répartition de votre versement</legend>
                  <app-saisie-repartition [etat]="repartition" [supports]="supportsProposes()" />
                </fieldset>
              }
              @if (erreurGestion('SUPPORTS')) {
                <app-erreur-champ pour="supports" data-test="erreur-supports" [message]="erreurGestion('SUPPORTS')" />
              }
              <button class="btn p" type="submit" data-test="continuer-supports" [disabled]="!repartition.valide() || supports() === undefined || envoi()">Continuer</button>
            </form>
            @if (supportsProposes().length > 0) {
              <section class="carte" data-test="liste-supports">
                <h2>Supports disponibles</h2>
                <app-liste-supports [supports]="supportsProposes()" [fraisContratPct]="supports()!.fraisContratPct" />
              </section>
            }
          } @else {
            <section class="carte" data-test="signature">
              <h2>Signer mon contrat</h2>
              <p>{{ textes.versement }} : <strong class="montant">{{ eurosAuCentime(donnees()!.montant!) }}</strong>, {{ libelleOrigine() }}.
                <button class="lien" type="button" data-test="modifier" (click)="ouvrir('versement')">Modifier</button></p>
              @if (clauseSaisissable() || clausePerdue()) {
                <p data-test="recap-clause">{{ resumeClause() }}
                  <button class="lien" type="button" data-test="modifier-clause" (click)="ouvrir('versement')">Modifier</button></p>
              }
              @if (donnees()!.gestion; as g) {
                <!-- CU-528 : ce qui sera appliqué à la signature. -->
                <p data-test="recap-gestion">Mode de gestion : <strong>{{ libelleMode(g.mode) }}</strong>@if (g.profil) {, profil {{ libelleProfil(g.profil) }}}.
                  <button class="lien" type="button" data-test="modifier-gestion" (click)="ouvrir('gestion')">Modifier<span class="sr-only"> ma gestion</span></button></p>
                <!-- Rôles explicites : sur téléphone, les lignes sont empilées (CSS) et resteraient sinon muettes. -->
                <table role="table" data-test="recap-repartition">
                  <caption>Répartition de votre versement
                    <button class="lien" type="button" data-test="modifier-repartition" (click)="ouvrir(g.mode === 'LIBRE' ? 'supports' : 'gestion')">Modifier<span class="sr-only"> ma répartition</span></button></caption>
                  <thead><tr role="row"><th role="columnheader" scope="col">Support</th><th role="columnheader" scope="col">Part</th><th role="columnheader" scope="col">Montant</th></tr></thead>
                  <tbody>
                    @for (l of g.repartition; track l.codeSupport) {
                      <tr role="row"><td role="cell">{{ l.nom }}@if (l.nonCote) {{{ ' ' }}<span class="etiquette">non coté</span>}</td><td role="cell" class="montant">{{ taux(l.partPct) }}</td><td role="cell" class="montant">{{ eurosAuCentime(l.montant) }}</td></tr>
                    }
                  </tbody>
                </table>
              }
              @if (donnees()!.frais?.length) {
                <!-- CU-539 : frais lus dans les conditions en vigueur, celles copiées dans le contrat à la signature. -->
                <div data-test="recap-frais">
                  <h3>Frais de votre contrat</h3>
                  @if (fraisMisAJour()) {
                    <p class="alerte" role="alert" data-test="frais-mis-a-jour">{{ fraisMisAJour() }}</p>
                  }
                  <ul class="frais">
                    @for (f of donnees()!.frais; track f.type) {
                      <li>{{ libellesFrais[f.type] }} : <b>{{ taux(f.tauxPct) }} par an</b></li>
                    }
                  </ul>
                </div>
              }
              <!-- PER-08 (CU-315) : part déductible du versement initial PER (estimation). -->
              <app-estimation-fiscale [estimation]="donnees()!.estimationFiscale" />
              <!-- AV-03 / PER-05 (PO 02/12/2026, V1) : composant de signature partagé avec le versement libre. -->
              <app-signature-sms [codeEnvoye]="!!donnees()!.codeEnvoyeLe" [envoi]="envoi()"
                [erreur]="zoneErreur() === 'code' ? erreur() : ''" (codeDemande)="envoyerCode()" (signe)="signer($event)" />
            </section>
          }
        }
      }
      @if (donnees(); as d) {
        @if (d.souscriptionId && d.etape !== 'SIGNEE' && !d.messageControle) {
          <app-abandon-souscription [produit]="produit" [souscriptionId]="d.souscriptionId" (abandonnee)="abandon($event)" />
        }
      }
      </app-tunnel>
      }
    </div>
  `,
  styles: `
    .info { padding: 12px 14px; border-radius: 12px; background: #eef6ff; border: 1px solid #c7defa; }
    .boutons { display: flex; flex-wrap: wrap; gap: 12px; }
    label { display: grid; grid-template-columns: minmax(0, 1fr); gap: 4px; min-width: 0; font-weight: 700; }
    .choix { display: flex; gap: 8px; align-items: center; font-weight: 400; }
    fieldset { min-width: 0; }
    table { border-collapse: collapse; }
    caption { text-align: left; font-weight: 700; padding-bottom: 6px; }
    th, td { text-align: left; padding: 4px 12px 4px 0; border-bottom: 1px solid #eef1f5; }
    .montant { white-space: nowrap; }
    @media (max-width: 560px) {
      thead { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
      table, caption, tbody { display: block; }
      tbody tr { display: flex; flex-wrap: wrap; justify-content: space-between; padding: 8px 0; border-bottom: 1px solid #eef1f5; }
      tbody tr td { padding: 0; border: 0; }
      tbody tr td:first-child { flex: 0 0 100%; }
    }
    .etiquette { font-size: 12px; padding: 1px 6px; border-radius: 6px; background: #f2f4f7; }
  `,
})
export class SouscriptionPage {
  private readonly service = inject(SouscriptionService);
  private readonly brouillons = inject(BrouillonSouscription);
  /** CU-571 : cliente connectée à l'ouverture de la page (vérifiée par la garde) ; ses saisies ne sont qu'à elle. */
  private readonly cliente = inject(SaisiesEnCours).cliente;
  private readonly router = inject(Router);
  private readonly catalogue = inject(SupportsService);
  protected readonly produit: Produit =
    inject(ActivatedRoute).snapshot.queryParamMap.get('produit') === 'AV' ? 'AV' : 'PER';
  protected readonly textes = TEXTES[this.produit];
  protected readonly origines = ORIGINES;
  protected readonly eurosAuCentime = eurosAuCentime;
  /** Encadré « Votre simulation » : montants comme dans le simulateur (« 22 800 € »). */
  protected readonly euros = euros;
  protected readonly libellesFrais = LIBELLES_FRAIS;
  /** CU-548 : simulation d'assurance vie gardée dans ce navigateur (24 h) ; absente ou expirée : rien d'affiché. */
  private readonly simulation = this.produit === 'AV' ? lireSimulation() : null;
  /** CU-555 : simulation PER gardée dans ce navigateur (24 h) ; absente ou expirée : rien d'affiché. */
  private readonly simulationPer = this.produit === 'PER' ? lireSimulationPer() : null;
  protected readonly simulee = this.decrireSimulation();
  /** CU-708 : undefined : recalcul en cours ; null : impossible, l'encadré s'affiche sans capital. */
  protected readonly estimation = signal<EstimationSimulation | null | undefined>(undefined);

  private readonly choixFait = inject(ChoixSouscription);
  /** CU-705 : la cliente a déjà un contrat de ce produit et n'a pas encore choisi. */
  protected readonly choix = signal(false);
  protected readonly abandonnee = signal(false);
  /** Souscription commencée avant cette visite : la simulation gardée ne la concerne pas. */
  protected readonly reprise = signal(false);

  /** « 0,70 % ». */
  protected taux(valeur: number): string {
    return `${valeur.toFixed(2).replace('.', ',')} %`;
  }
  /** Étape rouverte par la cliente (« Modifier ») ; vide : l'étape se déduit de l'état du serveur. */
  protected readonly ouverte = signal<EtapeSaisie | null>(null);
  /**
   * Lot 5, CU-528 : étape du tunnel. Un choix de gestion qui ne convient plus (montant, profil, support) ramène à
   * l'étape à corriger ; une souscription sans mode enregistré passe par « Ma gestion ».
   */
  protected readonly etapeTunnel = computed<CleEtape>(() => {
    const d = this.donnees();
    if (d?.etape === 'SIGNEE') {
      return 'confirmation';
    }
    if (d?.etape !== 'SIGNATURE') {
      return 'versement';
    }
    const ouverte = this.ouverte();
    if (ouverte || d.messageControle || !d.gestion) {
      return ouverte ?? 'signature';
    }
    if (!d.gestion.choisieLe || d.gestion.etapeACorriger === 'GESTION') {
      return 'gestion';
    }
    return d.gestion.etapeACorriger === 'SUPPORTS' ? 'supports' : 'signature';
  });
  protected readonly etat = signal<Etat>('chargement');
  protected readonly donnees = signal<EtatSouscription | null>(null);
  /** Lot 7 : où afficher le refus du serveur : à côté du formulaire du versement, du code SMS, ou en haut. */
  protected readonly zoneErreur = signal<ZoneErreur>('page');
  protected readonly montant = signal('');
  /** CU-708 : montant repris de la simulation et jamais modifié ; ce n'est pas une saisie à garder. */
  private readonly montantSimule = signal(false);
  protected readonly origineFonds = signal<OrigineFonds | null>(null);
  protected readonly precision = signal('');
  /** CU-343 : clause bénéficiaire, saisie par le composant partagé avec la page du contrat signé. */
  protected readonly clause = new SaisieEnCours();
  /** Choix enregistré qui ne peut plus être signé (interrupteur désactivé entre-temps). */
  protected readonly clausePerdue = computed(() => !this.clause.standard()
    && (this.clause.type() === 'STANDARD' || (this.produit === 'PER' && this.clause.type() === 'NOMMEE')));
  /** Interrupteur désactivé : personnes nommées pour l'assurance vie seulement, comme avant CU-343 / CU-620. */
  protected readonly clauseSaisissable = computed(() => this.produit === 'AV' || !!this.clause.standard());
  protected readonly mode = signal<ModeGestion>('PILOTEE');
  protected readonly profil = signal<ProfilGestion>('EQUILIBRE');
  /** CAT-01B : supports éligibles, lus à l'étape « Mes supports » ; undefined : lecture en cours, null : en échec. */
  protected readonly supports = signal<SupportsDisponibles | null | undefined>(undefined);
  private readonly aEtapeSupports = computed(() => this.etapeTunnel() === 'supports');
  /** CU-348 : aucun support proposé (PPE en attente, gel des avoirs) ou répartition désactivée. */
  protected readonly supportsProposes = computed(() => {
    const s = this.supports();
    return s && !s.message && this.donnees()?.gestion?.regles?.repartitionActive ? s.supports : [];
  });
  protected readonly messageSupports = computed(() => {
    const s = this.supports();
    return s === null ? 'La liste des supports est momentanément indisponible : seul le fonds en euros est proposé.' : (s?.message ?? '');
  });
  /** Répartition saisie en gestion libre, mêmes règles que le versement libre (GL-01, CU-525). */
  protected readonly repartition = new Repartition(
    computed(() => this.donnees()?.montant ?? null),
    computed(() => ({
      active: true, profilValide: this.supportsProposes().length > 0, minimumParSupport: this.donnees()?.gestion?.regles?.minimumParSupport ?? 0,
      actuelle: [], actuelleIndisponible: null,
    })),
  );
  protected readonly envoi = signal(false);
  protected readonly message = signal('');
  protected readonly erreur = signal('');
  /** CU-539 : « Les frais de votre contrat ont été mis à jour… », affiché au-dessus des nouveaux taux. */
  protected readonly fraisMisAJour = signal('');
  protected readonly sousLeMinimum = computed(() => {
    const montant = lireMontant(this.montant());
    return this.montant().trim() !== '' && (Number.isNaN(montant) || montant < (this.donnees()?.minimum ?? 100));
  });
  protected readonly peutContinuer = computed(() =>
    this.montant().trim() !== '' && !this.sousLeMinimum() && this.origineFonds() !== null
    && (this.origineFonds() !== 'AUTRE' || this.precision().trim() !== '')
    && (!this.clauseSaisissable() || this.clause.valide()));
  protected readonly libelleOrigine = computed(() => {
    const d = this.donnees();
    const libelle = ORIGINES.find((o) => o.code === d?.origineFonds)?.libelle.replace(' (à préciser)', '') ?? '';
    return d?.originePrecision ? `${libelle} : ${d.originePrecision}` : libelle;
  });
  protected readonly resumeClause = computed(() => {
    const d = this.donnees();
    if (d?.typeClause === 'STANDARD') {
      return `Clause bénéficiaire standard : « ${d.texteClause} ».`;
    }
    const beneficiaires = d?.beneficiaires ?? [];
    return beneficiaires.length === 0
      ? 'Aucun bénéficiaire désigné : le capital entrera dans votre succession.'
      : `Bénéficiaires : ${beneficiaires.map((b) => `${b.prenom} ${b.nom} (${enPart(b.quotePartPct)})`).join(', ')}.`;
  });

  constructor() {
    effect(() => {
      if (!this.abandonnee() && (this.donnees()?.etape === 'VERSEMENT' || this.ouverte() === 'versement')) {
        this.brouillons.garder(this.cliente, this.produit, { montant: this.montantSimule() ? '' : this.montant(), origineFonds: this.origineFonds(), precision: this.precision(), typeClause: this.clause.type(), lignes: this.clause.lignes() });
      }
    });
    effect(() => {
      if (this.aEtapeSupports()) {
        this.supports.set(undefined);
        this.catalogue.lister(this.produit, true).subscribe({ next: (s) => this.supports.set(s), error: () => this.supports.set(null) });
      }
    });
    this.service.etat(this.produit).subscribe({
      next: (donnees) => {
        this.reprise.set(donnees.montant !== null);
        if (this.choixFait.aFaire(donnees)) {
          this.donnees.set(donnees);
          this.choix.set(true);
          return;
        }
        this.entrer(donnees);
      },
      error: () => this.etat.set('indisponible'),
    });
  }

  private decrireSimulation(): { echeance: string; duree: string; versements: string; programme: boolean } | null {
    const av = this.simulation;
    const per = this.simulationPer;
    if (!av && !per) {
      return null;
    }
    const reguliers: [number, string][] = av
      ? [[av.frequence === 'AUCUNE' ? 0 : av.versementProgramme, av.frequence === 'MENSUELLE' ? 'mois' : 'trimestre']]
      : [[per!.versementMensuel, 'mois'], [per!.versementAnnuel, 'an']];
    const programmes = reguliers.filter(([montant]) => montant > 0).map(([montant, periode]) => `${euros(montant)} par ${periode}`);
    const initial = (av ?? per!).versementInitial;
    const versements = [...(initial > 0 ? [`un versement initial de ${euros(initial)}`] : []), ...programmes].join(', ').replace(/, (?=[^,]*$)/, ' et ');
    const annees = av ? `${av.dureeAns} an${av.dureeAns > 1 ? 's' : ''}` : '';
    return {
      echeance: av ? `dans ${annees}` : `à ${per!.ageDepart} ans`, duree: av ? `pendant ${annees}` : `jusqu’à ${per!.ageDepart} ans`,
      versements, programme: programmes.length > 0,
    };
  }

  private entrer(donnees: EtatSouscription): void {
    if (!this.etapeSautee(donnees)) {
      this.afficher(donnees);
      this.etat.set('affiche');
      const simulation = this.simulation ?? this.simulationPer;
      if (simulation && donnees.etape === 'VERSEMENT' && !this.reprise()) {
        this.service.estimer(this.produit, simulation).subscribe({ next: (e) => this.estimation.set(e), error: () => this.estimation.set(null) });
      }
    }
  }

  protected saisirMontant(event: Event): void {
    this.montantSimule.set(false);
    this.montant.set(this.valeur(event));
  }

  /** CU-705 : nouveau contrat (documents à relire) ou souscription non signée reprise. */
  protected suivre(): void {
    this.choixFait.retenir(this.produit);
    this.choix.set(false);
    this.abandonnee.set(false);
    this.entrer(this.donnees()!);
  }

  protected abandon(donnees: EtatSouscription): void {
    this.abandonnee.set(true);
    // Champs vidés aussi : sinon ils redeviendraient le brouillon du contrat suivant.
    this.montant.set('');
    this.origineFonds.set(null);
    this.precision.set('');
    this.clause.reprendre('AUCUN', []);
    this.brouillons.oublier(this.produit);
    this.choixFait.oublier();
    this.donnees.set(donnees);
    this.choix.set(this.choixFait.aFaire(donnees));
  }

  /**
   * Adresse /souscrire tapée sans avoir fait les étapes précédentes : retour à la bonne étape, le profil (CU-10,
   * « redirigée vers le questionnaire ») puis les documents (PER-02, AV-02). Le backend refuse aussi la souscription.
   */
  private etapeSautee(donnees: EtatSouscription): boolean {
    if (donnees.etape === 'SIGNEE') {
      return false;
    }
    if (donnees.profil !== 'VALIDE') {
      void this.router.navigate(['/profil'], { replaceUrl: true });
      return true;
    }
    if (!donnees.documentsLus) {
      void this.router.navigate(['/decouvrir'], { queryParams: { produit: this.produit }, replaceUrl: true });
      return true;
    }
    return false;
  }

  protected libelleProfil(profil: ProfilGestion): string {
    return PROFILS[profil];
  }

  protected libelleMode(mode: ModeGestion): string {
    return MODES.find((m) => m.code === mode)!.titre;
  }

  /** Refus à afficher à cette étape : celui de l'envoi, sinon celui du choix enregistré, tant qu'il est à l'écran. */
  protected erreurGestion(etape: EtapeACorriger): string {
    const g = this.donnees()?.gestion;
    const affiche = g?.etapeACorriger === etape && g.mode === this.mode() && (g.profil === null || g.profil === this.profil());
    return this.erreur() || (affiche ? (g.refus ?? '') : '');
  }

  /** Nouveau mode ou nouveau profil : le refus affiché ne le concerne plus. */
  protected changerGestion(mode: ModeGestion, profil: ProfilGestion): void {
    this.mode.set(mode);
    this.profil.set(profil);
    this.erreur.set('');
  }

  protected valeur(event: Event): string {
    return (event.target as HTMLInputElement).value;
  }

  protected ouvrir(etape: EtapeSaisie): void {
    this.ouverte.set(etape);
    this.message.set('');
    this.erreur.set('');
  }

  protected continuer(event: Event): void {
    event.preventDefault();
    if (!this.peutContinuer()) {
      return;
    }
    this.appeler(this.service.versement(this.produit, {
      montant: lireMontant(this.montant()), origineFonds: this.origineFonds()!, originePrecision: this.precision().trim(),
      typeClause: this.clause.standard() ? this.clause.type() : null, beneficiaires: this.clauseSaisissable() ? this.clause.beneficiaires() : [],
    }), '', 'versement');
  }

  /** Gestion libre : le choix est enregistré, puis ses supports ; déjà libre, la répartition saisie est gardée. */
  protected continuerGestion(event: Event): void {
    event.preventDefault();
    const mode = this.mode();
    const enregistree = this.donnees()?.gestion;
    if (mode === 'LIBRE' && enregistree?.choisieLe && enregistree.mode === 'LIBRE') {
      this.ouvrir('supports');
      return;
    }
    this.appeler(this.service.gestion(this.produit, { mode, profil: mode === 'LIBRE' ? null : this.profil(), repartition: null }), '', 'gestion',
      mode === 'LIBRE' ? 'supports' : null);
  }

  protected continuerSupports(event: Event): void {
    event.preventDefault();
    if (this.repartition.valide()) {
      this.appeler(this.service.gestion(this.produit, { mode: 'LIBRE', profil: null, repartition: this.repartition.demande() }), '', 'gestion');
    }
  }

  protected envoyerCode(): void {
    this.appeler(this.service.envoyerCode(this.produit), (d) => (d.messageControle ? '' : 'Un code vous a été envoyé par SMS.'), 'code');
  }

  protected signer(code: string): void {
    this.fraisMisAJour.set('');
    this.appeler(this.service.signer(this.produit, this.donnees()?.souscriptionId, code, this.donnees()?.versionConditions, this.donnees()?.gestion?.version),
      'Votre contrat est souscrit et votre premier versement est enregistré.', 'code');
  }

  /** Lot 7 : le refus du serveur s'affiche à côté de ce qui a été envoyé (versement ou code SMS), mot pour mot. */
  private appeler(appel: Observable<EtatSouscription>, texte: string | ((d: EtatSouscription) => string), zone: ZoneErreur,
    suivante: EtapeSaisie | null = null): void {
    this.zoneErreur.set(zone);
    this.envoi.set(true);
    this.erreur.set('');
    this.message.set('');
    appel.subscribe({
      next: (donnees) => {
        this.afficher(donnees);
        this.ouverte.set(suivante);
        this.envoi.set(false);
        this.message.set(typeof texte === 'string' ? texte : texte(donnees));
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        if (refus.error?.message === DOCUMENTS_NON_LUS) {
          // PO 28/11 : documents non lus, retour à l'étape « Mes documents », avec le message du serveur.
          void this.router.navigate([lienEtape('documents')], { queryParams: { produit: this.produit }, state: { refus: DOCUMENTS_NON_LUS } });
          return;
        }
        if (refus.error?.message === FRAIS_MIS_A_JOUR) {
          // CU-539 : nouvel affichage du récapitulatif avec les nouveaux taux ; le code reçu reste valable.
          this.service.etat(this.produit).subscribe({ next: (donnees) => this.afficher(donnees) });
          this.fraisMisAJour.set(FRAIS_MIS_A_JOUR);
          return;
        }
        this.erreur.set(refus.error?.message ?? 'Votre demande n’a pas pu être enregistrée. Réessayez.');
        const etape: EtapeACorriger | null = refus.error?.etape ?? null;
        if (zone === 'versement' && etape === 'VERSEMENT') {
          // CU-343 : les trois choix viennent d'être fermés ; la saisie reste affichée.
          this.service.etat(this.produit).subscribe({ next: (donnees) => this.clause.standard.set(donnees.clauseStandard ?? null) });
        }
        if (zone === 'code' && (etape || [ESTIMATION_CHANGEE, GESTION_CHANGEE].includes(refus.error?.message))) {
          // PER-08 (décision F) : nouvelle estimation, le code reçu reste valable. CU-528 : répartition changée, ou choix
          // qui ne convient plus : retour à l'étape à corriger, avec le message du serveur.
          this.service.etat(this.produit).subscribe({
            next: (donnees) => {
              this.afficher(donnees);
              this.ouverte.set(etape && ETAPES[etape]);
              if (etape === 'VERSEMENT') {
                this.zoneErreur.set('versement');
              }
            },
          });
        }
      },
    });
  }

  private afficherGestion({ gestion, profilGestionParDefaut }: EtatSouscription): void {
    this.mode.set(gestion?.mode ?? 'PILOTEE');
    this.profil.set(gestion?.profil ?? profilGestionParDefaut ?? 'EQUILIBRE');
    if (gestion?.repartitionChoisie) {
      this.repartition.reprendre(gestion.repartitionChoisie);
    }
  }

  private afficher(donnees: EtatSouscription): void {
    this.donnees.set(donnees);
    this.ouverte.set(null);
    this.montantSimule.set(false);
    this.afficherGestion(donnees);
    this.clause.standard.set(donnees.clauseStandard ?? null);
    const brouillon = this.brouillons.lire(this.cliente, this.produit);
    if (donnees.etape === 'VERSEMENT' && donnees.montant === null && brouillon) {
      // D6 : saisie reprise après un retour arrière, tant que la session est ouverte.
      this.montant.set(brouillon.montant);
      this.origineFonds.set(brouillon.origineFonds);
      this.precision.set(brouillon.precision);
      this.clause.type.set(brouillon.typeClause);
      this.clause.lignes.set(brouillon.lignes);
    } else if (donnees.montant !== null) {
      this.montant.set(String(donnees.montant).replace('.', ','));
      this.origineFonds.set(donnees.origineFonds);
      this.precision.set(donnees.originePrecision ?? '');
      this.clause.reprendre(donnees.typeClause ?? 'AUCUN', donnees.beneficiaires ?? []);
    }
    const initialSimule = this.simulation?.versementInitial ?? this.simulationPer?.versementInitial ?? 0;
    if (donnees.etape === 'VERSEMENT' && donnees.montant === null && !this.montant().trim() && initialSimule > 0) {
      // CU-548 / CU-555 : versement initial simulé, modifiable ; une saisie déjà faite (brouillon) reste prioritaire.
      this.montant.set(String(initialSimule).replace('.', ','));
      this.montantSimule.set(true);
    }
    if (donnees.etape === 'SIGNEE') {
      this.brouillons.oublier(this.produit);
      this.choixFait.oublier();
      // CU-548 / CU-555 : contrat souscrit, la simulation du produit gardée dans le navigateur est effacée.
      if (this.produit === 'AV') {
        effacerSimulation();
      } else {
        effacerSimulationPer();
      }
    }
  }
}
