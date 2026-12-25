import { NgTemplateOutlet } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, ElementRef, Injector, OnInit, afterNextRender, computed, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable } from 'rxjs';
import { BoutonFicheAssurance } from '../fiche-assurance/bouton-fiche-assurance';
import { telechargerContenu } from '../fiche-assurance/telecharger';
import { BoutonFonctionnalite } from '../fonctionnalites/bouton-fonctionnalite';
import { dateLongue, eurosAuCentime, pourcentage } from '../livret-a/parametres';
import { ErreurChamp, idErreur } from '../pedagogie/erreur-champ';
import { STYLE_SIMULATEUR } from '../simulateurs/style-simulateur';
import { Assurance, ChoixAssurance, EnsembleAssurance, EtatAssurance, siEstimation } from './assurance';
import { ChampSaisie, avec, illisibles, montantSaisi } from './champs';
import { TAILLE_MAX, tailleLisible } from './documents';
import { CleEtape, Dossier, DossierImmoService, texteMontant } from './dossier-immo';

const IMPOSSIBLE = 'Votre demande n’a pas pu aboutir. Réessayez dans un instant.';
const INTERROMPU = 'La connexion a été interrompue. Vérifiez votre choix ci-dessus, puis réessayez si besoin.';
const TROP_LOURD = 'Fichier trop lourd : 10 Mo maximum.';
const PART_INVALIDE = 'Indiquez une part de 0 à 100 %, sans virgule';
const ERREUR = '[data-test="erreur-assurance"]';
/** Le premier affiché. */
const CHOIX = '[data-test="titre-en-cours"], [data-test="titre-confirmee"], [data-test="titre-fiche"]';
const ETATS: Record<EtatAssurance, string> = {
  A_ENVOYER: 'Demande à envoyer',
  EN_ATTENTE: 'En attente de la réponse de l’assureur',
  EN_ETUDE: 'En étude',
  ACCEPTEE: 'Acceptée',
  AVEC_CONDITIONS: 'Acceptée avec conditions',
  REFUSEE: 'Refusée',
};

