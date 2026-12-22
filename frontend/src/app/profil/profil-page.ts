import { HttpErrorResponse } from '@angular/common/http';
import { BoutonFonctionnalite } from '../fonctionnalites/bouton-fonctionnalite';
import { Component, DestroyRef, ElementRef, computed, inject, signal, viewChild } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { catchError, forkJoin, of, timeout } from 'rxjs';
import { FiscaliteService, Situation } from '../fiscalite/fiscalite';
import { SuiviSession } from '../session/suivi-session';
import { Tunnel, pageSuivante } from '../tunnel/tunnel';
import { InfoBulle } from '../pedagogie/info-bulle';
import { ErreurChamp } from '../pedagogie/erreur-champ';
import { BrouillonProfil, SaisieProfil } from './brouillon-profil';
import { EtatProfil, LIBELLES_PROFIL, LIBELLES_STATUT, Profil, ProfilService, QUESTIONS, Question, reponsesDe } from './profil';

type Message = { texte: string; erreur: boolean };

const INDISPONIBLE = 'Le service est momentanément indisponible. Veuillez réessayer plus tard.';
/** CU-570 : réponses reprises de « Ma situation fiscale ». */
const CHAMPS_FISCAUX = ['plafondRetraiteEuros', 'plafondRetraiteAnnee', 'tmi'];
/** Au-delà, le profil s'affiche sans la situation fiscale. */
const ATTENTE_SITUATION_MS = 5_000;
const GROUPES = [...new Set(QUESTIONS.map((q) => q.groupe))].map((nom) => ({
  nom,
  questions: QUESTIONS.filter((q) => q.groupe === nom),
}));

/** « 24/11/2026 », heure de Paris. */
export function formaterJour(date: string): string {
  return new Intl.DateTimeFormat('fr-FR', { timeZone: 'Europe/Paris' }).format(new Date(date));
}

