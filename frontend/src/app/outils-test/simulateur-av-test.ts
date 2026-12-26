import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, Injectable, OnInit, inject, input, signal } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';
import { STYLE_TEST, enJour, messageRefus, nombreSaisi } from './recette';

// CU-548 / CU-549 : paramètres datés du simulateur d'assurance vie, section de /test/parametres (local, dev, qualif ;
// le backend répond 404 en preprod et prod). Une version n'est jamais modifiée : on ajoute une ligne datée ; la version
// en vigueur est la plus récente dont la date de début est passée (date métier).

type Version = Record<string, string | number | boolean>;
type CleSection = 'fiscalite' | 'hypotheses';

export interface VersionsSimulateurAv {
  fiscalite: Version[];
  simulateur: Version[];
}

interface Champ {
  cle: string;
  libelle: string;
  /** Liste « clé=valeur;… » envoyée telle quelle (paramètres du PER). */
  texte?: boolean;
}

export interface Section {
  cle: CleSection;
  titre: string;
  aide: string;
  champs: Champ[];
}

export const SECTIONS: Section[] = [
  {
    cle: 'fiscalite',
    titre: 'Assurance vie : fiscalité d’un rachat (CU-549)',
    aide: 'Impôt et prélèvements sociaux à la sortie, lus par le simulateur (et plus tard par AV-11). Taux en %, montants en euros.',
    champs: [
      { cle: 'tauxForfaitairePct', libelle: 'Taux forfaitaire (%)' },
      { cle: 'tauxReduitPct', libelle: 'Taux réduit après l’ancienneté (%)' },
      { cle: 'abattementSeul', libelle: 'Abattement, personne seule (€)' },
      { cle: 'abattementCouple', libelle: 'Abattement, couple (€)' },
      { cle: 'seuilVersements', libelle: 'Seuil de versements (€)' },
      { cle: 'tauxPrelevementsSociauxPct', libelle: 'Prélèvements sociaux (%)' },
      { cle: 'ancienneteAns', libelle: 'Ancienneté (ans)' },
    ],
  },
  {
    cle: 'hypotheses',
    titre: 'Simulateur d’assurance vie : hypothèses et limites (CU-548)',
    aide: 'Rendements des unités de compte bruts de frais, provisoires tant que la conformité ne les a pas validés. Les frais du '
      + 'fonds en euros par défaut ne servent que si ceux de l’assurance vie sont vides dans les taux de frais des produits.',
    champs: [
      { cle: 'rendementUcPrudentPct', libelle: 'Rendement UC, prudent (%)' },
      { cle: 'rendementUcEquilibrePct', libelle: 'Rendement UC, équilibré (%)' },
      { cle: 'rendementUcDynamiquePct', libelle: 'Rendement UC, dynamique (%)' },
      { cle: 'rendementUcLibrePct', libelle: 'Rendement UC, gestion libre (%)' },
      { cle: 'fraisFondsEurosDefautPct', libelle: 'Frais du fonds en euros par défaut (%)' },
      { cle: 'versementInitialMin', libelle: 'Versement initial minimum (€)' },
      { cle: 'versementMax', libelle: 'Versement maximum (€)' },
      { cle: 'dureeMinAns', libelle: 'Durée minimum (ans)' },
      { cle: 'dureeMaxAns', libelle: 'Durée maximum (ans)' },
      { cle: 'rendementMaxPct', libelle: 'Rendement maximum (%)' },
      { cle: 'fraisMaxPct', libelle: 'Frais de gestion maximum (%)' },
      { cle: 'fraisVersementMaxPct', libelle: 'Frais sur versement maximum (%)' },
    ],
  },
];