// CU-606, étape 10 : fiche d'information, assurance de la banque ou contrat d'un autre assureur, puis confirmation des nouveaux
// montants. Le serveur décide si l'assureur est interrogé ; une demande coupée est relue avant tout nouvel essai.
@Component({
  selector: 'app-etape-assurance',
  imports: [BoutonFicheAssurance, BoutonFonctionnalite, ChampSaisie, ErreurChamp, NgTemplateOutlet],
  template: `
    @if (vue(); as v) {
      @if (v.lecture && !compteCloture()) {
        <p class="alerte" data-test="lecture-assurance">{{ v.lecture }}</p>
        @if (retour(); as r) { <button type="button" class="btn o" data-test="retour-etape" (click)="aller.emit(r.etape)">{{ r.texte }}</button> }
      }
      @if (v.enCours; as c) {
        <section class="choix-fait" aria-labelledby="titre-en-cours" data-test="en-cours">
          <h3 id="titre-en-cours" tabindex="-1" data-test="titre-en-cours">Mon choix en cours : {{ nom(c) }}</h3>
          <p data-test="etat-assurance"><strong>{{ etats[c.etat] }}{{ c.sansQuestionnaire ? ', sans question de santé' : '' }}</strong></p>
          @if (c.aRevoir.length) { <ng-container *ngTemplateOutlet="revoir; context: { $implicit: c }" /> }
          @switch (c.etat) {
            @case ('A_ENVOYER') { <p class="info">L’assureur est indisponible pour le moment. Vos réponses sont gardées : envoyez de nouveau votre demande un peu plus tard.</p> }
            @case ('EN_ATTENTE') { @if (!c.aRevoir.length) { <p class="info">L’assureur peut vous poser directement des questions de santé. La banque ne reçoit pas vos réponses. Vous recevrez un e-mail quand sa décision sera disponible ici.</p> } }
            @case ('EN_ETUDE') { @if (!c.aRevoir.length) { <p class="info">La banque compare les garanties de votre contrat à celles qu’elle demande. Elle répond sous 10 jours ouvrés. En attendant, votre plan ne change pas.</p> } }
            @case ('AVEC_CONDITIONS') { <p class="info" data-test="nouveau-prix">L’assureur propose un nouveau prix : <strong>{{ euros(c.cout.mensuel) }} par mois</strong>@if (v.banque) { au lieu de {{ euros(v.banque.mensuel) }}}. Vous pouvez l’accepter en confirmant, ou choisir un autre assureur.</p> }
            @case ('REFUSEE') {
              @if (c.type === 'AUTRE') {
                <div class="alerte" data-test="refus-contrat">
                  <p>La banque ne peut pas accepter ce contrat. Garanties qui manquent :</p>
                  <ul>@for (g of c.garantiesManquantes; track g.code) { <li>{{ g.libelle }}</li> }</ul>
                  <p>{{ c.texteRefus }}</p>
                  <p>Vous pouvez déposer un autre contrat ou choisir l’assurance de la banque.</p>
                </div>
              } @else {
                <div class="alerte" data-test="recours">
                  <p><strong>L’assureur ne peut pas vous assurer pour ce prêt.</strong> Nous ne connaissons pas la raison et nous ne vous la demandons pas. Vous avez d’autres solutions :</p>
                  <ul>
                    <li><strong>La convention AERAS :</strong> un accord qui aide les personnes ayant eu un problème de santé à s’assurer. Renseignez-vous sur <a href="https://www.aeras-infos.fr" target="_blank" rel="noopener">aeras-infos.fr<span class="visuellement-cache"> (nouvel onglet)</span></a>.</li>
                    <li><strong>Un autre assureur :</strong> ses conditions peuvent être différentes. Vous pouvez déposer son contrat ici.</li>
                    <li><strong>Une autre garantie :</strong> parlez-en à votre conseiller. La banque étudiera votre demande.</li>
                  </ul>
                </div>
              }
            }
          }
          <ng-container *ngTemplateOutlet="cout; context: { $implicit: c.cout, type: c.type }" />
          <ng-container *ngTemplateOutlet="contrat; context: { $implicit: c }" />
          @if (c.plan; as p) {
            <h4>Votre prêt avec cette assurance</h4>
            <dl data-test="apres">
              @if (p.mensualitePendant !== null) { <dt>Par mois, pendant les {{ p.decalageMois }} mois de décalage</dt><dd><strong>{{ euros(p.mensualitePendant) }}</strong></dd> }
              <dt>{{ p.mensualitePendant === null ? 'Par mois, assurance comprise' : 'Par mois, ensuite' }}</dt><dd><strong>{{ euros(p.mensualite) }}</strong></dd>
              <dt>Coût total du prêt</dt><dd><strong>{{ euros(p.coutTotal) }}</strong></dd>
              <dt>TAEG</dt><dd>{{ taux(p.taegPct) }}{{ estimation(c.type) }}</dd>
            </dl>
            <p class="aide">TAEG : le coût total du crédit, en pourcentage par an.</p>
            @if (c.messageUsure) { <p class="alerte" data-test="usure-assurance">{{ c.messageUsure }}</p> }
            @if (!v.lecture) {
              <button type="button" class="btn p" data-test="confirmer-assurance" [disabled]="envoi() || conflit()" (click)="confirmer(c)">Confirmer cette assurance</button>
              <p class="aide">Votre plan de financement prendra ces montants et restera validé. Vous pourrez encore changer d’assurance.</p>
            }
          }
        </section>
      }
      @if (v.confirmee; as c) {
        <section class="choix-fait" aria-labelledby="titre-confirmee" data-test="confirmee">
          <h3 id="titre-confirmee" tabindex="-1" data-test="titre-confirmee">Mon assurance confirmée : {{ nom(c) }}</h3>
          @if (c.aRevoir.length) { <ng-container *ngTemplateOutlet="revoir; context: { $implicit: c }" /> }
          @else { <p class="atout">Confirmée le {{ jour(c.confirmeLe!) }}. Votre plan de financement en tient compte.</p> }
          <ng-container *ngTemplateOutlet="cout; context: { $implicit: c.cout, type: c.type }" />
          <ng-container *ngTemplateOutlet="contrat; context: { $implicit: c }" />
        </section>
      }

      @if (!compteCloture()) {
        <h3 tabindex="-1" data-test="titre-fiche">1. S’informer</h3>
        <p>L’assurance emprunteur rembourse le prêt, en tout ou partie, en cas de décès, d’invalidité ou d’arrêt de travail. Vous êtes libre de choisir l’assurance de la banque ou celle d’un autre assureur : le taux de votre prêt ne change pas.</p>
        <app-bouton-fiche-assurance [dossierId]="v.lecture ? null : dossierId()" (ouverte)="ficheOuverte()" />
        <p class="aide" data-test="fiche-le">{{ v.ficheLe ? 'Fiche ouverte la première fois le ' + jour(v.ficheLe) + '.' : 'Ouvrez cette fiche avant de choisir.' }}</p>
      }
      <h3>Garanties demandées par la banque</h3>
      <ul class="garanties" data-test="garanties">@for (g of v.garanties; track g.code) { <li><strong>{{ g.libelle }} :</strong> {{ g.explication }}</li> }</ul>

      @if (!v.lecture) {
        <h3>2. Choisir</h3>
        <div class="colonnes">
          <section class="offre" aria-labelledby="titre-banque">
            <h4 id="titre-banque">L’assurance de la banque</h4>
            @if (v.banque; as b) { <ng-container *ngTemplateOutlet="cout; context: { $implicit: b }" /> }
            @if (banqueProposee()) {
              <form (submit)="choisirBanque($event)" novalidate data-test="choix-banque">
                @for (p of v.pretsEnCours; track p.id) {
                  <app-champ-saisie [cle]="'part-' + p.id" [libelle]="'Votre part assurée, en %, sur votre prêt immobilier en cours' + (p.banque ? ' : ' + p.banque : '')" [aide]="'Il reste ' + euros(p.capitalRestant) + ' à rembourser. La part assurée est écrite dans votre contrat d’assurance, par exemple 50 ou 100.'"
                    mode="numeric" [valeur]="parts()[p.id] ?? ''" [erreur]="refus()['part-' + p.id]" (changement)="saisirPart(p.id, $event)" />
                }
                <button type="submit" class="btn p" data-test="choisir-banque" [disabled]="envoi() || conflit()">{{ aRenvoyer() ? 'Envoyer de nouveau ma demande' : 'Choisir l’assurance de la banque' }}</button>
                <p class="aide">Selon votre prêt et votre âge, l’assureur peut vous poser des questions de santé. Il vous les pose directement.</p>
              </form>
            } @else { <p class="info" data-test="banque-choisie">C’est votre choix actuel.</p> }
          </section>
          <section class="offre" aria-labelledby="titre-autre">
            <h4 id="titre-autre">Un autre assureur</h4>
            <p>Déposez votre contrat ou votre devis. La banque vérifie les garanties, sans frais.</p>
            <form (submit)="envoyerContrat($event)" novalidate data-test="choix-autre">
              <app-champ-saisie cle="nom" libelle="Nom de l’assureur" mode="text" [valeur]="nomAssureur()" [erreur]="refus()['nom']" (changement)="nomAssureur.set($event)" />
              <app-champ-saisie cle="coutTotal" libelle="Coût total de l’assurance, en euros" aide="Pour toute la durée du prêt : ce montant est écrit dans votre devis." [valeur]="coutTotal()" [erreur]="refus()['coutTotal']" (changement)="coutTotal.set($event)" />
              <app-champ-saisie cle="coutHuitAns" libelle="Coût sur les 8 premières années, en euros" [valeur]="coutHuitAns()" [erreur]="refus()['coutHuitAns']" (changement)="coutHuitAns.set($event)" />
              @if (dernierContrat(); as d) { <p class="info" data-test="meme-contrat">Sans nouveau fichier, nous étudierons de nouveau : {{ nomFichier(d) }}.</p> }
              <label for="fichier">{{ dernierContrat() ? 'Remplacer le contrat (facultatif)' : 'Contrat ou devis' }}
                <input type="file" id="fichier" data-test="fichier-contrat" accept=".pdf,.png,.jpg,.jpeg" (change)="choisirFichier($event)" [attr.aria-invalid]="!!refus()['fichier']" [attr.aria-describedby]="(refus()['fichier'] ? id('fichier') + ' ' : '') + 'aide-fichier'" />
              </label>
              <p class="aide" id="aide-fichier">PDF, PNG ou JPEG, 10 Mo maximum. <strong>Ne déposez pas de questionnaire de santé ni de document médical.</strong></p>
              <app-erreur-champ pour="fichier" [message]="refus()['fichier']" />
              <button type="submit" class="btn o" data-test="envoyer-contrat" [disabled]="envoi() || conflit()">Envoyer mon contrat</button>
            </form>
          </section>
        </div>
      }
      @if (!compteCloture()) { <app-bouton-fonctionnalite cle="envoi-dossier-immo" classe="btn p">Envoyer mon dossier</app-bouton-fonctionnalite> }
    } @else if (!message()) {
      <p data-test="chargement-assurance">Chargement…</p>
    }

    @if (question()) {
      <div class="alerte" role="alertdialog" aria-labelledby="question-contrat" data-test="question-contrat" (keydown.escape)="garderContrat($event)">
        <p id="question-contrat"><strong>Votre contrat déposé sera effacé. Continuer ?</strong></p>
        <div class="actions">
          <button type="button" class="btn o" data-test="garder-contrat" (click)="garderContrat()">Garder mon contrat</button>
          <button type="button" class="btn p" data-test="effacer-contrat" (click)="continuer()">Continuer</button>
        </div>
      </div>
    }
    @if (message()) { <p class="alerte" role="alert" tabindex="-1" data-test="erreur-assurance">{{ message() }}</p> }
    @if (conflit()) { <button type="button" class="btn o" data-test="derniere-version" (click)="recharger()">Afficher la dernière version</button> }
    @else if (message() && !vue()) { <button type="button" class="btn p" data-test="recharger-assurance" (click)="recharger()">Réessayer</button> }
    <p role="status" [class]="envoi() && annonce() ? 'info' : 'visuellement-cache'" data-test="annonce-assurance">{{ annonce() }}</p>

    <ng-template #cout let-c let-type="type">
      <dl>
        <dt>Par mois</dt><dd><strong>{{ euros(c.mensuel) }}</strong></dd>
        <dt>Sur 8 ans</dt><dd>{{ euros(c.huitAns) }}</dd>
        <dt>Au total</dt><dd>{{ euros(c.total) }}</dd>
        @if (c.tauxAnnuelPct !== null) { <dt>Taux annuel de l’assurance (sa part dans le TAEG, le coût total du crédit par an)</dt><dd>{{ taux(c.tauxAnnuelPct) }}{{ estimation(type) }}</dd> }
      </dl>
    </ng-template>
    <ng-template #revoir let-c>
      <div class="alerte" data-test="a-revoir">
        <p><strong>À revoir.</strong> {{ c.confirmeLe ? 'Cette assurance' : 'Cette demande' }} ne correspond plus à votre prêt ou à votre situation :</p>
        <ul>@for (r of c.aRevoir; track r) { <li>{{ r }}</li> }</ul>
        @if (!compteCloture()) { <p>{{ c.type === 'AUTRE' ? 'Corrigez les coûts et renvoyez votre contrat, avec le même fichier ou un autre, ou choisissez l’assurance de la banque.' : 'Choisissez de nouveau l’assurance de la banque, ou un autre assureur.' }}</p> }
      </div>
    </ng-template>
    <ng-template #contrat let-c>
      @if (c.contrat; as f) {
        <p class="fichier" data-test="contrat">Contrat : {{ nomFichier(f) }} · {{ taille(f.taille) }}
          @if (!compteCloture()) { <button type="button" class="lien" data-test="telecharger-contrat" [attr.aria-label]="'Télécharger ' + nomFichier(f)" (click)="telecharger(f)">Télécharger</button> }
        </p>
      }
    </ng-template>
  `,
  styles: STYLE_SIMULATEUR + `
    :host { display: grid; grid-template-columns: minmax(0, 1fr); gap: 12px; } p, h4 { margin: 0; } h3 { margin: 10px 0 0; } ul { margin: 0; padding-left: 20px; }
    .colonnes { grid-template-columns: repeat(auto-fit, minmax(min(100%, 280px), 1fr)); align-items: start; }
    .choix-fait, .offre { display: grid; grid-template-columns: minmax(0, 1fr); gap: 10px; border: 1px solid #e5eaf3; border-radius: 12px; padding: 14px; min-width: 0; overflow-wrap: anywhere; }
    .choix-fait h3 { margin: 0; } .alerte { display: grid; gap: 8px; } .garanties { display: grid; gap: 6px; }
    form { display: grid; grid-template-columns: minmax(0, 1fr); gap: 10px; } input[type="file"] { max-width: 100%; }
    .btn { justify-self: start; max-width: 100%; } .actions { display: flex; flex-wrap: wrap; gap: 12px; } [tabindex="-1"]:focus { outline: none; }
    @media (max-width: 420px) { dl { grid-template-columns: minmax(0, 1fr); gap: 2px; } dd { margin-bottom: 8px; } }
  `,
})
export class EtapeAssurance implements OnInit {
  private readonly service = inject(DossierImmoService);
  private readonly hote = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly fin = inject(DestroyRef);