// CU-10 (US-05) : page « Mon profil investisseur » de l'espace. Statut du profil, questionnaire pré-rempli avec la
// dernière version (revalidation après 12 mois), erreurs du backend affichées sous chaque question, et historique
// des versions avec leur date.
@Component({
  selector: 'app-profil-page',
  imports: [Tunnel, InfoBulle, ErreurChamp, BoutonFonctionnalite, RouterLink],
  template: `
    <div class="page">
      <app-tunnel [produit]="produit ?? 'PER'" etape="profil" [actif]="produit !== null">
      <section class="block">
        <div class="wrap">
          <div class="eyebrow">Épargne et placements</div>
          <h1 class="titre">Mon profil investisseur</h1>
          <p class="lead">
            Rempli une fois, il sert à toutes vos souscriptions de PER et d’assurance vie pendant 12 mois.
          </p>

          <div class="profil">
            @if (indisponible()) {
              <p class="ko" role="alert">{{ indisponible() }}</p>
            } @else if (etat(); as e) {
              <p class="statut" data-test="statut">
                Statut : <b>{{ libelleStatut[e.statut] }}</b>
                @switch (e.statut) {
                  @case ('VALIDE') {
                    · profil {{ libelleProfil[e.profil!.profilInvestisseur] }}, valable jusqu’au {{ jour(e.profil!.revaliderLe) }}.
                  }
                  @case ('A_REVALIDER') {
                    · votre profil a plus de 12 mois. Vérifiez vos réponses, déjà pré-remplies, puis validez-le à nouveau.
                  }
                  @default {
                    · répondez à toutes les questions pour pouvoir souscrire un PER ou une assurance vie.
                  }
                }
              </p>
              <!-- PER-08 (CU-315, décision A) : plafond et TMI se mettent à jour sans revalider le questionnaire. -->
              <p data-test="lien-situation-fiscale" (click)="garder()">
                <app-bouton-fonctionnalite cle="situation-fiscale" classe="lien">Mettre à jour mon plafond d’épargne retraite et ma TMI</app-bouton-fonctionnalite>
              </p>
              <!-- CU-545 (PER-26) : l'avis est lu dans le navigateur, sur la page « Ma situation fiscale ». -->
              <p data-test="importer-avis" (click)="garder()">
                <app-bouton-fonctionnalite cle="situation-fiscale" classe="btn o sm" [parametres]="parametresImport">Importer mon avis d'imposition (PDF)</app-bouton-fonctionnalite>
              </p>

              @if (message(); as m) {
                <p class="message" [class.ko]="m.erreur" [attr.role]="m.erreur ? 'alert' : 'status'">{{ m.texte }}</p>
              }
              @if (information()) {
                <p class="information" role="status" data-test="information">{{ information() }}</p>
                @if (produit) {
                  <a class="btn p sm" [routerLink]="suite" [queryParams]="{ produit }" data-test="continuer">Continuer ma souscription</a>
                }
              }

              <form #formulaire (submit)="valider($event)" novalidate>
                @for (groupe of groupes; track groupe.nom) {
                  <fieldset>
                    <legend>{{ groupe.nom }}</legend>
                    @for (q of groupe.questions; track q.id) {
                      @if (q.id === 'plafondRetraiteEuros' && origineFiscale()) {
                        <p data-test="origine-fiscale">{{ origineFiscale() }}</p>
                      }
                      <div class="question">
                        <label [for]="q.id">{{ q.libelle }}</label>
                        @if (q.id === 'plafondRetraiteEuros') {
                          <app-info terme="plafond-retraite" />
                        }
                        @if (q.choix) {
                          <select [id]="q.id" [name]="q.id" [attr.aria-invalid]="!!erreurs()[q.id]" [attr.aria-describedby]="erreurs()[q.id] ? q.id + '-erreur' : null">
                            <option value="">Choisir</option>
                            @for (c of q.choix; track c[0]) {
                              <option [value]="c[0]" [selected]="valeur(q) === c[0]">{{ c[1] }}</option>
                            }
                          </select>
                        } @else {
                          <input type="number" min="0" step="1" [id]="q.id" [name]="q.id" [value]="valeur(q)"
                            [attr.aria-invalid]="!!erreurs()[q.id]" [attr.aria-describedby]="erreurs()[q.id] ? q.id + '-erreur' : null" />
                        }
                        @if (q.aide) {
                          <small>{{ q.aide }}</small>
                        }
                        <app-erreur-champ [pour]="q.id" [message]="erreurs()[q.id]" />
                      </div>
                    }
                  </fieldset>
                }
                <label class="accord">
                  <input type="checkbox" id="consentement" name="consentement" />
                  J’accepte que mes réponses soient utilisées pour mes souscriptions.
                </label>
                @if (erreurs()['consentement']; as erreur) {
                  <span class="ko">{{ erreur }}</span>
                }
                <button type="submit" [disabled]="envoi()">Valider mon profil</button>
              </form>

              @if (versions().length) {
                <h2>Mes versions</h2>
                @for (v of versions(); track v.version) {
                  <details>
                    <summary>Version {{ v.version }} du {{ jour(v.valideLe) }} · profil {{ libelleProfil[v.profilInvestisseur] }}</summary>
                    <ul>
                      @for (q of questions; track q.id) {
                        <li>{{ q.libelle }} : {{ libelle(q, v) }}</li>
                      }
                    </ul>
                  </details>
                }
              }
            } @else {
              <p>Chargement…</p>
            }
          </div>
        </div>
      </section>
      </app-tunnel>
    </div>
  `,
  styles: `
    .profil { background: #fff; border: 1px solid #e5eaf3; border-radius: 20px; padding: 24px; display: grid; grid-template-columns: minmax(0, 1fr); gap: 16px; }
    p { color: #5d6887; line-height: 1.6; margin: 0; }
    h2 { color: #0b2545; font-size: 18px; margin: 12px 0 0; }
    form { display: grid; grid-template-columns: minmax(0, 1fr); gap: 16px; }
    fieldset { border: 1px solid #e5eaf3; border-radius: 14px; padding: 12px 16px; display: grid; gap: 12px; min-width: 0; }
    legend { color: #0b2545; font-weight: 700; padding: 0 6px; }
    .question { display: grid; grid-template-columns: minmax(0, 1fr); gap: 4px; }
    label { font-size: 14px; color: #0f1b33; font-weight: 600; }
    small { color: #5d6887; }
    select, input[type='number'] { padding: 8px 10px; border: 1px solid #b7c3d9; border-radius: 8px; font: inherit; min-width: 0; max-width: 460px; }
    [aria-invalid='true'] { border-color: #b3261e; }
    .accord { display: flex; gap: 8px; align-items: flex-start; font-weight: 400; }
    button { justify-self: start; padding: 10px 18px; border-radius: 8px; border: 1px solid #0b2545; background: #0b2545; color: #fff; font: inherit; cursor: pointer; }
    button[disabled] { opacity: .6; cursor: default; }
    summary { cursor: pointer; color: #0f1b33; }
    ul { color: #5d6887; line-height: 1.6; }
    .statut b { color: #0b2545; }
    .message { font-weight: 600; color: #0a7d63; }
    .information { font-weight: 600; color: #8a4b00; }
    a.btn { justify-self: start; }
    .ko { color: #b3261e; font-weight: 600; }
  `,
})
export class ProfilPage {
  private readonly suivi = inject(SuiviSession);
  private readonly service = inject(ProfilService);
  private readonly router = inject(Router);
  /** Lot 5 : étape 1 du tunnel quand le questionnaire est ouvert depuis une souscription (?produit=PER|AV). */
  protected readonly produit = ((p) => (p === 'PER' || p === 'AV' ? p : null))(inject(ActivatedRoute).snapshot.queryParamMap.get('produit'));

