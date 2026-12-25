import { Page, expect, test } from '@playwright/test';

// CU-600 : dossier de prêt immobilier dans l'espace, serveur simulé : largeurs, clavier, connexion et stockage du navigateur.
const VIDE = {
  id: 7, version: 1, statut: 'EN_PREPARATION', etape: 'PROJET', aCompleter: ['PROJET', 'COUT', 'FINANCEMENT'], modifieLe: '2026-12-24T10:00:00+01:00',
  effaceLe: '2027-06-24', simuleeLe: null, fraisACompleter: false,
  bien: { avancement: null, natureBien: null, usage: null, departement: null, commune: null, surface: null, dpe: null, loyerPrevu: null, dateLimite: null as string | null },
  cout: { prix: null as number | null, travaux: null, fraisAgence: null, fraisNotaire: null as number | null, proprietaireRecent: null }, fraisNotaireOrigine: null as string | null,
  coutTotal: null as number | null, apport: null as number | null, origines: [] as string[], dureeAns: null as number | null, montant: null as number | null,
  messageDateLimite: null as string | null, messageUsure: null as string | null, compteRequis: null,
  confirmeLe: null as string | null, confirmationARefaire: false, messageSuppression: 'Votre situation (revenus, crédits, épargne et foyer) est gardée jusqu’au 24/12/2027 pour un prochain projet, puis effacée.', decalageMois: 0,
  plan: null as object | null, assurance: { ouverte: false, planAJour: false, type: null as string | null, nomAssureur: null, aRevoir: false, contratDepose: false },
};
const RIEN = { le: null, aVerifier: false };
const SITUATION = {
  version: 0, annee: 2026,
  revenus: { declaration: RIEN, salaires: [], primes: {}, independant: {}, pensionsRecues: null, loyersRecus: null },
  charges: { declaration: RIEN, aucunCredit: null, credits: [], loyerActuel: null, loyerCompte: false, pensionVersee: null },
  epargne: { declaration: RIEN, epargnes: [], comptes: [{ cle: 'COMPTE_COURANT:12', type: 'COMPTE_COURANT', reference: 'FR76 •••• •••• •••• 1234', solde: 1240.5, utilise: 0 }], perPropose: true, adultes: null, enfants: null },
  creditsBanque: [{ reference: '12', montant: 10000, mensualite: 193.51 }], messageCredits: null, messageComptes: null, premierRemboursement: '2027-04-24',
  calcul: { salaires: 4500, primes: 200, primesAEtudier: false, independant: 0, independantAEtudier: false, pensionsRecues: 0, loyersRecus: 600, loyersComptes: 420, partLoyersPct: 70, pensionVersee: 0, revenus: 5120, mensualite: 1240.99, credits: 393.51, loyer: 0, tauxEffortPct: 35.93 },
  seuilPct: 35, messageEffort: 'Votre taux d’effort dépasse 35 %, le repère utilisé par les banques. Vous pouvez continuer votre dossier. Un apport plus élevé ou une durée plus longue peut le faire baisser. Une durée plus longue augmente le coût total.', aCalculer: null,
  rappelConso: { revenusNets: 3200, loyerOuCreditImmobilier: 700, creditsEnCours: 150, declareeLe: '2026-11-02T10:00:00+01:00' },
};

