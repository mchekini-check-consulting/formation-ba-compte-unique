import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { STYLE_TEST } from './recette';

interface PageDeTest {
  lien: string;
  ancre?: string;
  libelle: string;
}

/** Outils de recette, regroupés par parcours (PO, 30/11/2026). */
export const PAGES_DE_TEST: { parcours: string; note?: string; pages: PageDeTest[] }[] = [
  {
    parcours: 'Ouverture de compte',
    note: 'Contrôle gel des avoirs et PPE : identités « Test Sanctionné », « Test PEP » et « Test Conforme ». Signature : codes 111111 (valide), 000000 (faux), 999999 (expiré).',
    pages: [
      { lien: '/test/scenarios', ancre: 'ouverture-compte', libelle: 'Bouchons de l’ouverture de compte (identité, pièce, selfie, signature)' },
      // PO, 13/12/2026 : poste sans caméra.
      { lien: '/test/presence', libelle: 'Passer la vérification de présence' },
      { lien: '/test/sms', libelle: 'SMS envoyés : code de signature, lien d’activation' },
      { lien: '/test/emails', libelle: 'E-mails envoyés : identifiant' },
    ],
  },
  {
    parcours: 'Connexion',
    pages: [
      { lien: '/test/emails', libelle: 'E-mails envoyés : mot de passe oublié' },
      { lien: '/test/sms', libelle: 'SMS envoyés' },
      { lien: '/test/journal-securite', libelle: 'Journal de sécurité' },
    ],
  },
  {
    parcours: 'Livret A',
    pages: [
      { lien: '/test/scenarios', ancre: 'livret-a', libelle: 'Bouchons du Livret A (sanctions, pièce, selfie, administration fiscale)' },
      { lien: '/test/livret-a', libelle: 'Simulations sur la démarche d’une cliente' },
      { lien: '/test/ppe', libelle: 'Responsable : accord pour une cliente PPE' },
    ],
  },
  {
    parcours: 'Virements et bénéficiaires',
    pages: [
      // CU-707 : gros virements.
      { lien: '/test/virements-a-valider', libelle: 'Conseiller : autoriser ou refuser un gros virement, délai dépassé, virements passés fictifs' },
      { lien: '/test/virements', libelle: 'Virement entrant simulé, refus de la banque' },
      { lien: '/test/verification-beneficiaire', libelle: 'Vérification du bénéficiaire (VoP)' },
    ],
  },
  {
    parcours: 'Souscription PER et assurance vie',
    pages: [
      { lien: '/test/clientes', libelle: 'Créer une cliente de test prête à souscrire' },
      { lien: '/test/scenarios', ancre: 'controle-ppe', libelle: 'Résultat du prochain contrôle gel des avoirs / PPE d’une cliente' },
      { lien: '/test/ppe', libelle: 'Responsable : accorder ou refuser une demande PPE' },
      { lien: '/test/sms', libelle: 'SMS envoyés : code de signature' },
      { lien: '/test/contrats', libelle: 'Contrats de test, taux de frais et acceptation d’un bénéficiaire en cas de décès' },
      { lien: '/test/scenarios', ancre: 'panne-versement', libelle: 'Erreur inattendue au prochain versement libre d’une cliente (Grafana)' },
    ],
  },
  {
    parcours: 'Mon patrimoine',
    pages: [
      { lien: '/test/scenarios', ancre: 'panne-patrimoine', libelle: 'Source (compte, Livret A, placements, crédits) ou contrat indisponible pour une cliente' },
    ],
  },
  {
    parcours: 'Prêt immobilier',
    note: 'Déposez uniquement des documents fictifs.',
    pages: [
      { lien: '/test/scenarios', ancre: 'antivirus-documents', libelle: 'Résultat du prochain contrôle antivirus d’une cliente' },
      { lien: '/test/documents-pret-immobilier', libelle: 'Documents d’une cliente : accepter ou faire remplacer' },
      { lien: '/test/scenarios', ancre: 'assureur-simule', libelle: 'Prochaine réponse de l’assureur à une cliente' },
      { lien: '/test/assurances-pret-immobilier', libelle: 'Assurances d’une cliente : répondre à une demande, étudier un contrat' },
      { lien: '/test/emails', libelle: 'E-mails envoyés : document à remplacer, réponse disponible' },
    ],
  },
  {
    parcours: 'Gestion et supports',
    pages: [
      { lien: '/test/catalogue', libelle: 'Catalogue des unités de compte (batch de nuit, relances, rattrapage)' },
      { lien: '/test/adequation', libelle: 'Rapports d’adéquation' },
      { lien: '/test/back-office', libelle: 'Back-office : supports non cotés signalés' },
      { lien: '/test/frais-mandat', libelle: 'Frais du mandat' },
    ],
  },
  {
    parcours: 'Situation fiscale (PER)',
    note: 'Avis marqués « SPÉCIMEN – FICTIF » : identités et numéros inventés, aucune vraie donnée fiscale.',
    pages: [{ lien: '/test/avis-fictifs', libelle: 'Avis d’imposition fictifs' }],
  },
  {
    parcours: 'Placements (ordres, exécution, positions)',
    pages: [
      { lien: '/test/ordres', libelle: 'Ordres, positions de test et versement réparti' },
      { lien: '/test/execution', libelle: 'Exécution des ordres et société de gestion' },
      { lien: '/test/positions', libelle: 'Registre des mouvements et positions' },
    ],
  },
  {
    parcours: 'Paramètres et date métier',
    pages: [
      { lien: '/test/parametres', libelle: 'Grille PER, quotas de non coté, taux de frais des produits, taux d’usure, taux du crédit, barème de l’impôt et jours non ouvrés' },
      { lien: '/test/date-metier', libelle: 'Date métier' },
      { lien: '/test/fonctionnalites', libelle: 'Interrupteurs des fonctionnalités' },
    ],
  },
  {
    parcours: 'Journaux',
    pages: [
      { lien: '/test/journal', libelle: 'Journal des modifications faites depuis les outils' },
      { lien: '/test/evenements', libelle: 'Événements Kafka et alertes' },
      { lien: '/test/journal-securite', libelle: 'Journal de sécurité' },
    ],
  },
];

