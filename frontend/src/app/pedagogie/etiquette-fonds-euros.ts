import { Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { catchError, of } from 'rxjs';
import { ParametresPublics, SupportsService } from '../supports/supports';

// PO (30/11/2026) : le fonds en euros n'a pas de niveau sur l'échelle de risque de 1 à 7. À la place, une étiquette, avec
// la mention complète en info-bulle. Les deux textes sont des paramètres (mentions.etiquette-fonds-euros et
// mentions.capital-garanti-fonds-euros) : vides ou illisibles, rien ne s'affiche.
@Component({
  selector: 'app-etiquette-fonds-euros',
  template: `
    @if (mentions(); as m) {
      @if (m['capital-garanti-fonds-euros'] && m['etiquette-fonds-euros']) {
        <span class="etiquette" data-test="etiquette-fonds-euros" [title]="m['capital-garanti-fonds-euros']">{{ m['etiquette-fonds-euros'] }}</span>
      }
    }
  `,
  styles: `
    .etiquette { display: inline-block; padding: 2px 8px; border-radius: 999px; background: #e8f5ee; color: #0b5d3b; font-size: 13px; font-weight: 700; }
  `,
})
export class EtiquetteFondsEuros {
  private readonly parametres = toSignal(
    inject(SupportsService).parametresPublics().pipe(catchError(() => of(null as ParametresPublics | null))),
    { initialValue: null },
  );
  protected readonly mentions = computed(() => this.parametres()?.mentions ?? null);
}
