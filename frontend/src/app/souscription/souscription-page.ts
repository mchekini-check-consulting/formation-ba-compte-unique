import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, effect, inject, signal } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { BoutonFonctionnalite } from '../fonctionnalites/bouton-fonctionnalite';
import { PROFILS } from '../gestion/gestion';
import { BrouillonSouscription } from '../tunnel/brouillon';
import { CleEtape, Tunnel, lienEtape, pageSuivante } from '../tunnel/tunnel';
import { ErreurChamp } from '../pedagogie/erreur-champ';
import { EstimationFiscaleBloc } from '../fiscalite/estimation-fiscale';
import { SignatureSms } from '../signature/signature-sms';
import { Observable } from 'rxjs';
import { euros, eurosAuCentime } from '../livret-a/parametres';
import { LIBELLES_FRAIS } from '../suivi/suivi';
import { effacerSimulation, lireSimulation } from '../simulateur-av/simulateur-av';
import { effacerSimulationPer, lireSimulationPer } from '../simulateur-per/simulateur-per';
import { Beneficiaire, DOCUMENTS_NON_LUS, ESTIMATION_CHANGEE, EtatSouscription, FRAIS_MIS_A_JOUR, ORIGINES, OrigineFonds, Produit, SouscriptionService } from './souscription';

type ZoneErreur = 'page' | 'versement' | 'code';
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

const QUOTES_PARTS = 'Les quotes-parts doivent totaliser 100 %';

/** Ligne de la clause en cours de saisie (quote-part en texte, comme saisie). */
interface Ligne {
  nom: string;
  prenom: string;
  dateNaissance: string;
  quotePart: string;
}

/** Montant ou pourcentage saisi (virgule ou point, espaces acceptés) ; NaN si la saisie n'est pas un nombre. */
export function lireMontant(saisie: string): number {
  const texte = saisie.replace(/\s/g, '').replace(',', '.');
  return /^\d+(\.\d{1,2})?$/.test(texte) ? Number(texte) : Number.NaN;
}

const ligneComplete = (l: Ligne) =>
  l.nom.trim() !== '' && l.prenom.trim() !== '' && l.dateNaissance !== '' && lireMontant(l.quotePart) > 0;