async function serveur(page: Page, connectee = () => true) {
  let dossier = structuredClone(VIDE);
  let existe = false;
  let decalage = 0;
  let jour: number | null = null;
  let situation = structuredClone(SITUATION) as Record<string, unknown>;
  const le = { le: VIDE.modifieLe, aVerifier: false };
  await page.route('**/api/**', (r) => r.fulfill({ status: 404 }));
  await page.route('**/api/backend/fonctionnalites', (r) => r.fulfill({ status: 200, json: { 'demande-credit-immo': true, 'simulateur-credit-immo': true } }));
  for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
    await page.route(adresse, (r) => (connectee() ? r.fulfill({ status: 200, json: { identifiant: '12345678', expireDansSecondes: 600 } }) : r.fulfill({ status: 401 })));
  }
  await page.route('**/api/backend/simulateur-credit-immo/frais-notaire', (r) => r.fulfill({ status: 200, json: { total: 20119.95 } }));
  await page.route('**/api/backend/dossiers-credit-immo', (r) => {
    if (r.request().method() === 'POST') {
      existe = true;
      return r.fulfill({ status: 201, json: dossier });
    }
    return r.fulfill({ status: 200, json: { dossiers: existe ? [{ id: 7, natureBien: 'ANCIEN', commune: null, prix: null, modifieLe: VIDE.modifieLe, effaceLe: VIDE.effaceLe, dateLimite: null }] : [], simuleeLe: null, compteRequis: null, departements: [{ code: '33', nom: 'Gironde' }] } });
  });
  await page.route('**/api/backend/dossiers-credit-immo/7', (r) => r.fulfill({ status: 200, json: dossier }));
  await page.route('**/api/backend/dossiers-credit-immo/7/**', (r) => {
    if (/\/(documents|assurance)/.test(r.request().url())) {
      return r.fallback();
    }
    const corps = r.request().postDataJSON();
    const etape = r.request().url().split('/').pop();
    if (etape === 'situation') {
      return r.fulfill({ status: 200, json: situation });
    }
    // CU-605 : plan de financement, avec et sans décalage de 24 mois.
    if (etape === 'plan' || etape === 'validation') {
      if (corps) {
        dossier = { ...dossier, version: dossier.version + 1 };
        decalage = corps.decalageMois ?? decalage;
        jour = corps.jourPrelevement ?? jour;
      }
      const montants = decalage ? { mensualitePendant: 700, mensualite: 1251.45, coutTotal: 120808, taegPct: 4.62, tauxNominalPct: 3.9 } : { mensualitePendant: null, mensualite: 1240.99, coutTotal: 101497.6, taegPct: 4.58, tauxNominalPct: 3.8 };
      const contenu = { natureBien: 'ANCIEN', usage: 'RESIDENCE_PRINCIPALE', prix: 250000, travaux: 0, fraisAgence: 0, fraisNotaire: 20119.95, coutProjet: 270119.95, apport: 70119.95, montant: 200000, dureeAns: 20, decalageMois: decalage, jourPrelevement: jour, ...montants, assuranceMensuelle: 50, tauxAnnuelAssurancePct: 0.5, garantiePct: 1.33, tauxUsurePct: 5.4, fraisDossier: 1000, fraisGarantie: 2660, aPrevoir: 73779.95 };
      const ancien = { le: VIDE.modifieLe, contenu, aRevalider: ['Votre apport a changé.', 'La durée de remboursement a changé.'] };
      const plan = {
        lecture: null, plan: contenu, indisponible: null, decalagePossible: true, decalageRetire: 0, effetDecalage: decalage ? { cout: 19310.4, tauxPlusEleve: true } : null,
        durees: [15, 20, 25].map((dureeAns) => ({ dureeAns, ...montants, choisie: dureeAns === 20, depasseUsure: dureeAns === 15 })), tauxEffortPct: 41.72, effortACalculer: null,
        messageEffort: 'Votre taux d’effort (41,72 %) dépasse 35 %, le repère utilisé par les banques. Vous pouvez valider ce plan. La banque étudiera votre dossier.', messageUsure: null,
        messageEpargne: 'Vous utilisez toute votre épargne pour ce projet. Gardez si possible une réserve pour les imprévus.', valide: etape === 'validation' ? { ...ancien, aRevalider: [] } : decalage ? ancien : null,
      };
      dossier = { ...dossier, plan: contenu, assurance: { ...dossier.assurance, ouverte: dossier.assurance.ouverte || etape === 'validation', planAJour: true } };
      return r.fulfill({ status: 200, json: { dossier, plan } });
    }
    dossier = { ...dossier, version: dossier.version + 1 };
    if (etape === 'projet') {
      dossier = { ...dossier, bien: corps.bien, etape: 'COUT', aCompleter: ['COUT', 'FINANCEMENT'], messageDateLimite: 'Votre date limite est dans moins de 30 jours. Prévenez votre notaire : il peut demander un délai supplémentaire au vendeur.' };
    } else if (etape === 'cout') {
      dossier = { ...dossier, cout: { ...corps.cout, fraisNotaire: 20119.95 }, fraisNotaireOrigine: 'ESTIMES', coutTotal: 270119.95, etape: 'FINANCEMENT', aCompleter: ['FINANCEMENT'] };
    } else if (['revenus', 'charges', 'epargne'].includes(etape!)) {
      const [suite, reste] = { revenus: ['CHARGES', ['CHARGES', 'EPARGNE']], charges: ['EPARGNE', ['EPARGNE']], epargne: ['RECAPITULATIF', []] }[etape as 'revenus'] as [string, string[]];
      const avecIds = (l: object[] | undefined, plus: object) => l?.map((e, i) => ({ ...e, id: i + 1, ...plus }));
      const partie = {
        revenus: { ...corps, declaration: le }, charges: { ...corps, credits: avecIds(corps.credits, { finitAvant: false }), loyerCompte: false, declaration: le },
        epargne: { ...corps, epargnes: avecIds(corps.epargnes, {}), comptes: SITUATION.epargne.comptes, perPropose: true, declaration: le },
      }[etape as 'revenus'];
      situation = { ...situation, version: (situation['version'] as number) + 1, [etape!]: partie };
      dossier = { ...dossier, etape: suite, aCompleter: reste };
      return r.fulfill({ status: 200, json: { dossier, situation } });
    } else if (etape === 'confirmation') {
      dossier = { ...dossier, version: dossier.version - 1, confirmeLe: VIDE.modifieLe };
      return r.fulfill({ status: 200, json: { dossier, situation } });
    } else {
      dossier = { ...dossier, apport: corps.apport, origines: corps.origines, dureeAns: corps.dureeAns, montant: 200000, etape: 'REVENUS', aCompleter: ['REVENUS', 'CHARGES', 'EPARGNE'], messageUsure: 'Aux taux du jour et avec une caution, le TAEG estimé dépasse le taux maximum autorisé. Vous pouvez continuer votre dossier.' };
    }
    return r.fulfill({ status: 200, json: dossier });
  });
  // CU-606 : assurance. Premier choix coupé, les suivants enregistrés.
  const cout = { mensuel: 50, huitAns: 4800, total: 13200, tauxAnnuelPct: 0.46 };
  const choix = {
    numero: 31, type: 'BANQUE', nomAssureur: null as string | null, etat: 'ACCEPTEE', sansQuestionnaire: true, cout, aRevoir: [], plan: { decalageMois: 24, mensualitePendant: 700, mensualite: 1251.45, coutTotal: 120808, taegPct: 4.62 } as object | null,
    messageUsure: null, contrat: null as object | null, contratEfface: false, garantiesManquantes: [], texteRefus: null, demandeLe: VIDE.modifieLe, reponseLe: VIDE.modifieLe, confirmeLe: null as string | null,
  };
  const assurance = {
    lecture: null, ficheLe: null as string | null, banque: cout, enCours: null as typeof choix | null, confirmee: null as typeof choix | null,
    pretsEnCours: [{ id: 5, capitalRestant: 80000, banque: 'Une banque au nom vraiment très long pour vérifier le retour à la ligne', part: null as number | null }],
    garanties: [{ code: 'DECES', libelle: 'Décès', explication: 'l’assurance rembourse le prêt en cas de décès.' }, { code: 'PERTE_AUTONOMIE', libelle: 'Perte totale d’autonomie', explication: 'vous ne pouvez plus travailler et vous avez besoin d’une aide pour les gestes de tous les jours.' }],
  };
  let choisies = 0;
  await page.route('**/api/backend/dossiers-credit-immo/7/assurance**', (r) => r.fulfill({ status: 200, json: { dossier, assurance } }));
  await page.route('**/api/backend/dossiers-credit-immo/7/assurance/*', (r) => {
    const action = r.request().url().split('/').pop();
    if (action === 'fiche') {
      assurance.ficheLe = VIDE.modifieLe;
      return r.fulfill({ status: 200, json: { titre: 'L’assurance de votre prêt immobilier', mention: 'Version provisoire', parties: [{ titre: 'À quoi sert-elle ?', paragraphes: ['Texte.'] }] } });
    }
    if (action === 'banque') {
      if (choisies++ === 0) {
        return r.abort('connectionreset');
      }
      assurance.pretsEnCours[0].part = 50;
      assurance.enCours = choix;
    } else if (action === 'autre') {
      assurance.enCours = { ...choix, numero: 32, type: 'AUTRE', nomAssureur: 'Un assureur au nom vraiment très long pour vérifier le retour à la ligne', etat: 'EN_ETUDE', sansQuestionnaire: false, plan: null, cout: { mensuel: 27.65, huitAns: 2900, total: 7300, tauxAnnuelPct: 0.27 }, contratEfface: true, contrat: { id: 9, nom: 'un_contrat_vraiment_tres_long_sans_aucun_espace_pour_verifier_la_coupure.pdf', format: 'PDF', taille: 2048, deposeLe: VIDE.modifieLe } };
    } else {
      assurance.confirmee = { ...choix, plan: null, confirmeLe: VIDE.modifieLe };
      assurance.enCours = null;
      dossier = { ...dossier, assurance: { ...dossier.assurance, type: 'BANQUE' } };
    }
    dossier = { ...dossier, version: dossier.version + 1 };
    return r.fulfill({ status: 200, json: { dossier, assurance } });
  });
  // CU-604 : justificatifs. Premier dépôt coupé, le suivant enregistré.
  const demande = (cle: string, titre: string, reste: object = {}) => ({ cle, titre, aFournir: 'Vos 3 derniers bulletins de salaire', utilite: 'Pour vérifier vos revenus.', etat: 'A_DEPOSER', raison: null, le: null, depot: true, suppression: false, fichiers: [], ...reste });
  const documents = {
    recus: 0, obligatoires: 4, complet: false, messageDepot: null, environnementTest: true, aucunCompteAilleurs: false, choixComptesPossible: true,
    documents: [
      demande('SALAIRE-12', 'Bulletins de salaire : salaire 1 (CDI)'),
      demande('CREDIT-1', 'Tableau de remboursement : crédit auto, Une banque au nom vraiment très long pour vérifier le retour à la ligne', { etat: 'A_REMPLACER', raison: 'Le document est illisible.', le: VIDE.modifieLe, fichiers: [{ id: 2, nom: 'un_nom_de_fichier_vraiment_tres_long_sans_aucun_espace_pour_verifier_la_coupure.pdf', format: 'PDF', taille: 9000000, deposeLe: VIDE.modifieLe }] }),
      demande('IMPOTS-0', 'Avis d’imposition', { etat: 'ACCEPTE', depot: false, fichiers: [{ id: 3, nom: 'avis.pdf', format: 'PDF', taille: 90000, deposeLe: VIDE.modifieLe }] }),
      demande('DEVIS-0', 'Devis des travaux', { etat: 'PLUS_TARD', depot: false }),
    ],
  };
  let depots = 0;
  await page.route('**/api/backend/dossiers-credit-immo/7/documents', (r) => {
    if (r.request().method() === 'POST') {
      if (depots++ === 0) {
        return r.abort('connectionreset');
      }
      documents.recus = 1;
      documents.documents[0] = demande('SALAIRE-12', 'Bulletins de salaire : salaire 1 (CDI)', { etat: 'RECU', le: VIDE.modifieLe, suppression: true, fichiers: [{ id: 1, nom: 'bulletin-secret.pdf', format: 'PDF', taille: 2048, deposeLe: VIDE.modifieLe }] });
    }
    return r.fulfill({ status: 200, json: documents });
  });
  await page.route('**/api/backend/dossiers-credit-immo/7/documents/fichiers/1', (r) => r.fulfill({ status: 200, contentType: 'application/pdf', body: '%PDF' }));
}

