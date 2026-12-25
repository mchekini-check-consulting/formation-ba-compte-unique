import { DOCUMENT, NgTemplateOutlet } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { ouvertLe } from '../gestion/gestion';
import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { jourMois, montant } from '../suivi/suivi';
import { Anneau, Segment } from './anneau';
import {
  Categorie,
  DECOUVERTES,
  LIBELLES,
  MESSAGE_INDISPONIBLE,
  PatrimoineService,
  ProduitPatrimoine,
  TITRES,
  TOTAL_INDISPONIBLE,
  VuePatrimoine,
  ancre,
  libelleLien,
  lienDetail,
} from './patrimoine';

type Etat = { lu: false } | { lu: true; vue: VuePatrimoine } | { lu: true; erreur: string };

/** Couleurs de la répartition (thème marine de l'espace). */
export const COULEURS: Record<Categorie, string> = {
  COMPTE_COURANT: '#f2a93b',
  EPARGNE: '#0b2545',
  PLACEMENTS: '#00b894',
  CREDITS: '#8a97ad',
};

// CU-356, CU-358, CU-359, CU-364 : « Mon patrimoine », page de l'espace. Tout est calculé par le backend aux valeurs du
// moment (mêmes montants que la page de chaque produit) ; l'écran ne fait que mettre en forme. Une rubrique
// indisponible affiche « Montant momentanément indisponible » et les totaux « Total momentanément indisponible ».
@Component({
  selector: 'app-patrimoine-page',
  imports: [Anneau, NgTemplateOutlet, RouterLink],
  template: `
    <div class="page patrimoine-page">
      <div class="eyebrow">Mes comptes et contrats</div>
      <h1>Mon patrimoine</h1>
      <p class="lead">Vos comptes, votre épargne, vos placements et vos crédits à la banque, aux valeurs du moment.</p>

      @let e = etat();
      @if (!e.lu) {
        <p role="status">Chargement…</p>
      } @else if ('erreur' in e) {
        <p class="erreur" role="alert" data-test="erreur">{{ e.erreur }}</p>
      } @else {
        <section class="carte totaux" aria-labelledby="titre-totaux" data-test="totaux">
          <h2 id="titre-totaux">Patrimoine net</h2>
          @if (e.vue.totaux; as t) {
            <p class="net" data-test="net">{{ montant(t.net) }}</p>
            <dl>
              <div><dt>Avoirs</dt><dd data-test="avoirs">{{ montant(t.avoirs) }}</dd></div>
              <div><dt>Dettes</dt><dd data-test="dettes">{{ montant(t.dettes) }}</dd></div>
            </dl>
          } @else {
            <p class="indisponible" data-test="total-indisponible">{{ totalIndisponible }}</p>
          }
        </section>

        <div class="rubriques">
          @for (r of e.vue.rubriques; track r.categorie) {
            <section class="carte rubrique" [attr.aria-labelledby]="'titre-' + r.categorie" [attr.data-test]="'rubrique-' + r.categorie">
              <h2 [id]="'titre-' + r.categorie">{{ titres[r.categorie] }}</h2>
              @if (!r.disponible) {
                <p class="indisponible" data-test="indisponible">{{ indisponible }}</p>
              } @else if (!r.produits.length) {
                <p data-test="aucun-produit">Aucun produit</p>
                @for (d of decouvertes[r.categorie]; track d.libelle) {
                  <a class="decouvrir" [routerLink]="d.lien" [queryParams]="d.queryParams">{{ d.libelle }}</a>
                }
              } @else {
                <ul>
                  @for (p of r.produits; track p.type + p.id) {
                    <li [id]="ancre(p)" data-test="produit">
                      @if (lien(p); as l) {
                        <a class="produit" [routerLink]="l.lien" [queryParams]="l.queryParams" [attr.aria-label]="libelleLien(p)">
                          <ng-container *ngTemplateOutlet="ligne; context: { $implicit: p }" />
                        </a>
                      } @else {
                        <div class="produit"><ng-container *ngTemplateOutlet="ligne; context: { $implicit: p }" /></div>
                      }
                    </li>
                  }
                </ul>
              }
            </section>
          }
        </div>

        @if (e.vue.totaux && e.vue.repartition.length) {
          <section class="carte repartition" aria-labelledby="titre-repartition" data-test="repartition">
            <h2 id="titre-repartition">Répartition de mes avoirs</h2>
            <div class="graphique">
              <app-anneau [segments]="segments(e.vue)" />
              <table>
                <caption class="visuellement-cache">Répartition de mes avoirs par catégorie, crédits exclus</caption>
                <thead><tr><th scope="col">Catégorie</th><th scope="col">Montant</th><th scope="col">Part</th></tr></thead>
                <tbody>
                  @for (part of e.vue.repartition; track part.categorie) {
                    <tr>
                      <th scope="row"><i [style.background]="couleurs[part.categorie]" aria-hidden="true"></i>{{ titres[part.categorie] }}</th>
                      <td>{{ montant(part.montant) }}</td>
                      <td data-test="pourcentage">{{ part.pourcentage }} %</td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          </section>
        }
      }

      <ng-template #ligne let-p>
        <span class="nom">
          <b>{{ libelle(p) }}</b>
          <span class="ref">{{ p.reference }}@if (p.ouvertLe) {<span data-test="ouverture">, {{ ouvertLe(p.type, p.ouvertLe) }}</span>}</span>
        </span>
        <span class="valeur">
          <b data-test="montant">{{ montant(p.montant) }}</b>
          @if (p.dateValeur) {
            <span class="muted" data-test="date-valeur">valeur au {{ jourMois(p.dateValeur, false) }}</span>
          }
        </span>
        @if (p.enCoursInvestissement) {
          <span class="detail" data-test="en-cours">+ {{ montant(p.enCoursInvestissement) }} en cours d’investissement</span>
        }
        @if (p.type === 'CREDIT') {
          <span class="detail" data-test="credit">
            @if (p.statut === 'EN_ATTENTE_DES_FONDS') {
              En attente de versement des fonds · montant emprunté
            } @else {
              Capital restant dû
              @if (p.mensualite != null) { · mensualité {{ montant(p.mensualite) }} }
              @if (p.prochaineEcheance) { · prochaine échéance le {{ jourMois(p.prochaineEcheance) }} }
            }
          </span>
          @if (p.finRetractation) {
            <span class="detail" data-test="retractation">Délai de rétractation jusqu’au {{ jourMois(p.finRetractation) }}</span>
          }
        }
      </ng-template>
    </div>
  `,
  styles: `
    .totaux .net { font-size: 34px; font-weight: 800; color: var(--navy); margin: 0 0 8px; font-variant-numeric: tabular-nums; }
    .totaux dl { display: flex; flex-wrap: wrap; gap: 8px 32px; margin: 0; }
    .totaux dt { color: var(--muted); font-size: 14px; }
    .totaux dd { margin: 0; font-weight: 700; font-variant-numeric: tabular-nums; }
    .totaux, .repartition { margin-bottom: 16px; }
    h2 { font-size: 18px; margin: 0 0 8px; }
    .rubriques { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 420px), 1fr)); gap: 16px; margin-bottom: 16px; }
    .rubrique ul { list-style: none; margin: 0; padding: 0; }
    .rubrique li + li { border-top: 1px solid var(--line); }
    .produit { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 2px 16px; padding: 10px 0; text-decoration: none; color: var(--ink); }
    a.produit:hover .nom b, a.produit:focus-visible .nom b { text-decoration: underline; }
    .nom, .valeur { display: flex; flex-direction: column; min-width: 0; }
    .valeur { align-items: flex-end; text-align: right; font-variant-numeric: tabular-nums; }
    .ref { color: var(--muted); font-size: 14px; overflow-wrap: anywhere; }
    .detail { flex-basis: 100%; font-size: 14px; color: var(--muted); }
    .muted { color: var(--muted); font-size: 14px; }
    .indisponible { color: var(--muted); font-weight: 700; }
    .decouvrir { display: inline-block; margin-right: 16px; }
    .graphique { display: flex; flex-wrap: wrap; align-items: center; gap: 24px; }
    .graphique table { flex: 1; min-width: min(100%, 260px); }
    .graphique i { display: inline-block; width: 10px; height: 10px; border-radius: 2px; margin-right: 8px; }
    .visuellement-cache { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap; }
    @media (max-width: 600px) { .totaux .net { font-size: 28px; } }
  `,
})
export class PatrimoinePage {
  private readonly document = inject(DOCUMENT);
  private readonly fragment = inject(ActivatedRoute).snapshot.fragment;
  protected readonly etat = signal<Etat>({ lu: false });
  protected readonly titres = TITRES;
  protected libelle(p: ProduitPatrimoine): string {
    return LIBELLES[p.type];
  }
  protected readonly decouvertes = DECOUVERTES;
  protected readonly couleurs = COULEURS;
  protected readonly indisponible = MESSAGE_INDISPONIBLE;
  protected readonly totalIndisponible = TOTAL_INDISPONIBLE;
  protected readonly montant = montant;
  protected readonly jourMois = jourMois;
  protected readonly ouvertLe = ouvertLe;
  protected readonly ancre = ancre;
  protected readonly lien = lienDetail;
  protected readonly libelleLien = libelleLien;

  constructor() {
    inject(PatrimoineService)
      .lire()
      .subscribe({
        next: (vue) => {
          this.etat.set({ lu: true, vue });
          // CU-359 règle 2 : retour d'une page de produit, à la même position (le produit est affiché après la lecture).
          setTimeout(() => this.revenirAuProduit());
        },
        // 401 : retour à la connexion par l'intercepteur sessionFermee (CU-169).
        error: (refus: HttpErrorResponse) =>
          this.etat.set({
            lu: true,
            erreur: refus.status === 404 ? 'Mon patrimoine sera bientôt disponible.' : 'Mon patrimoine est momentanément indisponible. Réessayez plus tard.',
          }),
      });
  }

  protected segments(vue: VuePatrimoine): Segment[] {
    return vue.repartition.map((p) => ({ libelle: TITRES[p.categorie], pourcentage: p.pourcentage, couleur: COULEURS[p.categorie] }));
  }

  private revenirAuProduit(): void {
    const produit = this.fragment ? this.document.getElementById(this.fragment) : null;
    produit?.scrollIntoView?.({ block: 'center' });
    produit?.querySelector<HTMLElement>('a')?.focus({ preventScroll: true });
  }
}