// CU-555 : la même section sert aux paramètres du simulateur PER (/test/simulateur-per, SECTIONS_PER).
export const SECTIONS_PER: Section[] = [
  {
    cle: 'fiscalite',
    titre: 'PER : fiscalité (CU-555 à CU-557)',
    aide: 'Plafond de déduction, report des plafonds non utilisés et sortie. Listes écrites « clé=valeur;clé=valeur » (point décimal) : '
      + 'une valeur vaut à partir de sa clé (année ou âge). Exemple de PASS : 2025=47100;2026=48060.',
    champs: [
      { cle: 'passParAnnee', libelle: 'PASS par année (€)', texte: true },
      { cle: 'reportParAnneePlafond', libelle: 'Durée de report par année de plafond (ans)', texte: true },
      { cle: 'tauxPlafondPct', libelle: 'Taux du plafond (%)' },
      { cle: 'passMax', libelle: 'Revenus retenus au plus (nombre de PASS)' },
      { cle: 'ageLimiteDeduction', libelle: 'Âge limite de déduction (ans)' },
      { cle: 'tauxForfaitairePct', libelle: 'Taux forfaitaire sur les gains (%)' },
      { cle: 'tauxPrelevementsSociauxPct', libelle: 'Prélèvements sociaux (%)' },
      { cle: 'abattementRentePct', libelle: 'Abattement sur la rente (%)' },
      { cle: 'fractionRenteParAge', libelle: 'Fraction imposable de la rente par âge (%)', texte: true },
    ],
  },
  {
    cle: 'hypotheses',
    titre: 'Simulateur PER : hypothèses et limites (CU-555 à CU-557)',
    aide: 'Rendements des unités de compte bruts de frais et taux de conversion en rente, provisoires tant que la conformité ne les a pas '
      + 'validés. Les frais viennent des taux de frais du PER, la sécurisation de la grille de la gestion pilotée du PER.',
    champs: [
      { cle: 'rendementUcPrudentPct', libelle: 'Rendement UC, prudent (%)' },
      { cle: 'rendementUcEquilibrePct', libelle: 'Rendement UC, équilibré (%)' },
      { cle: 'rendementUcDynamiquePct', libelle: 'Rendement UC, dynamique (%)' },
      { cle: 'rendementUcLibrePct', libelle: 'Rendement UC, gestion libre (%)' },
      { cle: 'tauxConversionParAge', libelle: 'Taux de conversion en rente par âge (%)', texte: true },
      { cle: 'ageActuelMin', libelle: 'Âge actuel minimum' },
      { cle: 'ageActuelMax', libelle: 'Âge actuel maximum' },
      { cle: 'ageDepartMin', libelle: 'Âge de départ minimum' },
      { cle: 'ageDepartMax', libelle: 'Âge de départ maximum' },
      { cle: 'ageDepartDefaut', libelle: 'Âge de départ par défaut' },
      { cle: 'versementMax', libelle: 'Versement maximum (€)' },
      { cle: 'rendementMaxPct', libelle: 'Rendement maximum (%)' },
      { cle: 'fraisMaxPct', libelle: 'Frais de gestion maximum (%)' },
      { cle: 'fraisVersementMaxPct', libelle: 'Frais sur versement maximum (%)' },
    ],
  },
];

@Injectable({ providedIn: 'root' })
export class SimulateurAvTestService {
  private readonly http = inject(HttpClient);
  private readonly base = `${apiBase('backend')}/test`;

  /** chemin : « simulateur-av » ou « simulateur-per ». */
  versions(chemin = 'simulateur-av'): Observable<VersionsSimulateurAv> {
    return this.http.get<VersionsSimulateurAv>(`${this.base}/${chemin}`);
  }

  ajouter(section: CleSection, version: Version, chemin = 'simulateur-av'): Observable<Version> {
    return this.http.post<Version>(`${this.base}/${chemin}/${section}`, version);
  }
}