  readonly dossierId = input.required<number>();
  /** Lecture seulement, sans bouton : la page affiche déjà la raison. */
  readonly compteCloture = input(false);
  /** Dossier à jour : version, dates et montants du plan changent avec l'assurance. */
  readonly lu = output<Dossier>();
  readonly aller = output<CleEtape>();

  protected readonly etats = ETATS;
  protected readonly euros = eurosAuCentime;
  protected readonly taux = pourcentage;
  protected readonly estimation = siEstimation;
  protected readonly taille = tailleLisible;
  protected readonly id = idErreur;
  protected readonly jour = (date: string) => dateLongue(date.slice(0, 10));
  protected readonly nom = (c: ChoixAssurance) => c.nomAssureur ?? 'l’assurance de la banque';
  protected readonly nomFichier = (f: { nom: string | null; format: string }) => f.nom ?? `fichier ${f.format}`;

  protected readonly vue = signal<Assurance | null>(null);
  protected readonly dossier = signal<Dossier | null>(null);
  protected readonly parts = signal<Record<string, string>>({});
  protected readonly nomAssureur = signal('');
  protected readonly coutTotal = signal('');
  protected readonly coutHuitAns = signal('');
  protected readonly fichier = signal<File | null>(null);
  protected readonly refus = signal<Record<string, string>>({});
  protected readonly message = signal('');
  protected readonly conflit = signal(false);
  protected readonly envoi = signal(false);
  protected readonly annonce = signal('');
  /** Action en attente de l'accord pour effacer un contrat. */
  protected readonly question = signal<(() => void) | null>(null);
  private declencheur: Element | null = null;

