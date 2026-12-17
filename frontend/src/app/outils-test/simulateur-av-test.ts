import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, Injectable, OnInit, inject, signal } from '@angular/core';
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
}

interface Section {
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
      { cle: 'fraisMaxPct', libelle: 'Frais maximum (%)' },
    ],
  },
];

@Injectable({ providedIn: 'root' })
export class SimulateurAvTestService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/test/simulateur-av`;

  versions(): Observable<VersionsSimulateurAv> {
    return this.http.get<VersionsSimulateurAv>(this.url);
  }

  ajouter(section: CleSection, version: Version): Observable<Version> {
    return this.http.post<Version>(`${this.url}/${section}`, version);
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
      @for (s of sections; track s.cle) {
        <section [attr.data-test]="'parametres-' + s.cle">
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
                    @for (c of s.champs; track c.cle) { <td>{{ texte(ligne[c.cle]) }}</td> }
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
              <label>{{ c.libelle }} <input class="court" inputmode="decimal" [name]="c.cle" [value]="texte(lignes(v, s.cle)[0]?.[c.cle])" /></label>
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
  protected readonly sections = SECTIONS;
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

  protected texte(valeur: string | number | boolean | undefined): string {
    return valeur === undefined || valeur === null ? '' : String(valeur).replace('.', ',');
  }

  /** Nouvelle version : date et valeurs saisies ; une valeur invalide est envoyée vide, le serveur explique le refus. */
  protected ajouter(event: Event, section: Section): void {
    event.preventDefault();
    const formulaire = new FormData(event.target as HTMLFormElement);
    const version: Version = { debutValidite: String(formulaire.get('debutValidite') ?? '') };
    for (const c of section.champs) {
      const nombre = nombreSaisi(String(formulaire.get(c.cle) ?? ''));
      if (nombre !== null) {
        version[c.cle] = nombre;
      }
    }
    if (section.cle === 'hypotheses') {
      version['valideConformite'] = formulaire.get('valideConformite') !== null;
    }
    this.envoi.set(true);
    this.erreur.set('');
    this.succes.set('');
    this.service.ajouter(section.cle, version).subscribe({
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
    this.service.versions().subscribe({
      next: (v) => this.versions.set(v),
      error: (refus: HttpErrorResponse) => this.erreur.set(messageRefus(refus)),
    });
  }
}