  protected readonly groupes = GROUPES;
  protected readonly questions = QUESTIONS;
  protected readonly libelleStatut = LIBELLES_STATUT;
  protected readonly libelleProfil = LIBELLES_PROFIL;
  protected readonly jour = formaterJour;
  protected readonly identifiant = signal('');
  protected readonly etat = signal<EtatProfil | null>(null);
  protected readonly versions = signal<Profil[]>([]);
  protected readonly indisponible = signal('');
  protected readonly erreurs = signal<Record<string, string>>({});
  protected readonly message = signal<Message | null>(null);
  protected readonly envoi = signal(false);
  /** CU-570 : « Votre situation fiscale n'a pas été mise à jour. », vide sinon. */
  protected readonly information = signal('');
  protected readonly suite = pageSuivante('profil');
  protected readonly parametresImport: Record<string, string> = { import: 'avis', ...(this.produit ? { produit: this.produit } : {}) };

  private readonly fiscalite = inject(FiscaliteService);
  private readonly brouillons = inject(BrouillonProfil);
  private readonly formulaire = viewChild<ElementRef<HTMLFormElement>>('formulaire');
  /** Situation fiscale lue (enVigueur null : aucune) ; null si elle n'a pas pu l'être (désactivée ou en erreur). */
  private readonly situation = signal<{ enVigueur: Situation | null } | null>(null);
  private readonly brouillon = signal<SaisieProfil | null>(null);
  /** Ligne enregistrée en vigueur : le questionnaire seul n'en est pas une, le profil le relit déjà. */
  private readonly enregistree = computed(() => {
    const v = this.situation()?.enVigueur;
    return v?.id ? v : null;
  });
  /** Situation à reprendre dans les trois champs ; après un import abandonné, la saisie de la cliente est gardée. */
  private readonly aReprendre = computed(() => {
    const v = this.enregistree();
    return v && this.brouillon()?.situationId !== v.id ? v : null;
  });
  protected readonly origineFiscale = computed(() => {
    const v = this.aReprendre();
    return v?.saisieLe ? `Repris de votre ${v.origine === 'AVIS_IMPOSITION' ? "avis d'imposition" : 'situation fiscale'} du ${formaterJour(v.saisieLe)}` : '';
  });

  constructor() {
    inject(DestroyRef).onDestroy(() => this.suivi.arreter());
    this.suivi.ouvrir().subscribe({
      next: (session) => {
        this.identifiant.set(session.identifiant);
        this.brouillon.set(this.brouillons.reprendre(session.identifiant));
        this.charger();
      },
      error: () => undefined,
    });
  }

  /** Réponse pré-remplie : situation fiscale (trois champs), saisie gardée pendant un import, sinon dernière version. */
  protected valeur(q: Question): string {
    const v = this.aReprendre();
    if (v && CHAMPS_FISCAUX.includes(q.id)) {
      return this.valeurFiscale(q.id, v);
    }
    return this.brouillon()?.valeurs[q.id] ?? String(this.etat()?.profil?.reponses[q.id] ?? '');
  }