  private readonly saisie = computed(() => JSON.stringify([this.parts(), this.nomAssureur(), this.coutTotal(), this.coutHuitAns()]));
  private readonly depart = signal<string | null>(null);
  readonly modifiee = computed(() => this.vue()?.lecture === null && (this.fichier() !== null || this.saisie() !== this.depart()));

  protected readonly retour = computed((): { etape: CleEtape; texte: string } | null => {
    const d = this.dossier();
    if (d?.confirmationARefaire) {
      return { etape: 'RECAPITULATIF', texte: 'Refaire ma confirmation' };
    }
    return d?.assurance.planAJour === false ? { etape: 'PLAN', texte: 'Valider mon plan de financement' } : null;
  });
  protected readonly dernierContrat = computed(() => this.vue()?.enCours?.contrat ?? this.vue()?.confirmee?.contrat ?? null);
  protected readonly aRenvoyer = computed(() => {
    const c = this.vue()?.enCours;
    return c?.etat === 'A_ENVOYER' && !c.aRevoir.length;
  });
  /** Déjà choisie et valable : rien à redemander, sauf si une part assurée est à corriger. */
  protected readonly banqueProposee = computed(() => {
    const v = this.vue()!;
    const c = v.enCours ?? v.confirmee;
    const choisie = c?.type === 'BANQUE' && !c.aRevoir.length && ['EN_ATTENTE', 'ACCEPTEE', 'AVEC_CONDITIONS'].includes(c.etat);
    return !choisie || v.pretsEnCours.length > 0;
  });

