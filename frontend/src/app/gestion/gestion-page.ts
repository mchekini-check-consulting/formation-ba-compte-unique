import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { EtiquetteFondsEuros } from '../pedagogie/etiquette-fonds-euros';
import { Observable } from 'rxjs';
import { BoutonFonctionnalite } from '../fonctionnalites/bouton-fonctionnalite';
import { afficherDate } from '../date-metier-test/date-metier';
import { euros, eurosAuCentime } from '../livret-a/parametres';
import { CartesGestion } from './cartes-gestion';
import { EtatGestion, GestionService, LigneContrat, ModeGestion, Produit, ProfilGestion, LIBELLE_MODE, PROFILS, nomContrat } from './gestion';

type Etat = 'chargement' | 'choix' | 'affiche' | 'refuse' | 'indisponible';

export { PROFILS } from './gestion';

// CU-544 règle 6 : texte exact du PO (10/12/2026).
export const ANNONCE_REEQUILIBRAGE = 'Le rééquilibrage de votre contrat sera effectué sous quelques jours ouvrés, '
  + 'aux prochaines valeurs liquidatives. Votre répartition actuelle reste affichée jusque-là.';

const pourcent = (valeur: number) => `${String(valeur).replace('.', ',')} %`;

// CU-314 (PER-07) et CU-338 (AV-07) : choisir son mode de gestion (?produit=PER|AV), après « Continuer » sur la page
// Découvrir puis la souscription (PER-04, AV-01). CU-706 : gestion d'un seul contrat (&contrat=<numéro>) ; sans numéro,
// un seul contrat s'ouvre directement, plusieurs : la cliente choisit. Sans contrat, la page mène à la souscription ; le contrat de test
// (dev et qualif) se crée sur la page /test/contrats, jamais ici (aucun élément de test visible). Les conditions du mandat
// (taux tout compris, montant minimum) s'affichent dès que le
// mandat est sélectionné, avant validation ; les refus viennent du backend avec leur message.
@Component({
  selector: 'app-gestion-page',
  imports: [RouterLink, CartesGestion, EtiquetteFondsEuros, BoutonFonctionnalite],
  template: `
    <div class="page gestion">
      <h1>Choisir mon mode de gestion</h1>
      <p class="lead">{{ produit() === 'PER' ? 'Plan d’épargne retraite' : 'Assurance vie' }} : changer de mode ou de profil est gratuit.</p>
      @if (donnees()?.contrat; as c) {
        <p class="contrat" data-test="contrat"><strong>{{ nomContrat({ produit: produit(), numeroContrat: c.numeroContrat, ouvertLe: c.ouvertLe }) }}</strong></p>
      }

      @if (message()) {
        <p class="succes" role="status">{{ message() }}</p>
        @if (annonce()) {
          <p class="annonce" data-test="annonce-reequilibrage">{{ annonce() }}</p>
        }
      }
      @if (erreur()) {
        <p class="erreur" role="alert">{{ erreur() }}</p>
      }

      @switch (etat()) {
        @case ('chargement') {
          <p>Chargement…</p>
        }
        @case ('choix') {
          <section class="carte" data-test="choix-contrat">
            <h2>Quel contrat voulez-vous gérer ?</h2>
            <ul class="contrats">
              @for (c of contrats(); track c.numeroContrat) {
                <li><a class="btn o" routerLink="/gestion" [queryParams]="{ produit: c.produit, contrat: c.numeroContrat }">{{ nomContrat(c) }}</a></li>
              }
            </ul>
          </section>
        }
        @case ('refuse') {
          <p class="erreur" role="alert" data-test="refus">Ce contrat n’est pas accessible.</p>
          <p><a routerLink="/espace" fragment="contrats">Revenir à mes contrats</a></p>
        }
        @case ('indisponible') {
          <p class="erreur" role="alert">Le choix du mode de gestion est momentanément indisponible. Réessayez plus tard.</p>
        }
        @case ('affiche') {
          @if (!donnees()!.profilInvestisseur) {
            <p class="carte" data-test="profil-requis">
              Votre profil client doit être complété ou revalidé avant de choisir votre gestion.
              <a routerLink="/profil">Compléter mon profil</a>
            </p>
          }
          @if (donnees()!.contrat; as contrat) {
            <section class="carte actuelle" data-test="actuelle">
              <h2>Ma gestion actuelle</h2>
              <p>
                <strong>{{ libelleMode(contrat.mode) }}</strong> · profil {{ libelleProfil(contrat.profil) }}, depuis le
                {{ date(contrat.changeLe) }}
              </p>
              <p class="detail">
                Contrat {{ contrat.numeroContrat }} · encours {{ eurosAuCentime(contrat.encours) }}
              </p>
            </section>

            <form class="carte" data-test="choix" (submit)="valider($event)">
              <h2>Mon choix</h2>
              <app-cartes-gestion [(mode)]="mode" [(profil)]="profil" [profilInvestisseur]="donnees()!.profilInvestisseur" [mandat]="donnees()!.mandat">
                @if (mode() === 'LIBRE') {
                  <!-- Lot 5 : en gestion libre, la cliente choisit ses supports (lot 6). -->
                  <p data-test="vers-supports"><a routerLink="/supports" [queryParams]="{ produit: produit() }">Choisir mes supports</a></p>
                }
              </app-cartes-gestion>
              @if (produit() === 'AV' && mode() === 'PILOTEE' && contrat.mode !== 'PILOTEE' && contrat.encoursNonCote > 0) {
                <p class="mandat" data-test="non-cotes">Vos supports non cotés ({{ euros(contrat.encoursNonCote) }}) restent dans votre contrat et ne sont pas gérés par la gestion pilotée.</p>
              }
              <button class="btn p" type="submit" data-test="valider" [disabled]="envoi() || inchange()">Valider mon choix</button>
            </form>

            @if (contrat.mode === 'PILOTEE') {
              <section class="carte" data-test="allocation">
                <h2>Ma répartition en gestion pilotée</h2>
                @if (produit() === 'PER') {
                  <p>
                    @if (contrat.contraintes.horizonAnnees !== null) {
                      À {{ contrat.contraintes.horizonAnnees }} an(s) de votre retraite :
                    }
                    au moins {{ pourcent(contrat.contraintes.partMinFaibleRisquePct) }} d’actifs à faible risque et
                    {{ pourcent(contrat.contraintes.partMinNonCotePct) }} de non coté.
                  </p>
                } @else {
                  <p>Au moins {{ pourcent(contrat.contraintes.partMinNonCotePct) }} de vos nouveaux versements vont sur des supports non cotés.</p>
                }
                @if (contrat.contraintes.grilleAValider) {
                  <p class="detail" data-test="a-valider">Pourcentages d’exemple, à valider par la conformité.</p>
                }
                @if (contrat.allocationIndisponible) {
                  <p class="erreur">{{ contrat.allocationIndisponible }}</p>
                } @else {
                  <!-- PO 28/11 : la répartition telle qu'elle est enregistrée, une ligne par support, sans regrouper,
                       arrondir ni masquer ; la barre illustre la part exacte de la ligne. -->
                  <table data-test="repartition-pilotee">
                    <thead><tr><th>Support</th><th>Catégorie</th><th>Risque</th><th>Part</th></tr></thead>
                    <tbody>
                      @for (l of contrat.allocation; track l.codeIsin) {
                        <tr>
                          <td>{{ l.nom }} @if (l.nonCote) {<span class="badge">non coté</span>}</td>
                          <td>{{ l.categorie }}</td>
                          <td>@if (l.niveauRisque !== null) { {{ l.niveauRisque }}/7 } @else { <app-etiquette-fonds-euros /> }</td>
                          <td class="rp-part">
                            <span class="rp-piste" aria-hidden="true"><span [style.width.%]="l.partPct"></span></span>
                            {{ pourcent(l.partPct) }}
                          </td>
                        </tr>
                      }
                    </tbody>
                  </table>
                  <!-- PER-05 CU-350, AV-03 CU-332 : « Verser » ouvre le versement libre du contrat (PO, 02/12/2026). -->
                  <p class="versement" data-test="versement"><app-bouton-fonctionnalite cle="versement-libre" classe="btn o" [parametres]="{ contrat: contrat.numeroContrat }">Verser</app-bouton-fonctionnalite></p>
                }
              </section>
            }

            <section class="carte">
              <h2>Historique</h2>
              <ul data-test="historique">
                @for (c of contrat.historique; track $index) {
                  <li>{{ date(c.changeLe) }} : {{ libelleMode(c.mode) }} · {{ libelleProfil(c.profil) }} — frais {{ eurosAuCentime(c.frais) }}</li>
                }
              </ul>
              @for (r of contrat.reequilibrages; track $index) {
                <p class="detail" data-test="reequilibrage">
                  Rééquilibrage du {{ date(r.demandeLe) }} : {{ r.arbitrages.length }} arbitrage(s) gratuit(s), {{ eurosAuCentime(r.montantArbitre) }}, exécution sous quelques jours ouvrés.
                </p>
              }
            </section>
          } @else {
            <section class="carte" data-test="sans-contrat">
              <p>Vous n’avez pas encore de contrat {{ produit() === 'PER' ? 'PER' : 'd’assurance vie' }}. Vous choisirez votre mode de gestion pendant la souscription ; vous pourrez ensuite en changer ici.</p>
              <a class="btn p" data-test="souscrire" routerLink="/produit" [queryParams]="{ produit: produit() }">{{ produit() === 'PER' ? 'Souscrire mon PER' : 'Souscrire mon assurance vie' }}</a>
            </section>
          }
        }
      }
    </div>
  `,
  styles: `
    h2 { margin: 0 0 8px; font-size: 18px; }
    .lead, .detail { line-height: 1.6; color: #5d6887; }
    .mandat { padding: 12px; border-radius: 10px; background: #f4f6fa; }
    .mandat p { margin: 0 0 4px; }
    .badge { margin-left: 6px; padding: 2px 8px; border-radius: 999px; background: #fff4e5; color: #8a4b00; font-size: 12px; font-weight: 700; white-space: nowrap; }
    .versement { margin-top: 12px; }
    .contrats { display: grid; gap: 10px; margin: 0; padding: 0; list-style: none; }
    .contrats .btn { white-space: normal; }
    .annonce { margin: -4px 0 12px; line-height: 1.6; color: #5d6887; }
  `,
})
export class GestionPage {
  private readonly service = inject(GestionService);
  private readonly adresse = inject(ActivatedRoute).snapshot.queryParamMap;
  protected readonly produit = signal<Produit>(this.adresse.get('produit') === 'PER' ? 'PER' : 'AV');
  protected readonly contrats = signal<LigneContrat[]>([]);
  protected readonly nomContrat = nomContrat;
  protected readonly etat = signal<Etat>('chargement');
  protected readonly donnees = signal<EtatGestion | null>(null);
  protected readonly mode = signal<ModeGestion>('PILOTEE');
  protected readonly profil = signal<ProfilGestion>('EQUILIBRE');
  protected readonly envoi = signal(false);
  protected readonly message = signal('');
  protected readonly annonce = signal('');
  protected readonly erreur = signal('');
  protected readonly inchange = computed(() => {
    const contrat = this.donnees()?.contrat;
    return !!contrat && contrat.mode === this.mode() && (this.mode() === 'LIBRE' || contrat.profil === this.profil());
  });
  protected readonly euros = euros;
  protected readonly eurosAuCentime = eurosAuCentime;
  protected readonly pourcent = pourcent;
  protected readonly date = afficherDate;