// CU-312 (PER-04) et CU-330 (AV-01) : souscrire son PER ou son assurance vie (?produit=PER|AV) après « Continuer » sur
// la page Découvrir. Profil non validé : renvoi vers le questionnaire. Premier versement (100 € au moins, depuis le
// compte courant) et origine des fonds, clause bénéficiaire facultative pour l'assurance vie (quotes-parts à 100 %),
// puis signature par code SMS (valable 5 minutes ; 3 codes erronés : 30 minutes de blocage). Refus : message du backend.
@Component({
  selector: 'app-souscription-page',
  imports: [BoutonFonctionnalite, RouterLink, Tunnel, ErreurChamp, SignatureSms, EstimationFiscaleBloc],
  template: `
    <div class="page souscription">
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
              <p>Vos documents : <a routerLink="/decouvrir" [queryParams]="{ produit }">document d’informations clés et fiche produit</a>.</p>
              <p class="boutons">
                <a class="btn p" data-test="choisir-gestion" [routerLink]="apresConfirmation" [queryParams]="{ produit, tunnel: 1 }">Choisir mon mode de gestion</a>
                <!-- CU-540 : ouvre le suivi du contrat souscrit. -->
                <a class="btn o" data-test="voir-contrat" routerLink="/suivi" [queryParams]="{ contrat: donnees()!.numeroContrat }">Voir mon contrat</a>
              </p>
            </section>
          } @else if (donnees()!.profil !== 'VALIDE') {
            <p class="carte" data-test="profil-requis">
              Votre profil investisseur doit être complété ou revalidé avant de souscrire.
              <a routerLink="/profil">Compléter mon profil</a>
            </p>
          } @else if (donnees()!.messageControle && !modification()) {
            <!-- CU-10 : PPE en attente, gel des avoirs (sans la raison), service sans réponse ou refus du responsable. -->
            <section class="carte" data-test="controle">
              <p role="status">{{ donnees()!.messageControle }}</p>
              @if (donnees()!.statutControle === 'REFUSE') {
                <p>Aucun contrat n’a été créé. <button class="lien" type="button" data-test="nouvelle-demande" (click)="modifier()">Faire une nouvelle demande</button></p>
              }
            </section>
          } @else if (donnees()!.etape === 'VERSEMENT' || modification()) {
            @if (simulation; as s) {
              <!-- CU-548 scénario 6 : simulation gardée dans ce navigateur, versement initial pré-rempli. -->
              <section class="info" data-test="votre-simulation">
                <h2>Votre simulation</h2>
                <p>Capital estimé dans {{ s.dureeAns }} ans : <strong>{{ euros(s.capital) }}</strong>, avec un versement initial de
                  {{ euros(s.versementInitial) }}@if (s.frequence !== 'AUCUNE') {<span> et {{ euros(s.versementProgramme) }} par {{ s.frequence === 'MENSUELLE' ? 'mois' : 'trimestre' }}</span>}.</p>
                @if (s.frequence !== 'AUCUNE') {
                  <p data-test="programme-indisponible">Le versement programmé n’est pas encore disponible : le capital estimé suppose qu’il sera mis en place.</p>
                }
              </section>
            }
            @if (simulationPer; as s) {
              <!-- CU-555 : simulation PER gardée dans ce navigateur, versement initial pré-rempli (comme l'assurance vie). -->
              <section class="info" data-test="votre-simulation">
                <h2>Votre simulation</h2>
                <p>Capital estimé à {{ s.ageDepart }} ans : <strong>{{ euros(s.capital) }}</strong>, avec un versement initial de
                  {{ euros(s.versementInitial) }}@if (s.versementMensuel > 0) {<span> et {{ euros(s.versementMensuel) }} par mois</span>}.</p>
                @if (s.versementMensuel > 0) {
                  <p data-test="programme-indisponible">Le versement programmé n’est pas encore disponible : le capital estimé suppose qu’il sera mis en place.</p>
                }
              </section>
            }
            <form class="carte" data-test="versement" (submit)="continuer($event)">
              <h2>{{ textes.versement }}</h2>
              <p>Prélevé sur votre compte courant Hi-Tech Bank à la signature{{ textes.compartiment }}.</p>
              <label>Montant (€)
                <input id="montant" data-test="montant" inputmode="decimal" [value]="montant()" (input)="montant.set(valeur($event))"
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
              @if (produit === 'AV') {
                <fieldset data-test="clause">
                  <legend>Bénéficiaires en cas de décès (facultatif)</legend>
                  @for (ligne of lignes(); track $index; let i = $index) {
                    <div class="beneficiaire" data-test="beneficiaire">
                      <label>Nom <input maxlength="70" [value]="ligne.nom" (input)="changer(i, 'nom', $event)" /></label>
                      <label>Prénom <input maxlength="70" [value]="ligne.prenom" (input)="changer(i, 'prenom', $event)" /></label>
                      <label>Date de naissance
                        <input type="date" [value]="ligne.dateNaissance" (input)="changer(i, 'dateNaissance', $event)" />
                      </label>
                      <label>Quote-part (%)
                        <input inputmode="decimal" [value]="ligne.quotePart" (input)="changer(i, 'quotePart', $event)" />
                      </label>
                      <button class="lien" type="button" (click)="retirer(i)">Retirer</button>
                    </div>
                  }
                  <button class="btn o" type="button" data-test="ajouter" (click)="ajouter()">Ajouter un bénéficiaire</button>
                  @if (lignes().length === 0) {
                    <p>Sans bénéficiaire désigné, le capital entrera dans votre succession.</p>
                  } @else if (!totalCent()) {
                    <app-erreur-champ pour="clause" data-test="quotes-parts" [message]="quotesParts" />
                  }
                </fieldset>
              }
              @if (donnees()!.profilGestionParDefaut; as profil) {
                <!-- Lot 5 (D5) : le contrat naît à la signature, en gestion pilotée ; le mode se choisit juste après. -->
                <p class="info" data-test="gestion-par-defaut">Votre contrat démarrera en gestion pilotée, profil {{ libelleProfil(profil) }}. Vous pourrez choisir un autre mode de gestion juste après l’ouverture.</p>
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
          } @else {
            <section class="carte" data-test="signature">
              <h2>Signer mon contrat</h2>
              <p>{{ textes.versement }} : <strong>{{ eurosAuCentime(donnees()!.montant!) }}</strong>, {{ libelleOrigine() }}.
                <button class="lien" type="button" data-test="modifier" (click)="modifier()">Modifier</button></p>
              @if (produit === 'AV') {
                <p data-test="recap-clause">{{ resumeClause() }}
                  <button class="lien" type="button" data-test="modifier-clause" (click)="modifier()">Modifier</button></p>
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
      </app-tunnel>
    </div>
  `,
  styles: `
    .info { padding: 12px 14px; border-radius: 12px; background: #eef6ff; border: 1px solid #c7defa; }
    .boutons { display: flex; flex-wrap: wrap; gap: 12px; }
    label { display: grid; gap: 4px; font-weight: 700; }
    .choix { display: flex; gap: 8px; align-items: center; font-weight: 400; }
    .beneficiaire { display: grid; grid-template-columns: repeat(auto-fit, minmax(140px, 1fr)); gap: 8px; align-items: end;
      padding: 8px; border: 1px solid #eef1f5; border-radius: 8px; }
  `,
})
export class SouscriptionPage {
  private readonly service = inject(SouscriptionService);
  private readonly brouillons = inject(BrouillonSouscription);
  private readonly router = inject(Router);
  protected readonly produit: Produit =
    inject(ActivatedRoute).snapshot.queryParamMap.get('produit') === 'AV' ? 'AV' : 'PER';
  protected readonly textes = TEXTES[this.produit];
  protected readonly origines = ORIGINES;
  protected readonly quotesParts = QUOTES_PARTS;
  protected readonly eurosAuCentime = eurosAuCentime;
  /** Encadré « Votre simulation » : montants comme dans le simulateur (« 22 800 € »). */
  protected readonly euros = euros;
  protected readonly libellesFrais = LIBELLES_FRAIS;
  /** CU-548 : simulation d'assurance vie gardée dans ce navigateur (24 h) ; absente ou expirée : rien d'affiché. */
  protected readonly simulation = this.produit === 'AV' ? lireSimulation() : null;
  /** CU-555 : simulation PER gardée dans ce navigateur (24 h) ; absente ou expirée : rien d'affiché. */
  protected readonly simulationPer = this.produit === 'PER' ? lireSimulationPer() : null;