  ngOnInit(): void {
    this.appeler(this.service.assurance(this.dossierId()), undefined, !this.compteCloture());
  }

  protected recharger(): void {
    this.message.set('');
    this.appeler(this.service.assurance(this.dossierId()), () => this.viser(CHOIX));
  }

  protected ficheOuverte(): void {
    this.message.set('');
    this.relire();
  }

  protected saisirPart(credit: number, valeur: string): void {
    this.parts.update((p) => avec(p, credit, valeur));
  }

  protected choisirFichier(event: Event): void {
    const choisi = (event.target as HTMLInputElement).files?.[0] ?? null;
    this.fichier.set(choisi);
    this.refus.set(choisi && choisi.size > TAILLE_MAX ? { fichier: TROP_LOURD } : {});
  }

  protected choisirBanque(event: Event): void {
    event.preventDefault();
    const v = this.vue()!;
    const saisies = v.pretsEnCours.map((p) => ({ id: p.id, texte: (this.parts()[p.id] ?? '').trim() }));
    const erreurs = Object.fromEntries(saisies.filter((s) => !/^\d{1,3}$/.test(s.texte) || Number(s.texte) > 100).map((s) => [`part-${s.id}`, PART_INVALIDE]));
    if (this.envoi() || this.refuser(erreurs)) {
      return;
    }
    const parts = Object.fromEntries(saisies.map((s) => [s.id, Number(s.texte)]));
    this.avecAccord(!!v.enCours?.contratEfface, (effacer) =>
      this.appeler(this.service.choisirAssuranceBanque(this.dossierId(), this.version(), parts, effacer), (n) => this.annoncer(n), true, 'Envoi de votre choix…'),
    );
  }