const decouverte = (page: Page) =>
  page.route('**/api/backend/decouverte-credit-immo', (r) => r.fulfill({ status: 200, json: { version: '1', versionDu: '2026-12-24', creeLe: '2026-12-24', avertissement: null, parties: [], exemple: null, exempleIndisponible: '', informations: [], engagement: '' } }));

/** Tabulation jusqu'à l'élément voulu : prouve qu'il est atteignable au clavier, dans l'ordre de la page. */
async function tabuler(page: Page, test: string) {
  for (let i = 0; i < 60; i++) {
    if (await page.evaluate((t) => document.activeElement?.getAttribute('data-test') === t || document.activeElement?.id === t, test)) {
      return;
    }
    await page.keyboard.press('Tab');
  }
  throw new Error(`« ${test} » n'est pas atteint au clavier`);
}

/** Choix dans une liste au clavier : première lettre du libellé. */
async function choisir(page: Page, champ: string, touches: string) {
  await tabuler(page, champ);
  await page.keyboard.type(touches);
}

for (const largeur of [320, 768, 1280]) {
  test(`${largeur} px : dossier complet au clavier, rien ne dépasse, rien dans l'adresse ni le stockage`, async ({ page }, info) => {
    test.slow(); // dix étapes, touche par touche
    await page.setViewportSize({ width: largeur, height: 900 });
    await serveur(page);
    await page.goto('/dossier-pret-immobilier');
    await expect(page.locator('[data-test="de-zero"]')).toBeVisible({ timeout: 30_000 });
    const cadre = async (nom: string) => {
      await page.screenshot({ path: info.outputPath(`${nom}.png`), fullPage: true });
      expect(await page.evaluate(() => document.documentElement.scrollWidth), nom).toBeLessThanOrEqual(largeur);
    };
    /** Focus reçu, dans l'écran, et ni caché sous l'en-tête fixe ni recouvert. */
    const lisible = async (nom: string) => {
      const cible = page.locator(`[data-test="${nom}"]`);
      await expect(cible).toBeFocused();
      await expect(cible).toBeInViewport({ ratio: 1 });
      await expect.poll(() => cible.evaluate((e) => {
        const { left, top, bottom } = e.getBoundingClientRect();
        return [top + 2, bottom - 2].every((y) => e.contains(document.elementFromPoint(left + 8, y)));
      }), nom).toBe(true);
    };
    await cadre('0-depart');
    await tabuler(page, 'de-zero');
    await page.keyboard.press('Enter');
    await expect(page.locator('[data-test="titre-etape"]')).toBeFocused();

    await choisir(page, 'avancement', 'La promesse');
    await tabuler(page, 'dateLimite');
    await page.keyboard.type('10012027');
    await choisir(page, 'natureBien', 'Bien ancien');
    await choisir(page, 'usage', 'Ma résidence principale');
    await choisir(page, 'departement', '33');
    await tabuler(page, 'commune');
    await page.keyboard.type('7 rue Secrète, Bordeaux');
    await tabuler(page, 'surface');
    await page.keyboard.type('71,5');
    await cadre('1-projet');
    await tabuler(page, 'continuer');
    await page.keyboard.press('Enter');

    await expect(page.locator('[data-test="titre-etape"]')).toHaveText('Coût et frais');
    await tabuler(page, 'prix');
    await page.keyboard.type('250000');
    await expect(page.locator('[data-test="estimation"]')).toContainText('119,95');
    await cadre('2-cout');
    await page.keyboard.press('Enter');

    await expect(page.locator('[data-test="titre-etape"]')).toHaveText('Apport et durée');
    await tabuler(page, 'apport');
    await page.keyboard.type('70119,95');
    await tabuler(page, 'origine-EPARGNE');
    await page.keyboard.press('Space');
    await tabuler(page, 'dureeAns');
    await page.keyboard.type('20');
    await cadre('3-financement');
    await page.keyboard.press('Enter');

    // CU-602 : revenus, crédits et logement, épargne et foyer, puis confirmation.
    const titre = page.locator('[data-test="titre-etape"]');
    const taper = async (champ: string, texte: string) => {
      await tabuler(page, champ);
      await page.keyboard.type(texte);
    };
    const presser = async (champ: string, touche = 'Enter') => {
      await tabuler(page, champ);
      await page.keyboard.press(touche);
    };
    await expect(titre).toHaveText('Mes revenus');
    await presser('ajouter-salaire');
    await expect(page.locator('[id="salaires-0-montant"]')).toBeFocused();
    await taper('salaires-0-montant', '4500');
    await taper('salaires-0-contrat', 'CDI');
    await taper('salaires-0-debut', '02092019');
    await taper('primes-2025', '3000');
    await taper('loyersRecus', '600');
    await cadre('4-revenus');
    await presser('continuer');
    await expect(titre).toHaveText('Mes crédits et mon logement');
    await presser('ajouter-credit');
    await expect(page.locator('[id="credits-0-type"]')).toBeFocused();
    await taper('credits-0-type', 'Crédit auto');
    await taper('credits-0-mensualite', '200');
    await taper('credits-0-capitalRestant', '5317,42');
    await taper('credits-0-dateFin', '31032027');
    await taper('credits-0-banque', 'Une banque au nom vraiment très long pour vérifier le retour à la ligne');
    await taper('credits-0-solde', 'Non');
    await expect(page.locator('[data-test="finit-avant-0"]')).toBeVisible();
    await cadre('5-charges');
    await presser('continuer');
    await expect(titre).toHaveText('Mon épargne et mon foyer');
    await taper('comptes-COMPTE_COURANT:12', '500');
    await presser('ajouter-epargne');
    await expect(page.locator('[id="epargnes-0-type"]')).toBeFocused();
    await taper('epargnes-0-type', 'Livret');
    await taper('epargnes-0-montant', '10000');
    await taper('epargnes-0-utilise', '4000');
    await taper('adultes', '2');
    await taper('enfants', '1');
    await cadre('6-epargne');
    await presser('continuer');
    await expect(page.locator('[data-test="taux-effort"]')).toContainText('35,93');
    await cadre('7-recapitulatif');
    await presser('exact', 'Space');
    await presser('confirmer');
    await expect(page.locator('[data-test="confirme"]')).toBeFocused();
    await expect(page.locator('[data-test="enregistre"]')).toBeVisible();
    await expect(page.locator('[data-test="date-limite-dossier"]')).toContainText('10 janvier 2027');
    await tabuler(page, 'supprimer');
    await page.keyboard.press('Enter');
    await expect(page.locator('[data-test="garder"]')).toBeFocused();
    await cadre('8-confirme');

    // CU-604 : documents. Entrée ouvre le choix du fichier ; envoi coupé, nouvel essai, puis téléchargement.
    await presser('garder');
    await presser('vers-documents');
    await expect(titre).toHaveText('Mes documents');
    await cadre('9-documents');
    const deposer = async () => {
      await tabuler(page, 'fichier-SALAIRE-12');
      const choix = page.waitForEvent('filechooser');
      await page.keyboard.press('Enter');
      await (await choix).setFiles({ name: 'bulletin-secret.pdf', mimeType: 'application/pdf', buffer: Buffer.from('%PDF') });
    };
    await deposer();
    await expect(page.locator('[data-test="erreur"]')).toHaveText('L’envoi a été interrompu. Réessayez.');
    await cadre('10-interrompu');
    await deposer();
    await expect(page.locator('[data-test="document-SALAIRE-12"] [data-test="etat"]')).toHaveText('Reçu le 24 décembre 2026');
    await expect(page.locator('[data-test="annonce"]')).toHaveText('Votre fichier est reçu.');
    const telechargement = page.waitForEvent('download');
    await page.locator('[data-test="document-SALAIRE-12"] [data-test="telecharger"]').focus();
    await page.keyboard.press('Enter');
    expect((await telechargement).suggestedFilename()).toBe('bulletin-secret.pdf');
    await presser('supprimer-fichier');
    await expect(page.locator('[data-test="garder-fichier"]')).toBeFocused();
    await cadre('11-recu');

    // CU-605 : plan de financement, choix au clavier, résultat annoncé, puis validation.
    await presser('garder-fichier');
    await presser('vers-plan');
    await expect(titre).toHaveText('Mon plan de financement');
    await expect(titre).toBeFocused();
    await expect(page.locator('[data-test="total-paie"]')).toContainText('119,95');
    await cadre('12-plan');
    await taper('decalageMois', '24');
    await taper('jourPrelevement', 'Le 15');
    await presser('mettre-a-jour');
    await expect(page.locator('[data-test="annonce-plan"]')).toContainText('pendant 24 mois, puis');
    await lisible('titre-pret');
    await expect(page.locator('[data-test="ancien-plan"]')).toBeVisible();
    await cadre('13-plan-a-valider');
    await presser('valider-plan');
    await expect(page.locator('[data-test="etat-plan"]')).toBeFocused();
    await expect(page.locator('[data-test="etat-plan"]')).toHaveText('Validé le 24 décembre 2026.');
    await lisible('etat-plan');
    await cadre('14-plan-valide');

    // Recette du PO : erreurs sans champ en cause, message lu et visible, y compris après la relecture du plan (409).
    for (const statut of [503, 409, 412]) {
      await page.route('**/api/backend/dossiers-credit-immo/7/plan', (r) => (r.request().method() === 'PUT' ? r.fulfill({ status: statut, json: { message: `Refus ${statut}`, champs: {} } }) : r.fallback()), { times: statut === 409 ? 2 : 1 });
      const relecture = statut === 409 ? page.waitForResponse((r) => r.url().endsWith('/7/plan') && r.request().method() === 'GET') : null;
      await presser('mettre-a-jour');
      await relecture;
      await expect(page.locator('[data-test="erreur-plan"]')).toHaveText(`Refus ${statut}`);
      await lisible('erreur-plan');
      await page.screenshot({ path: info.outputPath(`15-erreur-${statut}.png`) });
    }
    await presser('derniere-version');
    await expect(page.locator('[data-test="erreur-plan"]')).toHaveCount(0);
    await lisible('etat-plan');

    // CU-606 : assurance. Fiche, réseau coupé, choix, confirmation, contrat d'un autre assureur et question avant de l'effacer.
    await presser('vers-assurance');
    await expect(titre).toHaveText('Mon assurance');
    await expect(titre).toBeFocused();
    await expect(page.locator('[data-test="titre-fiche"]')).toBeVisible();
    await cadre('16-assurance');
    const fiche = page.waitForEvent('download');
    await presser('fiche-assurance');
    expect((await fiche).suggestedFilename()).toBe('fiche-assurance-emprunteur.pdf');
    await expect(page.locator('[data-test="fiche-le"]')).toContainText('24 décembre 2026');
    await presser('choisir-banque');
    await expect(page.locator('[id="part-5"]')).toBeFocused();
    await taper('part-5', '50');
    await presser('choisir-banque');
    await expect(page.locator('[data-test="erreur-assurance"]')).toContainText('La connexion a été interrompue.');
    await lisible('erreur-assurance');
    await expect(page.getByText('Failed to fetch')).toHaveCount(0);
    await cadre('17-coupure');
    await presser('choisir-banque');
    await expect(page.locator('[data-test="etat-assurance"]')).toHaveText('Acceptée, sans question de santé');
    await lisible('titre-en-cours');
    await cadre('18-acceptee');
    await presser('confirmer-assurance');
    await lisible('titre-confirmee');
    await cadre('19-confirmee');
    await taper('nom', 'Assureur Test');
    await taper('coutTotal', '7300');
    await taper('coutHuitAns', '2900');
    await tabuler(page, 'fichier');
    const choixContrat = page.waitForEvent('filechooser');
    await page.keyboard.press('Enter');
    await (await choixContrat).setFiles({ name: 'contrat-secret.pdf', mimeType: 'application/pdf', buffer: Buffer.from('%PDF') });
    await presser('envoyer-contrat');
    await expect(page.locator('[data-test="etat-assurance"]')).toHaveText('En étude');
    await lisible('titre-en-cours');
    // Recette : les coûts enregistrés restent affichés, avec un taux présenté comme une estimation.
    await expect(page.locator('[id="coutTotal"]')).toHaveValue('7300');
    await expect(page.locator('[id="coutHuitAns"]')).toHaveValue('2900');
    await expect(page.locator('[data-test="en-cours"]')).toContainText('(estimation)');
    await cadre('20-en-etude');
    await presser('choisir-banque');
    await lisible('garder-contrat');
    await cadre('21-question');
    await page.keyboard.press('Escape');
    await expect(page.locator('[data-test="question-contrat"]')).toHaveCount(0);
    await presser('aller-RECAPITULATIF');
    await expect(page.locator('[data-test="recap-mensualite"]')).toContainText('251,45');
    await cadre('22-recapitulatif');

    expect(new URL(page.url()).pathname + new URL(page.url()).search).toBe('/dossier-pret-immobilier');
    const stockage = await page.evaluate(() => JSON.stringify([{ ...localStorage }, { ...sessionStorage }]));
    expect(stockage).not.toMatch(/Secrète|secret|250000|70119|71[.,]5|4500|5317|120808|1251|7300|Assureur Test/);
  });
}