// Outils de recette (PO, 30/11/2026) : sommaire /test (local, dev et qualif), ouvert sans connexion.
@Component({
  selector: 'app-sommaire-test',
  imports: [RouterLink],
  template: `
    <main>
      <a routerLink="/">← Retour au site</a> · <a routerLink="/espace">Mon espace</a>
      <h1>Outils de recette</h1>
      <p class="aide">Environnement de test. Aucune connexion nécessaire ; si vous êtes connectée, votre session reste ouverte.</p>
      <div class="parcours" data-test="pages">
        @for (g of parcours; track g.parcours) {
          <section>
            <h2>{{ g.parcours }}</h2>
            <ul>
              @for (p of g.pages; track p.libelle) {
                <li><a [routerLink]="p.lien" [fragment]="p.ancre">{{ p.libelle }}</a></li>
              }
            </ul>
            @if (g.note) {
              <p class="aide">{{ g.note }}</p>
            }
          </section>
        }
      </div>
    </main>
  `,
  styles: [STYLE_TEST, `
    .parcours { display: grid; grid-template-columns: repeat(auto-fill, minmax(320px, 1fr)); gap: 16px; margin-top: 20px; }
    section { border: 1px solid #e5eaf3; border-radius: 12px; padding: 16px 18px; background: #fff; min-width: 0; }
    section h2 { margin: 0 0 8px; font-size: 17px; }
    ul { margin: 0; padding-left: 18px; }
    li { margin: 6px 0; }
    section .aide { font-size: 13px; margin: 10px 0 0; }
  `],
})
export class SommaireTest {
  protected readonly parcours = PAGES_DE_TEST;
}
