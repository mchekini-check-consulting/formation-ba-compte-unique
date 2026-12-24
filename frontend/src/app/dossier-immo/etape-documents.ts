import { HttpErrorResponse, HttpEventType } from '@angular/common/http';
import { Component, DestroyRef, ElementRef, Injector, OnInit, afterNextRender, computed, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { BoutonFonctionnalite } from '../fonctionnalites/bouton-fonctionnalite';
import { dateLongue } from '../livret-a/parametres';
import { STYLE_SIMULATEUR } from '../simulateurs/style-simulateur';
import { DocumentDemande, Documents, ETATS, FichierDepose, TAILLE_MAX, tailleLisible } from './documents';
import { DossierImmoService } from './dossier-immo';

const IMPOSSIBLE = 'Votre demande n’a pas pu aboutir. Réessayez dans un instant.';
const INTERROMPU = 'L’envoi a été interrompu. Réessayez.';
const TROP_LOURD = 'Fichier trop lourd : 10 Mo maximum.';

// CU-604, étape 8 : dépôt des justificatifs, un fichier par envoi. Présentation du dépôt reprise de l'ouverture de compte
// (etape-piece.html). Le nom d'un fichier n'est affiché qu'ici : ni adresse de page, ni stockage du navigateur.
@Component({
  selector: 'app-etape-documents',
  imports: [BoutonFonctionnalite],
  template: `
    @if (vue(); as v) {
      @if (v.environnementTest) { <p class="alerte" data-test="environnement-test">Environnement de test : déposez uniquement des documents fictifs.</p> }
      @if (v.messageDepot) { <p class="alerte" data-test="message-depot">{{ v.messageDepot }}</p> }
      <p class="compteur" data-test="compteur"><strong>{{ v.recus }} sur {{ v.obligatoires }}</strong> {{ v.obligatoires > 1 ? 'documents obligatoires reçus' : 'document obligatoire reçu' }}</p>
      @if (v.complet) { <p class="atout" data-test="complet">Tous vos documents sont reçus.</p> }
      <p class="aide">« Reçu » veut dire que votre document est déposé, pas encore vérifié. PDF, PNG ou JPEG, 10 Mo maximum par fichier, 5 fichiers par document. Un fichier par envoi.</p>
      <label class="choix"><input type="checkbox" data-test="aucun-compte" [checked]="v.aucunCompteAilleurs" [disabled]="!v.choixComptesPossible || occupe()" (change)="declarer($event)" /> Je n’ai aucun compte dans une autre banque</label>

      <ul class="documents">
        @for (d of v.documents; track d.cle) {
          <li [attr.data-test]="'document-' + d.cle">
            <div class="entete">
              <h3 tabindex="-1" [id]="'titre-' + d.cle">{{ d.titre }}</h3>
              <span class="etat" [class]="d.etat" data-test="etat">{{ etats[d.etat] }}@if (d.etat === 'RECU' && d.le) { le {{ jour(d.le) }}}</span>
            </div>
            <p>{{ d.aFournir }}</p>
            @if (d.utilite) { <p class="aide">{{ d.utilite }}</p> }
            @if (d.raison) { <p class="alerte" data-test="raison">À remplacer : {{ d.raison }}</p> }
            @for (f of d.fichiers; track f.id) {
              <div class="fichier" data-test="fichier">
                <span>{{ nom(f) }} · {{ taille(f.taille) }}</span>
                <span class="actions">
                  <button type="button" class="lien" data-test="telecharger" [disabled]="occupe()" [attr.aria-label]="'Télécharger ' + nom(f)" (click)="telecharger(d, f)">Télécharger</button>
                  @if (d.suppression) { <button type="button" class="lien" data-test="supprimer-fichier" [id]="'supprimer-' + f.id" [disabled]="occupe()" [attr.aria-label]="'Supprimer ' + nom(f)" (click)="demander(f)">Supprimer</button> }
                </span>
              </div>
              @if (aSupprimer() === f.id) {
                <div class="alerte" role="alertdialog" aria-label="Supprimer ce fichier ?" [attr.aria-describedby]="'question-' + f.id" data-test="confirmer-fichier" (keydown.escape)="garder(f, $event)">
                  <p [id]="'question-' + f.id">Supprimer ce fichier ? Vous ne pourrez pas le retrouver.</p>
                  <span class="actions">
                    <button type="button" class="btn o sm" id="garder-fichier" data-test="garder-fichier" (click)="garder(f)">Garder</button>
                    <button type="button" class="btn p sm" data-test="supprimer-fichier-oui" [disabled]="occupe()" (click)="supprimer(d, f)">Oui, supprimer</button>
                  </span>
                </div>
              }
            }
            @if (d.depot) {
              <input type="file" class="visuellement-cache champ-fichier" accept=".pdf,.png,.jpg,.jpeg" [id]="'fichier-' + d.cle" [attr.aria-label]="(d.etat === 'A_REMPLACER' ? 'Remplacer : ' : 'Déposer un fichier : ') + d.titre" [attr.aria-describedby]="erreur()?.cle === d.cle ? 'erreur-' + d.cle : null" [disabled]="occupe()" (change)="choisir(d, $event)" />
              <label class="depot" [for]="'fichier-' + d.cle" [class.survol]="survol() === d.cle" (dragover)="survoler($event, d.cle)" (dragleave)="survoler($event, null)" (drop)="lacher(d, $event)">
                <strong>{{ d.etat === 'A_REMPLACER' ? 'Glissez votre nouveau fichier ici' : d.fichiers.length ? 'Glissez un autre fichier ici' : 'Glissez votre fichier ici' }}</strong> ou choisissez-le sur votre appareil
              </label>
            }
            @if (envoi()?.cle === d.cle) {
              <progress max="100" [value]="envoi()!.pourcent" aria-label="Progression de l’envoi" data-test="progression">{{ envoi()!.pourcent }} %</progress>
            }
            @if (erreur()?.cle === d.cle) { <p class="alerte" role="alert" [id]="'erreur-' + d.cle" data-test="erreur">{{ erreur()!.texte }}</p> }
          </li>
        }
      </ul>
      <app-bouton-fonctionnalite cle="envoi-dossier-immo" classe="btn p">Envoyer mon dossier</app-bouton-fonctionnalite>
    } @else if (!erreur()) {
      <p data-test="chargement-documents">Chargement…</p>
    }
    @if (erreur()?.cle === '') {
      <p class="alerte" role="alert" data-test="erreur">{{ erreur()!.texte }}</p>
      @if (!vue()) { <button type="button" class="btn p" data-test="recharger" (click)="charger()">Réessayer</button> }
    }
    <p role="status" [class]="occupe() ? 'info' : 'visuellement-cache'" data-test="annonce">{{ annonce() }}</p>
  `,
  styles: STYLE_SIMULATEUR + `
    :host { display: grid; grid-template-columns: minmax(0, 1fr); gap: 12px; } p, h3 { margin: 0; } h3 { font-size: 16px; overflow-wrap: anywhere; } h3:focus { outline: none; }
    .compteur { font-size: 18px; }
    .documents { list-style: none; margin: 0; padding: 0; display: grid; gap: 12px; }
    .documents > li { display: grid; grid-template-columns: minmax(0, 1fr); gap: 8px; border: 1px solid #e5eaf3; border-radius: 12px; padding: 14px; }
    .entete, .fichier { display: flex; flex-wrap: wrap; gap: 6px 12px; justify-content: space-between; align-items: center; }
    .fichier { border: 1px solid #e5eaf3; border-radius: 10px; padding: 10px 12px; overflow-wrap: anywhere; } .fichier > * { min-width: 0; }
    .actions { display: flex; flex-wrap: wrap; gap: 8px 16px; }
    .alerte .actions { margin-top: 10px; }
    .etat { font-size: 13px; font-weight: 700; padding: 4px 10px; border-radius: 12px; background: #e3ebf5; color: #2c4a6e; }
    .etat.RECU, .etat.ACCEPTE { background: #e7f8f3; color: #067647; } .etat.A_REMPLACER { background: #fff4e5; color: #8a4b00; }
    .depot { display: block; cursor: pointer; border: 2px dashed #8fa3c4; border-radius: 14px; padding: 14px; text-align: center; font-weight: 400; background: #fbfdff; }
    .depot.survol { border-color: #0b2545; } .champ-fichier:focus-visible + .depot { outline: 3px solid #0b2545; outline-offset: 2px; } .champ-fichier:disabled + .depot { opacity: .55; cursor: default; }
    /* La règle commune des champs (100 % de large) élargirait la page. */
    input.champ-fichier[type="file"] { width: 1px; } progress { width: 100%; }
  `,
})
export class EtapeDocuments implements OnInit {
  private readonly service = inject(DossierImmoService);
  private readonly hote = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly fin = inject(DestroyRef);

  readonly dossierId = input.required<number>();
  /** Un dépôt repousse la date d'effacement affichée par la page. */
  readonly depose = output<void>();
  /** Liste à jour : la page en a besoin pour le récapitulatif et la suppression du dossier. */
  readonly lue = output<Documents>();

  protected readonly etats = ETATS;
  protected readonly taille = tailleLisible;
  protected readonly jour = (date: string) => dateLongue(date.slice(0, 10));
  protected readonly nom = (f: FichierDepose) => f.nom ?? `Fichier ${f.format}`;

  protected readonly vue = signal<Documents | null>(null);
  protected readonly envoi = signal<{ cle: string; pourcent: number } | null>(null);
  protected readonly occupe = signal(false);
  protected readonly annonce = signal('');
  /** cle vide : erreur qui ne concerne pas un document précis. */
  protected readonly erreur = signal<{ cle: string; texte: string } | null>(null);
  protected readonly aSupprimer = signal<number | null>(null);
  protected readonly survol = signal<string | null>(null);
  /** Un envoi en cours : la page demande avant de quitter. */
  readonly modifiee = computed(() => this.envoi() !== null);

  ngOnInit(): void {
    this.charger();
  }

  protected charger(): void {
    this.erreur.set(null);
    this.lire();
  }

  protected survoler(event: Event, cle: string | null): void {
    event.preventDefault();
    this.survol.set(cle);
  }

  protected lacher(d: DocumentDemande, event: DragEvent): void {
    this.survoler(event, null);
    const fichiers = event.dataTransfer?.files;
    if (this.occupe() || !fichiers?.length) {
      return;
    }
    if (fichiers.length > 1) {
      this.erreur.set({ cle: d.cle, texte: 'Déposez un seul fichier à la fois.' });
    } else {
      this.envoyer(d, fichiers[0]);
    }
  }

  protected choisir(d: DocumentDemande, event: Event): void {
    const champ = event.target as HTMLInputElement;
    const fichier = champ.files?.[0];
    if (fichier) {
      this.envoyer(d, fichier);
    }
    // Vidé : le même fichier peut être choisi de nouveau.
    champ.value = '';
  }

  protected declarer(event: Event): void {
    const champ = event.target as HTMLInputElement;
    this.commencer('');
    this.service.declarerAutresBanques(this.dossierId(), champ.checked).pipe(takeUntilDestroyed(this.fin)).subscribe({
      next: (v) => this.finir(v, 'Votre réponse est enregistrée.', '[data-test="aucun-compte"]'),
      error: (r: HttpErrorResponse) => {
        champ.checked = !champ.checked;
        this.echec('', r, '[data-test="aucun-compte"]');
      },
    });
  }

  protected demander(f: FichierDepose): void {
    this.erreur.set(null);
    this.aSupprimer.set(f.id);
    this.viser('#garder-fichier');
  }

  protected garder(f: FichierDepose, event?: Event): void {
    event?.stopPropagation();
    this.aSupprimer.set(null);
    this.viser(`#supprimer-${f.id}`);
  }

  protected supprimer(d: DocumentDemande, f: FichierDepose): void {
    this.commencer('');
    this.service.supprimerFichier(this.dossierId(), f.id).pipe(takeUntilDestroyed(this.fin)).subscribe({
      next: (v) => this.finir(v, 'Votre fichier est supprimé.', `[id="titre-${d.cle}"]`),
      error: (r: HttpErrorResponse) => this.echec(d.cle, r, `[id="titre-${d.cle}"]`),
    });
  }

  protected telecharger(d: DocumentDemande, f: FichierDepose): void {
    this.commencer('Téléchargement en cours…');
    this.service.telechargerFichier(this.dossierId(), f.id).pipe(takeUntilDestroyed(this.fin)).subscribe({
      next: (contenu) => {
        const adresse = URL.createObjectURL(contenu);
        const lien = document.createElement('a');
        lien.href = adresse;
        lien.download = this.nom(f);
        lien.click();
        setTimeout(() => URL.revokeObjectURL(adresse));
        this.occupe.set(false);
        this.annonce.set('Votre fichier est téléchargé.');
      },
      error: () => this.echec(d.cle, null, null),
    });
  }

  private envoyer(d: DocumentDemande, fichier: File): void {
    if (fichier.size > TAILLE_MAX) {
      this.erreur.set({ cle: d.cle, texte: TROP_LOURD });
      return;
    }
    this.commencer('Envoi de votre fichier en cours…');
    this.envoi.set({ cle: d.cle, pourcent: 0 });
    this.service.deposer(this.dossierId(), d.cle, fichier).pipe(takeUntilDestroyed(this.fin)).subscribe({
      next: (e) => {
        if (e.type === HttpEventType.UploadProgress && e.total) {
          const pourcent = Math.round((100 * e.loaded) / e.total);
          this.envoi.set({ cle: d.cle, pourcent });
          if (pourcent === 100) {
            this.annonce.set('Vérification de votre fichier…');
          }
        } else if (e.type === HttpEventType.Response) {
          this.finir(e.body!, 'Votre fichier est reçu.', `[id="fichier-${d.cle}"]`, `[id="titre-${d.cle}"]`);
          this.depose.emit();
        }
      },
      error: (r: unknown) => {
        const refus = r instanceof HttpErrorResponse && r.status !== 0 ? r : null;
        this.echec(d.cle, refus, `[id="fichier-${d.cle}"]`, INTERROMPU);
        if (!refus) {
          // La réponse a pu se perdre après l'enregistrement : la liste montre ce qui est réellement reçu.
          this.lire();
        }
      },
    });
  }

  private lire(): void {
    this.service.documents(this.dossierId()).pipe(takeUntilDestroyed(this.fin)).subscribe({
      next: (v) => this.montrer(v),
      error: (r: HttpErrorResponse) => {
        if (!this.erreur()) {
          this.erreur.set({ cle: '', texte: r.error?.message ?? IMPOSSIBLE });
        }
      },
    });
  }

  private commencer(annonce: string): void {
    this.erreur.set(null);
    this.annonce.set(annonce);
    this.occupe.set(true);
  }

  private finir(v: Documents, annonce: string, ...cibles: string[]): void {
    this.montrer(v);
    this.liberer();
    this.annonce.set(annonce);
    this.viser(...cibles);
  }

  private echec(cle: string, refus: HttpErrorResponse | null, cible: string | null, defaut = IMPOSSIBLE): void {
    this.liberer();
    this.annonce.set('');
    this.erreur.set({ cle, texte: refus?.status === 413 ? TROP_LOURD : (refus?.error?.message ?? (refus ? IMPOSSIBLE : defaut)) });
    if (cible) {
      this.viser(cible);
    }
  }

  private montrer(v: Documents): void {
    this.vue.set(v);
    this.lue.emit(v);
  }

  private liberer(): void {
    this.occupe.set(false);
    this.envoi.set(null);
    this.aSupprimer.set(null);
  }

  /** Première cible encore présente. */
  private viser(...cibles: string[]): void {
    afterNextRender(() => {
      const trouvees = cibles.map((c) => this.hote.nativeElement.querySelector<HTMLElement>(c));
      trouvees.find((e) => e !== null)?.focus();
    }, { injector: this.injector });
  }
}