  /** Avant d'ouvrir « Ma situation fiscale » : les réponses commencées sont gardées en mémoire. */
  protected garder(): void {
    const donnees = new FormData(this.formulaire()!.nativeElement);
    const valeurs = Object.fromEntries(QUESTIONS.map((q) => [q.id, String(donnees.get(q.id) ?? '')]));
    this.brouillons.garder({ identifiant: this.identifiant(), valeurs, situationId: this.enregistree()?.id ?? null });
  }

  /** Plafond en euros entiers, arrondi à l'euro inférieur (même règle au serveur, SituationDepuisProfil). */
  private valeurFiscale(id: string, v: Situation): string {
    return String((id === 'tmi' ? v.tmi : id === 'plafondRetraiteAnnee' ? v.anneePlafond : Math.floor(v.plafondEuros)) ?? '');
  }

  protected libelle(q: Question, version: Profil): string {
    const valeur = String(version.reponses[q.id] ?? '');
    return q.choix?.find(([code]) => code === valeur)?.[1] ?? valeur;
  }

  protected valider(event: Event): void {
    event.preventDefault();
    const formulaire = new FormData(event.target as HTMLFormElement);
    this.envoi.set(true);
    this.information.set('');
    const affichee = this.situation() && { id: this.enregistree()?.id ?? null };
    this.service.valider(reponsesDe(formulaire), formulaire.has('consentement'), affichee).subscribe({
      next: (profil) => {
        this.envoi.set(false);
        this.erreurs.set({});
        this.message.set({
          texte: `Profil validé : ${LIBELLES_PROFIL[profil.profilInvestisseur]}. À revalider avant le ${formaterJour(profil.revaliderLe)}.`,
          erreur: false,
        });
        this.information.set(profil.information ?? '');
        this.brouillons.oublier();
        // Lot 5 : profil validé dans le tunnel : retour automatique à l'étape 2 (documents). CU-570 : sauf s'il y a un
        // message à lire ; la cliente continue alors avec le bouton.
        if (this.produit && !profil.information) {
          void this.router.navigate([pageSuivante('profil')], { queryParams: { produit: this.produit } });
          return;
        }
        this.brouillon.set(null);
        this.charger();
      },
      error: (erreur: HttpErrorResponse) => {
        this.envoi.set(false);
        if (erreur.status === 409) {
          this.erreurs.set({});
          this.message.set({ texte: erreur.error?.message, erreur: true });
          this.relireSituation();
          return;
        }
        this.erreurs.set(erreur.status === 400 ? (erreur.error?.champs ?? {}) : {});
        this.message.set({ texte: erreur.status === 400 ? erreur.error?.message : INDISPONIBLE, erreur: true });
      },
    });
  }

  private lireSituation() {
    return this.fiscalite.situation().pipe(timeout(ATTENTE_SITUATION_MS), catchError(() => of(null)));
  }

  /** CU-570 : situation changée depuis l'ouverture : seuls les trois champs prennent les nouvelles valeurs. */
  private relireSituation(): void {
    this.lireSituation().subscribe((situation) => {
      const v = situation?.enVigueur;
      if (!v) {
        return;
      }
      this.situation.set(situation);
      for (const id of CHAMPS_FISCAUX) {
        // La cliente a pu modifier le champ : sa valeur affichée est remplacée même si la valeur pré-remplie est la même.
        (this.formulaire()!.nativeElement.elements.namedItem(id) as HTMLInputElement | HTMLSelectElement).value = this.valeurFiscale(id, v);
      }
    });
  }

  private charger(): void {
    forkJoin([this.service.lire(), this.lireSituation()]).subscribe({
      next: ([etat, situation]) => {
        this.situation.set(situation);
        this.etat.set(etat);
      },
      // 401 : retour à la connexion par l'intercepteur sessionFermee (CU-169).
      error: (erreur: HttpErrorResponse) => erreur.status !== 401 && this.indisponible.set(INDISPONIBLE),
    });
    this.service.versions().subscribe({ next: (versions) => this.versions.set(versions), error: () => undefined });
  }
}
