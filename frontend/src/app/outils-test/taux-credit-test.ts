import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, Injectable, OnInit, inject, signal } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';
import { STYLE_TEST, enTaux, messageRefus } from './recette';

// CU-355 : taux du crédit de test (taux nominal et assurance emprunteur), section de /test/parametres. Le simulateur
// de crédit utilise les taux en vigueur. Absent en preprod et prod (le backend répond 404).

export interface TauxCredit {
  tauxNominalPct: number;
  tauxAssurancePct: number;
}

export interface EtatTauxCredit {
  enVigueur: TauxCredit;
  produit: TauxCredit;
  tauxDeTest: boolean;
  modifiable: boolean;
}

const INVALIDE = 'Saisissez deux taux entre 0 et 100 %, à deux décimales au plus, par exemple 5,5 et 0,3.';

/** Taux saisi (virgule ou point) de 0 à 100, deux décimales au plus ; null sinon. */
export function tauxSaisi(saisie: string): number | null {
  const texte = saisie.replace(/\s/g, '').replace(',', '.');
  if (!/^\d{1,3}(\.\d{1,2})?$/.test(texte)) {
    return null;
  }
  const taux = Number(texte);
  return taux <= 100 ? taux : null;
}

@Injectable({ providedIn: 'root' })
export class TauxCreditService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/test/taux-credit`;

  lire(): Observable<EtatTauxCredit> {
    return this.http.get<EtatTauxCredit>(this.url);
  }

  fixer(taux: TauxCredit): Observable<EtatTauxCredit> {
    return this.http.put<EtatTauxCredit>(this.url, taux);
  }

  revenirAuxTauxDuProduit(): Observable<EtatTauxCredit> {
    return this.http.post<EtatTauxCredit>(`${this.url}/taux-du-produit`, {});
  }
}

@Component({
  selector: 'app-taux-credit-test',
  template: `
    <section data-test="taux-credit">
      <h2>Crédit à la consommation : taux du crédit (CU-355)</h2>
      @if (erreur()) {
        <p class="erreur" role="alert" data-test="erreur-taux-credit">{{ erreur() }}</p>
      }
      @if (succes()) {
        <p class="succes" role="status" data-test="succes-taux-credit">{{ succes() }}</p>
      }
      @if (etat(); as e) {
        <p data-test="taux-credit-en-vigueur">
          En vigueur : taux nominal <strong>{{ enTaux(e.enVigueur.tauxNominalPct) }}</strong>, assurance emprunteur
          <strong>{{ enTaux(e.enVigueur.tauxAssurancePct) }}</strong> par an, {{ e.tauxDeTest ? 'taux de test' : 'taux du produit' }}.
        </p>
        <p class="aide">
          Taux du produit : {{ enTaux(e.produit.tauxNominalPct) }} et {{ enTaux(e.produit.tauxAssurancePct) }} (valeurs provisoires).
          Le simulateur de crédit utilise les taux en vigueur.
        </p>
        <form class="ligne" (submit)="$event.preventDefault(); fixer(nominal.value, assurance.value)">
          <label>Taux nominal (%) <input #nominal class="court" inputmode="decimal" data-test="taux-nominal" /></label>
          <label>Assurance (%) <input #assurance class="court" inputmode="decimal" data-test="taux-assurance" /></label>
          <button type="submit" class="secondaire" [disabled]="envoi()" data-test="fixer-taux-credit">Appliquer</button>
          @if (e.tauxDeTest) {
            <button type="button" [disabled]="envoi()" data-test="taux-du-produit" (click)="revenir()">Revenir aux taux du produit</button>
          }
        </form>
      }
    </section>
  `,
  styles: STYLE_TEST,
})
export class TauxCreditTest implements OnInit {
  private readonly service = inject(TauxCreditService);
  protected readonly enTaux = enTaux;
  protected readonly etat = signal<EtatTauxCredit | null>(null);
  protected readonly erreur = signal('');
  protected readonly succes = signal('');
  protected readonly envoi = signal(false);

  ngOnInit(): void {
    this.service.lire().subscribe({
      next: (e) => this.etat.set(e),
      error: (refus: HttpErrorResponse) => this.erreur.set(messageRefus(refus)),
    });
  }

  protected fixer(nominal: string, assurance: string): void {
    const tauxNominalPct = tauxSaisi(nominal);
    const tauxAssurancePct = tauxSaisi(assurance);
    if (tauxNominalPct === null || tauxAssurancePct === null) {
      this.succes.set('');
      this.erreur.set(INVALIDE);
      return;
    }
    this.appeler(this.service.fixer({ tauxNominalPct, tauxAssurancePct }),
      `Taux du crédit de test : ${enTaux(tauxNominalPct)} et assurance ${enTaux(tauxAssurancePct)}. Le changement est noté dans le journal.`);
  }

  protected revenir(): void {
    this.appeler(this.service.revenirAuxTauxDuProduit(), 'Taux du produit rétablis.');
  }

  private appeler(appel: Observable<EtatTauxCredit>, texte: string): void {
    this.envoi.set(true);
    this.erreur.set('');
    this.succes.set('');
    appel.subscribe({
      next: (e) => {
        this.envoi.set(false);
        this.etat.set(e);
        this.succes.set(texte);
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.erreur.set(messageRefus(refus));
      },
    });
  }
}
