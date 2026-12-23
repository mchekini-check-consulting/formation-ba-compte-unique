import { HttpErrorResponse } from '@angular/common/http';
import { Component, ElementRef, OnDestroy, effect, inject, input, output, signal, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { Observable, catchError, exhaustMap, filter, interval, map, of, take } from 'rxjs';
import { FonctionnalitesService } from '../fonctionnalites/fonctionnalites';
import { scenarioChoisi } from '../outils-test/scenarios';
import { BouchonsIdentiteService, Suite } from './bouchons-identite';
import { DossierService, EtapeApresReprise, messageSansReponse } from './dossier';
import { MESSAGE_ANNULATION, MESSAGE_INDISPONIBLE } from './regles';

/** Selfies de test du bouchon Stripe Identity (bouchons-identite/README.md). */
export const SCENARIOS_SELFIE = [
  { code: 'SELFIE_CONFORME', libelle: 'Selfie conforme (score 96 %)' },
  { code: 'SELFIE_DIFFERENT', libelle: 'Selfie différent (score 42 %)' },
  { code: 'SCORE_89', libelle: 'Score 89 % (juste sous le seuil de 90 %)' },
  { code: 'PHOTO_ECRAN', libelle: 'Photo imprimée ou vidéo présentée à la caméra' },
  { code: 'SERVICE_INDISPONIBLE', libelle: 'Service indisponible' },
];

type Etat = 'guidage' | 'camera' | 'refusee';

/** Outils de recette : intervalle entre deux lectures du résultat du selfie. */
export const DELAI_SONDAGE_MS = 5000;

// Écran « Vérification de présence » (CUB-10, maquette écrans 2 et 3) : la caméra est
// demandée au navigateur ; si elle est refusée, rien n'est transmis et la vérification peut
// être relancée. Le bouchon ne reçoit pas d'image : le scénario de test la remplace.
@Component({
  selector: 'app-etape-selfie',
  templateUrl: './etape-selfie.html',
})
export class EtapeSelfie implements OnDestroy {
  private readonly bouchons = inject(BouchonsIdentiteService);
  private readonly dossiers = inject(DossierService);

  readonly dossierId = input.required<string>();
  /** CU-573 : reprise d'un dossier ; le selfie est vérifié par le serveur, qui met alors le dossier à jour. */
  readonly reprise = input(false);
  /** Où continuer après une reprise ; null : étape suivante. */
  readonly valide = output<EtapeApresReprise | null>();
  readonly annule = output<string>();
  readonly retour = output<void>();

  /** D4 : résultat simulé choisi sur /test/scenarios, lu à l'envoi (jamais affiché à la cliente). */
  private readonly scenario = () => scenarioChoisi('ouverture.selfie', SCENARIOS_SELFIE);
  protected readonly etat = signal<Etat>('guidage');
  protected readonly message = signal<string | null>(null);
  protected readonly enCours = signal(false);

  private readonly video = viewChild<ElementRef<HTMLVideoElement>>('video');
  private flux: MediaStream | null = null;

  /** Outils de test actifs (local, dev et qualif) ; toujours faux en préproduction et en production. */
  private readonly outilsTest = toSignal(
    inject(FonctionnalitesService).etats().pipe(map((etats) => !!etats['outils-test'])),
    { initialValue: false },
  );

  constructor() {
    effect(() => {
      const video = this.video()?.nativeElement;
      if (video && this.flux) {
        video.srcObject = this.flux;
      }
    });
    // Outils de recette (PO, 13/12/2026) : « Passer la vérification de présence » (/test/presence) enregistre un
    // selfie conforme pour ce dossier ; l'écran le voit et passe seul à l'étape suivante, sans rien afficher de plus.
    effect((nettoyer) => {
      if (!this.outilsTest()) {
        return;
      }
      const sondage = interval(DELAI_SONDAGE_MS)
        .pipe(
          filter(() => !this.enCours()),
          exhaustMap(() => this.bouchons.dernierSelfie(this.dossierId()).pipe(catchError(() => of(null)))),
          filter((selfie) => selfie?.resultat === 'CORRESPONDANCE'),
          take(1),
        )
        .subscribe(() => {
          if (this.reprise()) {
            this.verifier(null);
            return;
          }
          this.arreterCamera();
          this.valide.emit(null);
        });
      nettoyer(() => sondage.unsubscribe());
    });
  }

  protected async demarrerCamera(): Promise<void> {
    this.message.set(null);
    try {
      if (!navigator.mediaDevices?.getUserMedia) {
        throw new Error('caméra non disponible');
      }
      this.flux = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'user' } });
      this.etat.set('camera');
    } catch {
      // CUB-10 : ni annulation ni échec de contrôle, le dossier reste « En cours de vérification ».
      this.etat.set('refusee');
    }
  }

  /** selfie : null pour celui enregistré depuis les outils de recette (reprise seulement). */
  protected verifier(selfie: string | null = this.scenario()): void {
    this.enCours.set(true);
    this.message.set(null);
    const verification: Observable<{ suite: Suite; message: string | null; etape?: EtapeApresReprise | null }> = this.reprise()
      ? this.dossiers.verifierSelfieReprise(this.dossierId(), selfie)
      : this.bouchons.verifierSelfie(this.dossierId(), selfie!);
    verification.subscribe({
      next: (reponse) => {
        this.enCours.set(false);
        if (reponse.suite === 'POURSUIVRE') {
          this.arreterCamera();
          this.valide.emit(reponse.etape ?? null);
        } else if (reponse.suite === 'ANNULER') {
          this.arreterCamera();
          this.annule.emit(reponse.message ?? MESSAGE_ANNULATION);
        } else {
          this.message.set(reponse.message ?? MESSAGE_INDISPONIBLE);
        }
      },
      error: (erreur: HttpErrorResponse) => {
        this.enCours.set(false);
        this.message.set(messageSansReponse(erreur, this.reprise()));
      },
    });
  }

  protected revenir(): void {
    this.arreterCamera();
    this.retour.emit();
  }

  ngOnDestroy(): void {
    this.arreterCamera();
  }

  private arreterCamera(): void {
    this.flux?.getTracks().forEach((piste) => piste.stop());
    this.flux = null;
  }
}