  constructor() {
    const contrat = this.adresse.get('contrat');
    if (contrat) {
      this.ouvrir(this.service.etat(contrat));
      return;
    }
    this.service.contrats().subscribe({
      next: (tous) => {
        const contrats = tous.filter((c) => c.produit === this.produit());
        if (contrats.length > 1) {
          this.contrats.set(contrats);
          this.etat.set('choix');
        } else {
          this.ouvrir(contrats.length ? this.service.etat(contrats[0].numeroContrat) : this.service.sansContrat(this.produit()));
        }
      },
      error: () => this.etat.set('indisponible'),
    });
  }

  private ouvrir(lecture: Observable<EtatGestion>): void {
    lecture.subscribe({
      next: (donnees) => {
        this.afficher(donnees);
        this.etat.set('affiche');
      },
      error: (refus: HttpErrorResponse) => this.etat.set(refus.status === 404 ? 'refuse' : 'indisponible'),
    });
  }

  protected libelleMode(mode: ModeGestion): string {
    return LIBELLE_MODE[mode];
  }

  protected libelleProfil(profil: ProfilGestion): string {
    return PROFILS[profil];
  }

  protected valider(event: Event): void {
    event.preventDefault();
    const contrat = this.donnees()!.contrat!;
    const avant = contrat.mode;
    const vers = this.mode();
    let texte = `Votre choix est enregistré, sans frais, sur le contrat n° ${contrat.numeroContrat}.`;
    if (avant === 'MANDAT' && vers !== 'MANDAT') {
      texte = 'Votre sortie du mandat est enregistrée, sans préavis ni frais.';
    }
    // CU-544 règle 6 : passage en pilotée ou changement de profil en pilotée → rééquilibrage annoncé, pas immédiat.
    const reequilibre = vers === 'PILOTEE' && (avant !== 'PILOTEE' || this.profil() !== contrat.profil);
    // CU-460 : en gestion libre, le profil (champ masqué) n'est pas envoyé.
    this.envoyer(this.service.choisir(contrat.numeroContrat, vers, vers === 'LIBRE' ? null : this.profil()), texte,
      reequilibre ? ANNONCE_REEQUILIBRAGE : '');
  }

  private envoyer(appel: Observable<EtatGestion>, texte: string, annonce = ''): void {
    this.debut();
    appel.subscribe({
      next: (donnees) => {
        this.afficher(donnees);
        this.envoi.set(false);
        this.message.set(texte);
        this.annonce.set(annonce);
      },
      error: (refus: HttpErrorResponse) => this.echec(refus, 'Votre choix n’a pas pu être enregistré. Réessayez.'),
    });
  }

  private debut(): void {
    this.envoi.set(true);
    this.erreur.set('');
    this.message.set('');
    this.annonce.set('');
  }

  private echec(refus: HttpErrorResponse, parDefaut: string): void {
    this.envoi.set(false);
    this.erreur.set(refus.error?.message ?? parDefaut);
  }

  private afficher(donnees: EtatGestion): void {
    this.donnees.set(donnees);
    this.produit.set(donnees.produit);
    if (donnees.contrat) {
      this.mode.set(donnees.contrat.mode);
      this.profil.set(donnees.contrat.profil);
    }
  }
}