  /** « 0,70 % ». */
  protected taux(valeur: number): string {
    return `${valeur.toFixed(2).replace('.', ',')} %`;
  }
  /** Lot 5 : étape du tunnel : versement (ou modification), récapitulatif et signature, confirmation. */
  protected readonly etapeTunnel = computed<CleEtape>(() => {
    const etape = this.donnees()?.etape;
    return etape === 'SIGNEE' ? 'confirmation' : etape === 'SIGNATURE' && !this.modification() ? 'signature' : 'versement';
  });
  /** Page de l'étape qui suit la confirmation (aujourd'hui « Ma gestion »), selon l'ordre du tunnel. */
  protected readonly apresConfirmation = pageSuivante('confirmation');
  protected readonly etat = signal<Etat>('chargement');
  protected readonly donnees = signal<EtatSouscription | null>(null);
  protected readonly modification = signal(false);
  /** Lot 7 : où afficher le refus du serveur : à côté du formulaire du versement, du code SMS, ou en haut. */
  protected readonly zoneErreur = signal<ZoneErreur>('page');
  protected readonly montant = signal('');
  protected readonly origineFonds = signal<OrigineFonds | null>(null);
  protected readonly precision = signal('');
  protected readonly lignes = signal<Ligne[]>([]);
  protected readonly envoi = signal(false);
  protected readonly message = signal('');
  protected readonly erreur = signal('');
  /** CU-539 : « Les frais de votre contrat ont été mis à jour… », affiché au-dessus des nouveaux taux. */
  protected readonly fraisMisAJour = signal('');
  protected readonly sousLeMinimum = computed(() => {
    const montant = lireMontant(this.montant());
    return this.montant().trim() !== '' && (Number.isNaN(montant) || montant < (this.donnees()?.minimum ?? 100));
  });
  // Centièmes entiers : 33,33 + 33,33 + 33,34 totalise exactement 100.
  protected readonly totalCent = computed(() =>
    this.lignes().reduce((total, l) => total + Math.round(lireMontant(l.quotePart) * 100), 0) === 10000);
  protected readonly peutContinuer = computed(() =>
    this.montant().trim() !== '' && !this.sousLeMinimum() && this.origineFonds() !== null
    && (this.origineFonds() !== 'AUTRE' || this.precision().trim() !== '')
    && (this.lignes().length === 0 || (this.lignes().every(ligneComplete) && this.totalCent())));
  protected readonly libelleOrigine = computed(() => {
    const d = this.donnees();
    const libelle = ORIGINES.find((o) => o.code === d?.origineFonds)?.libelle.replace(' (à préciser)', '') ?? '';
    return d?.originePrecision ? `${libelle} : ${d.originePrecision}` : libelle;
  });
  protected readonly resumeClause = computed(() => {
    const beneficiaires = this.donnees()?.beneficiaires ?? [];
    return beneficiaires.length === 0
      ? 'Aucun bénéficiaire désigné : le capital entrera dans votre succession.'
      : `Bénéficiaires : ${beneficiaires.map((b) => `${b.prenom} ${b.nom} (${String(b.quotePartPct).replace('.', ',')} %)`).join(', ')}.`;
  });