  protected envoyerContrat(event: Event): void {
    event.preventDefault();
    const [total, huitAns, fichier] = [montantSaisi(this.coutTotal()), montantSaisi(this.coutHuitAns()), this.fichier()];
    const erreurs = { ...illisibles({ coutTotal: total, coutHuitAns: huitAns }), ...(fichier && fichier.size > TAILLE_MAX ? { fichier: TROP_LOURD } : {}) };
    if (this.envoi() || this.refuser(erreurs)) {
      return;
    }
    const contrat = { nom: this.nomAssureur(), coutTotal: total, coutHuitAns: huitAns, fichier };
    this.avecAccord(fichier !== null && !!this.vue()!.enCours?.contratEfface, (effacer) =>
      this.appeler(this.service.envoyerContratAssurance(this.dossierId(), this.version(), contrat, effacer), (n) => this.annoncer(n), true, 'Envoi et vérification de votre contrat…'),
    );
  }

  protected confirmer(c: ChoixAssurance): void {
    if (this.envoi()) {
      return;
    }
    this.avecAccord(!!this.vue()!.confirmee?.contratEfface, (effacer) =>
      this.appeler(this.service.confirmerAssurance(this.dossierId(), this.version(), c.numero, c.plan!, effacer), () => {
        this.annonce.set('Votre assurance est confirmée. Votre plan de financement reste validé.');
        this.viser('[data-test="titre-confirmee"]');
      }),
    );
  }

  protected garderContrat(event?: Event): void {
    event?.stopPropagation();
    this.question.set(null);
    if (this.declencheur instanceof HTMLElement) {
      this.declencheur.focus();
    }
  }

  protected continuer(): void {
    const action = this.question();
    this.question.set(null);
    action?.();
  }

  protected telecharger(f: { id: number; nom: string | null; format: string }): void {
    this.message.set('');
    this.service.telechargerFichier(this.dossierId(), f.id).pipe(takeUntilDestroyed(this.fin)).subscribe({
      next: (contenu) => {
        telechargerContenu(contenu, this.nomFichier(f));
        this.annonce.set('Votre contrat est téléchargé.');
      },
      error: () => {
        this.message.set(IMPOSSIBLE);
        this.viser(ERREUR);
      },
    });
  }

  private version(): number {
    return this.dossier()!.version;
  }

