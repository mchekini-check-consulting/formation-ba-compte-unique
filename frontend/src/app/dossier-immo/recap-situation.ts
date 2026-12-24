import { Component, computed, input } from '@angular/core';
import { dateLongue, eurosAuCentime, pourcentage } from '../livret-a/parametres';
import { STYLE_SIMULATEUR } from '../simulateurs/style-simulateur';
import { libelle } from './dossier-immo';
import { CreditDeclare, LIBELLE_COMPTE, Situation, TYPES_CREDIT, TYPES_EPARGNE } from './situation';

// CU-602, récapitulatif : revenus comptés, crédits, épargne, foyer et taux d'effort. Tous les calculs viennent du serveur.
@Component({
  selector: 'app-recap-situation',
  template: `
    @let c = situation().calcul;
    <h3>Mes revenus par mois, avant impôt</h3>
    <dl data-test="recap-revenus">
      <dt>Salaires</dt><dd>{{ euros(c.salaires) }}</dd>
      @if (c.primes) { <dt>Primes, moyenne par mois</dt><dd>{{ euros(c.primes) }}@if (c.primesAEtudier) { <strong>(à étudier)</strong>}</dd> }
      @if (c.independant) { <dt>Activité indépendante, moyenne par mois</dt><dd>{{ euros(c.independant) }}@if (c.independantAEtudier) { <strong>(à étudier)</strong>}</dd> }
      @if (c.pensionsRecues) { <dt>Pensions reçues</dt><dd>{{ euros(c.pensionsRecues) }}</dd> }
      @if (c.loyersRecus) {
        <dt>Loyers reçus</dt>
        <dd>{{ euros(c.loyersRecus) }}@if (c.loyersComptes !== null) {, dont {{ euros(c.loyersComptes) }} comptés ({{ c.partLoyersPct }} %)}</dd>
      }
      @if (c.pensionVersee) { <dt>Pension versée, déduite</dt><dd>- {{ euros(c.pensionVersee) }}</dd> }
      <dt>Revenus comptés</dt><dd><strong>{{ c.revenus === null ? 'À calculer' : euros(c.revenus) }}</strong></dd>
    </dl>
    <h3>Mes crédits et mon logement, par mois</h3>
    @if (situation().messageCredits) { <p class="alerte" data-test="recap-message-credits">{{ situation().messageCredits }}</p> }
    <dl data-test="recap-charges">
      @for (b of situation().creditsBanque; track b.reference) { <dt>Crédit n° {{ b.reference }}, signé chez nous</dt><dd>{{ b.mensualite === null ? 'Mensualité non connue' : euros(b.mensualite) }}</dd> }
      @for (d of situation().charges.credits; track d.id) { <dt>{{ nomCredit(d) }}</dt><dd>{{ euros(d.mensualite) }}{{ precision(d) }}</dd> }
      @if (!situation().charges.credits.length && !situation().creditsBanque.length) { <dt>Crédits</dt><dd>{{ situation().charges.aucunCredit ? 'Aucun' : 'Non renseigné' }}</dd> }
      @if (situation().charges.loyerActuel; as l) { <dt>Loyer actuel</dt><dd>{{ euros(l) }} ({{ situation().charges.loyerCompte ? 'compté' : 'non compté : résidence principale' }})</dd> }
    </dl>
    <h3>Mon épargne et mon foyer</h3>
    <dl data-test="recap-epargne">
      @for (e of utilisees(); track $index) { <dt>{{ e.nom }}</dt><dd>{{ euros(e.montant) }} à utiliser</dd> } @empty { <dt>Épargne à utiliser</dt><dd>Aucune</dd> }
      <dt>Foyer</dt><dd>{{ foyer() }}</dd>
    </dl>
    <h3>Mon taux d’effort</h3>
    <dl data-test="recap-effort">
      <dt>Mensualité du prêt, assurance comprise</dt><dd>{{ c.mensualite === null ? 'À calculer' : euros(c.mensualite) }}</dd>
      <dt>Crédits comptés</dt><dd>{{ euros(c.credits) }}</dd>
      @if (c.loyer) { <dt>Loyer compté</dt><dd>{{ euros(c.loyer) }}</dd> }
      <dt>Taux d’effort</dt><dd data-test="taux-effort"><strong>{{ c.tauxEffortPct === null ? 'À calculer' : taux(c.tauxEffortPct) }}</strong></dd>
    </dl>
    <p class="aide">Taux d’effort : la part de vos revenus comptés qui paie vos crédits et votre loyer. Estimation aux taux du jour, qui ne vaut pas offre de prêt.</p>
    @if (situation().aCalculer) { <p class="info" data-test="a-calculer">{{ situation().aCalculer }}</p> }
    @if (situation().messageEffort) { <p class="info" data-test="message-effort">{{ situation().messageEffort }}</p> }
  `,
  styles: STYLE_SIMULATEUR + `
    h3 { margin: 18px 0 6px; } p { margin: 8px 0 0; }
    @media (max-width: 420px) { dl { grid-template-columns: minmax(0, 1fr); gap: 2px; } dd { margin-bottom: 8px; } }
  `,
})
export class RecapSituation {
  readonly situation = input.required<Situation>();
  protected readonly euros = eurosAuCentime;
  protected readonly taux = pourcentage;

  protected readonly utilisees = computed(() => {
    const { comptes, epargnes } = this.situation().epargne;
    return [
      ...comptes.map((c) => ({ nom: `${LIBELLE_COMPTE[c.type]} ${c.reference}`, montant: c.utilise })),
      ...epargnes.map((e) => ({ nom: `${libelle(TYPES_EPARGNE, e.type)}, autre banque`, montant: e.utilise })),
    ].filter((e) => e.montant > 0);
  });

  protected readonly foyer = computed(() => {
    const { adultes, enfants } = this.situation().epargne;
    return adultes === null ? 'Non renseigné' : `${adultes} adulte${adultes > 1 ? 's' : ''}, ${enfants} enfant${(enfants ?? 0) > 1 ? 's' : ''} à charge`;
  });

  protected nomCredit(d: CreditDeclare): string {
    return libelle(TYPES_CREDIT, d.type) + (d.banque ? `, ${d.banque}` : '');
  }

  protected precision(d: CreditDeclare): string {
    const notes = [
      d.solde ? 'soldé avec ce projet, non compté' : '',
      d.solde === null ? 'compté ; indiquez s’il sera soldé avec ce projet' : '',
      d.finitAvant ? 'se termine avant votre prêt' : '',
    ].filter(Boolean);
    return notes.length ? ` (${notes.join(' ; ')}), fin le ${dateLongue(d.dateFin)}` : `, fin le ${dateLongue(d.dateFin)}`;
  }
}