test('visiteuse : « Commencer mon dossier » passe par la connexion, puis ouvre le dossier', async ({ page }) => {
  let connectee = false;
  await serveur(page, () => connectee);
  await page.route('**/api/backend/connexion', (r) => {
    connectee = true;
    return r.fulfill({ status: 200, json: { identifiant: '12345678' } });
  });
  await decouverte(page);
  await page.goto('/decouvrir-pret-immobilier');
  await page.getByRole('link', { name: 'Commencer mon dossier' }).click({ timeout: 30_000 });
  await expect(page).toHaveURL(/\/connexion$/);
  await page.getByLabel('Identifiant de connexion').fill('12345678');
  await page.getByLabel('Mot de passe', { exact: true }).fill('factice');
  await page.getByRole('button', { name: 'Me connecter' }).click();
  await expect(page).toHaveURL(/\/dossier-pret-immobilier$/);
  await expect(page.locator('[data-test="de-zero"]')).toBeVisible();
});

for (const largeur of [320, 1280]) {
  test(`${largeur} px : saisie non enregistrée, question avant de quitter la page par un lien ou la flèche « précédent »`, async ({ page }, info) => {
    await page.setViewportSize({ width: largeur, height: 900 });
    await serveur(page);
    await decouverte(page);
    await page.goto('/decouvrir-pret-immobilier');
    await page.getByRole('link', { name: 'Commencer mon dossier' }).click({ timeout: 30_000 });
    await page.locator('[data-test="de-zero"]').click({ timeout: 30_000 });
    const [fenetre, commune] = [page.locator('[data-test="confirmer-sortie"]'), page.locator('#commune')];
    await commune.fill('Bordeaux');

    // Lien « Accueil » du fil d'Ariane : Échap garde la page et la saisie.
    const accueil = page.getByRole('navigation', { name: /Ariane/ }).getByRole('link', { name: 'Accueil' });
    await accueil.click();
    await expect(fenetre).toBeVisible();
    await expect(page.locator('[data-test="rester"]')).toBeFocused();
    await page.screenshot({ path: info.outputPath('sortie.png') });
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(largeur);
    await page.keyboard.press('Tab');
    await expect(page.locator('[data-test="quitter"]')).toBeFocused();
    await page.keyboard.press('Escape');
    await expect(fenetre).toBeHidden();
    await expect(page).toHaveURL(/\/dossier-pret-immobilier$/);
    await expect(commune).toHaveValue('Bordeaux');

    // Flèche « précédent » du navigateur.
    await page.evaluate(() => history.back());
    await expect(fenetre).toBeVisible();
    await page.locator('[data-test="rester"]').click();
    await expect(page).toHaveURL(/\/dossier-pret-immobilier$/);
    await expect(commune).toHaveValue('Bordeaux');

    await accueil.click();
    await page.locator('[data-test="quitter"]').click();
    await expect(page).toHaveURL(/\/espace/);
  });
}
