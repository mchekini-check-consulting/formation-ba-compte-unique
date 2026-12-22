import { Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { montant } from '../suivi/suivi';
import { EstimationFiscale, INVITATION } from './fiscalite';

// PER-08 (CU-315) : bloc « Estimation fiscale » des récapitulatifs du versement libre PER et du versement initial de
// souscription, puis de leur confirmation : part déductible, part non déductible et économie d'impôt estimée, libellées
// « estimation », avec le message du cas (70 ans, plafond non saisi ou de l'année précédente) et le texte d'information.
@Component({
  selector: 'app-estimation-fiscale',
  imports: [RouterLink],
  template: `
    @if (estimation(); as e) {
      <section class="estimation" data-test="estimation-fiscale" aria-labelledby="titre-estimation">
        <h3 id="titre-estimation">Estimation fiscale</h3>
        <dl>
          <dt>Part déductible (estimation)</dt><dd data-test="part-deductible">{{ euros(e.partDeductible) }}</dd>
          <dt>Part non déductible</dt><dd data-test="part-non-deductible">{{ euros(e.partNonDeductible) }}</dd>
          <dt>Économie d'impôt estimée (estimation)</dt>
          <dd data-test="economie">{{ euros(e.economieEstimee) }}@if (e.tmi !== null) {{{ ' ' }}<span class="taux">(TMI {{ e.tmi }} %)</span>}</dd>
          <dt>Année de rattachement</dt><dd data-test="annee">{{ e.annee }}</dd>
        </dl>
        @if (e.message) {
          <p class="info" role="status" data-test="message-fiscal">{{ e.message }}
            @if (invitation()) {{{ ' ' }}<a routerLink="/situation-fiscale" data-test="saisir-plafond">Mettre à jour ma situation fiscale</a>}
          </p>
        }
        <p class="information" data-test="information-fiscale">{{ e.information }}</p>
      </section>
    }
  `,
  styles: `
    .estimation { display: grid; gap: 8px; border: 1px solid #eef1f5; border-radius: 10px; padding: 12px 16px; }
    h3 { margin: 0; font-size: 16px; }
    dl { display: grid; grid-template-columns: max-content 1fr; gap: 6px 16px; margin: 0; }
    dt { font-weight: 700; }
    dd { margin: 0; white-space: nowrap; }
    .taux { color: #475467; }
    .info { padding: 10px 14px; border-radius: 10px; background: #eef6ff; margin: 0; }
    .information { font-size: 13px; color: #475467; margin: 0; }
    @media (max-width: 600px) {
      .estimation { grid-template-columns: minmax(0, 1fr); }
      dl { grid-template-columns: minmax(0, 1fr); gap: 2px; }
      dd { margin-bottom: 8px; white-space: normal; }
      .taux { white-space: nowrap; }
    }
  `,
})
export class EstimationFiscaleBloc {
  readonly estimation = input<EstimationFiscale | null | undefined>(null);
  protected readonly invitation = computed(() => {
    const motif = this.estimation()?.motif;
    return !!motif && INVITATION.includes(motif);
  });
  protected readonly euros = montant;
}