  constructor() {
    effect(() => {
      if (this.donnees()?.etape === 'VERSEMENT' || this.modification()) {
        this.brouillons.garder(this.produit, { montant: this.montant(), origineFonds: this.origineFonds(), precision: this.precision(), lignes: this.lignes() });
      }
    });
    this.service.etat(this.produit).subscribe({
      next: (donnees) => {
        if (this.etapeSautee(donnees)) {
          return;
        }
        this.afficher(donnees);
        this.etat.set('affiche');
      },
      error: () => this.etat.set('indisponible'),
    });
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

  protected libelleProfil(profil: keyof typeof PROFILS): string {
    return PROFILS[profil];
  }

  protected valeur(event: Event): string {
    return (event.target as HTMLInputElement).value;
  }

  protected ajouter(): void {
    this.lignes.update((l) => [...l, { nom: '', prenom: '', dateNaissance: '', quotePart: '' }]);
  }

  protected retirer(index: number): void {
    this.lignes.update((l) => l.filter((_, i) => i !== index));
  }

  protected changer(index: number, champ: keyof Ligne, event: Event): void {
    const valeur = this.valeur(event);
    this.lignes.update((l) => l.map((ligne, i) => (i === index ? { ...ligne, [champ]: valeur } : ligne)));
  }

  protected modifier(): void {
    this.modification.set(true);
    this.message.set('');
    this.erreur.set('');
  }

  protected continuer(event: Event): void {
    event.preventDefault();
    if (!this.peutContinuer()) {
      return;
    }
    const beneficiaires: Beneficiaire[] = this.lignes().map((l) => ({
      nom: l.nom.trim(), prenom: l.prenom.trim(), dateNaissance: l.dateNaissance, quotePartPct: lireMontant(l.quotePart),
    }));
    this.appeler(this.service.versement(this.produit, {
      montant: lireMontant(this.montant()), origineFonds: this.origineFonds()!, originePrecision: this.precision().trim(),
      beneficiaires,
    }), '', 'versement');
  }

  protected envoyerCode(): void {
    this.appeler(this.service.envoyerCode(this.produit), (d) => (d.messageControle ? '' : 'Un code vous a été envoyé par SMS.'), 'code');
  }

  protected signer(code: string): void {
    this.fraisMisAJour.set('');
    this.appeler(this.service.signer(this.produit, code, this.donnees()?.versionConditions),
      'Votre contrat est souscrit et votre premier versement est enregistré.', 'code');
  }

  /** Lot 7 : le refus du serveur s'affiche à côté de ce qui a été envoyé (versement ou code SMS), mot pour mot. */
  private appeler(appel: Observable<EtatSouscription>, texte: string | ((d: EtatSouscription) => string), zone: ZoneErreur): void {
    this.zoneErreur.set(zone);
    this.envoi.set(true);
    this.erreur.set('');
    this.message.set('');
    appel.subscribe({
      next: (donnees) => {
        this.afficher(donnees);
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
        if (refus.error?.message === ESTIMATION_CHANGEE) {
          // PER-08 (décision F) : nouveau récapitulatif avec la nouvelle estimation ; le code reçu reste valable.
          this.service.etat(this.produit).subscribe({
            next: (donnees) => {
              this.afficher(donnees);
              this.zoneErreur.set('code');
              this.erreur.set(ESTIMATION_CHANGEE);
            },
          });
        }
      },
    });
  }

  private afficher(donnees: EtatSouscription): void {
    this.donnees.set(donnees);
    this.modification.set(false);
    const brouillon = this.brouillons.lire(this.produit);
    if (donnees.etape === 'VERSEMENT' && donnees.montant === null && brouillon) {
      // D6 : saisie reprise après un retour arrière, tant que la session est ouverte.
      this.montant.set(brouillon.montant);
      this.origineFonds.set(brouillon.origineFonds);
      this.precision.set(brouillon.precision);
      this.lignes.set(brouillon.lignes);
    } else if (donnees.montant !== null) {
      this.montant.set(String(donnees.montant).replace('.', ','));
      this.origineFonds.set(donnees.origineFonds);
      this.precision.set(donnees.originePrecision ?? '');
      this.lignes.set((donnees.beneficiaires ?? []).map((b) => ({
        nom: b.nom, prenom: b.prenom, dateNaissance: b.dateNaissance, quotePart: String(b.quotePartPct).replace('.', ','),
      })));
    }
    const initialSimule = this.simulation?.versementInitial ?? this.simulationPer?.versementInitial ?? 0;
    if (donnees.etape === 'VERSEMENT' && donnees.montant === null && !this.montant().trim() && initialSimule > 0) {
      // CU-548 / CU-555 : versement initial simulé, modifiable ; une saisie déjà faite (brouillon) reste prioritaire.
      this.montant.set(String(initialSimule).replace('.', ','));
    }
    if (donnees.etape === 'SIGNEE') {
      // CU-548 / CU-555 : contrat souscrit, la simulation du produit gardée dans le navigateur est effacée.
      if (this.produit === 'AV') {
        effacerSimulation();
      } else {
        effacerSimulationPer();
      }
    }
  }
}