@Component({
  selector: 'app-simulateur-av-test',
  template: `
    @if (erreur()) {
      <p class="erreur" role="alert" data-test="erreur-simulateur-av">{{ erreur() }}</p>
    }
    @if (succes()) {
      <p class="succes" role="status" data-test="succes-simulateur-av">{{ succes() }}</p>
    }
    @if (versions(); as v) {
      @for (s of sections(); track s.cle) {
        <section [attr.data-test]="(chemin() === 'simulateur-av' ? 'parametres-' : 'parametres-per-') + s.cle">
          <h2>{{ s.titre }}</h2>
          <p class="aide">{{ s.aide }}</p>
          <div class="tableau">
            <table>
              <thead>
                <tr><th scope="col">Début de validité</th>
                  @for (c of s.champs; track c.cle) { <th scope="col">{{ c.libelle }}</th> }
                  @if (s.cle === 'hypotheses') { <th scope="col">Statut</th> }
                </tr>
              </thead>
              <tbody>
                @for (ligne of lignes(v, s.cle); track ligne['debutValidite']) {
                  <tr>
                    <td>{{ enJour('' + ligne['debutValidite']) }}</td>
                    @for (c of s.champs; track c.cle) { <td>{{ texte(ligne[c.cle], c) }}</td> }
                    @if (s.cle === 'hypotheses') {
                      <td [attr.data-test]="'statut-' + ligne['debutValidite']">{{ ligne['valideConformite'] ? 'Validée par la conformité' : 'Provisoire – à valider par la conformité' }}</td>
                    }
                  </tr>
                }
              </tbody>
            </table>
          </div>
          <form class="ajout" (submit)="ajouter($event, s)" [attr.data-test]="'ajout-' + s.cle">
            <label>Début de validité <input type="date" name="debutValidite" required /></label>
            @for (c of s.champs; track c.cle) {
              <label>{{ c.libelle }} <input [class.court]="!c.texte" [attr.inputmode]="c.texte ? null : 'decimal'" [attr.size]="c.texte ? 40 : null" [name]="c.cle" [value]="texte(lignes(v, s.cle)[0]?.[c.cle], c)" /></label>
            }
            @if (s.cle === 'hypotheses') {
              <label class="case"><input type="checkbox" name="valideConformite" /> Validée par la conformité</label>
            }
            <button type="submit" class="secondaire" [disabled]="envoi()">Ajouter cette version</button>
          </form>
        </section>
      }
    }
  `,
  styles: STYLE_TEST + `
    .ajout { display: flex; flex-wrap: wrap; gap: 8px 12px; align-items: end; margin-top: 10px; }
    .ajout label { display: grid; gap: 2px; font-size: 13px; }
    .ajout .case { display: flex; gap: 6px; align-items: center; }
  `,
})
export class SimulateurAvTest implements OnInit {
  private readonly service = inject(SimulateurAvTestService);
  /** Paramètres affichés : simulateur d'assurance vie (par défaut) ou PER. */
  readonly chemin = input('simulateur-av');
  readonly sections = input<Section[]>(SECTIONS);
  protected readonly enJour = enJour;
  protected readonly versions = signal<VersionsSimulateurAv | null>(null);
  protected readonly erreur = signal('');
  protected readonly succes = signal('');
  protected readonly envoi = signal(false);

  ngOnInit(): void {
    this.charger();
  }

  protected lignes(v: VersionsSimulateurAv, section: CleSection): Version[] {
    return section === 'fiscalite' ? v.fiscalite : v.simulateur;
  }

  /** Nombre affiché « 12,8 » ; une liste « clé=valeur;… » est affichée et renvoyée telle quelle. */
  protected texte(valeur: string | number | boolean | undefined, champ?: Champ): string {
    return valeur === undefined || valeur === null ? '' : champ?.texte ? String(valeur) : String(valeur).replace('.', ',');
  }

  /** Nouvelle version : date et valeurs saisies ; une valeur invalide est envoyée vide, le serveur explique le refus. */
  protected ajouter(event: Event, section: Section): void {
    event.preventDefault();
    const formulaire = new FormData(event.target as HTMLFormElement);
    const version: Version = { debutValidite: String(formulaire.get('debutValidite') ?? '') };
    for (const c of section.champs) {
      const saisie = String(formulaire.get(c.cle) ?? '').trim();
      const nombre = c.texte ? null : nombreSaisi(saisie);
      if (c.texte && saisie) {
        version[c.cle] = saisie;
      } else if (nombre !== null) {
        version[c.cle] = nombre;
      }
    }
    if (section.cle === 'hypotheses') {
      version['valideConformite'] = formulaire.get('valideConformite') !== null;
    }
    this.envoi.set(true);
    this.erreur.set('');
    this.succes.set('');
    this.service.ajouter(section.cle, version, this.chemin()).subscribe({
      next: () => {
        this.envoi.set(false);
        this.succes.set(`Version du ${enJour(String(version['debutValidite']))} ajoutée ; les versions précédentes sont conservées.`);
        this.charger();
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.erreur.set(messageRefus(refus));
      },
    });
  }

  private charger(): void {
    this.service.versions(this.chemin()).subscribe({
      next: (v) => this.versions.set(v),
      error: (refus: HttpErrorResponse) => this.erreur.set(messageRefus(refus)),
    });
  }
}