  private annoncer(v: Assurance): void {
    const c = v.enCours ?? v.confirmee;
    this.annonce.set(c ? `${this.nom(c)} : ${ETATS[c.etat]}.` : '');
    this.viser(CHOIX);
  }

  private refuser(erreurs: Record<string, string>): boolean {
    this.message.set('');
    this.refus.set(erreurs);
    if (!Object.keys(erreurs).length) {
      return false;
    }
    this.viser('[aria-invalid="true"]');
    return true;
  }

  private avecAccord(necessaire: boolean, action: (effacer: boolean) => void): void {
    if (!necessaire) {
      action(false);
      return;
    }
    this.declencheur = document.activeElement;
    this.question.set(() => action(true));
    this.viser('[data-test="garder-contrat"]');
  }

  private appeler(demande: Observable<EnsembleAssurance>, suite: (v: Assurance) => void = () => undefined, viserErreur = true, annonce = ''): void {
    this.envoi.set(true);
    this.annonce.set(annonce);
    demande.pipe(takeUntilDestroyed(this.fin)).subscribe({
      next: (e) => {
        this.annonce.set('');
        this.afficher(e);
        this.preparer(e.assurance);
        this.refus.set({});
        this.message.set('');
        suite(e.assurance);
      },
      error: (r: HttpErrorResponse) => this.echec(r, viserErreur),
    });
  }

  private afficher({ dossier, assurance }: EnsembleAssurance): void {
    this.envoi.set(false);
    this.conflit.set(false);
    this.question.set(null);
    this.dossier.set(dossier);
    this.vue.set(assurance);
    this.lu.emit(dossier);
  }

  /** Formulaires remplis avec ce qui est enregistré : parts assurées et dernier contrat. */
  private preparer(v: Assurance): void {
    const contrat = [v.enCours, v.confirmee].find((c) => c?.type === 'AUTRE');
    this.parts.set(Object.fromEntries(v.pretsEnCours.filter((p) => p.part !== null).map((p) => [p.id, String(p.part)])));
    this.nomAssureur.set(contrat?.nomAssureur ?? '');
    this.coutTotal.set(texteMontant(contrat?.cout.total));
    this.coutHuitAns.set(texteMontant(contrat?.cout.huitAns));
    this.fichier.set(null);
    const fichier = this.hote.nativeElement.querySelector<HTMLInputElement>('[data-test="fichier-contrat"]');
    if (fichier) {
      fichier.value = ''; // pas de reset() du formulaire : Angular ne réécrit pas un champ dont la valeur n'a pas changé
    }
    this.depart.set(this.saisie());
  }

  private echec(r: HttpErrorResponse, viserErreur: boolean): void {
    this.envoi.set(false);
    this.annonce.set('');
    const champs = r.error?.champs ?? {};
    if (this.refuser(champs)) {
      return;
    }
    this.conflit.set(r.status === 412);
    // Sans réponse du serveur, r.error vient du navigateur (texte technique en anglais).
    this.message.set(r.status === 413 ? TROP_LOURD : !r.status ? (this.vue() ? INTERROMPU : IMPOSSIBLE) : (r.error?.message ?? IMPOSSIBLE));
    if (viserErreur) {
      this.viser(ERREUR);
    }
    // Refus, ou réponse perdue après l'enregistrement : l'état réel s'affiche, la saisie et le message restent.
    if ((r.status === 409 || !r.status) && this.vue()) {
      this.relire(() => this.viser(ERREUR));
    }
  }

  private relire(suite: () => void = () => undefined): void {
    this.service.assurance(this.dossierId()).pipe(takeUntilDestroyed(this.fin)).subscribe({
      next: (e) => {
        this.afficher(e);
        suite();
      },
      error: () => undefined,
    });
  }

  /** Focus au milieu de l'écran : jamais sous l'en-tête fixe, dont la hauteur change avec la largeur (même règle que CU-605). */
  private viser(selecteur: string): void {
    afterNextRender(
      () => {
        const cible = this.hote.nativeElement.querySelector<HTMLElement>(selecteur);
        cible?.focus({ preventScroll: true });
        cible?.scrollIntoView?.({ block: 'center' });
      },
      { injector: this.injector },
    );
  }
}
