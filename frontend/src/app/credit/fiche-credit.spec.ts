import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { choisirScenario, revenirAuCasNominal } from '../outils-test/scenarios';
import { DEMANDE_IMPOSSIBLE, FicheCreditComponent, SIGNATURE_IMPOSSIBLE, dateHeure } from './fiche-credit';

const URL = '/api/backend/simulateur-credit/simulations/41/fiche';
const FICHE = {
  simulationId: 41, version: '2026-12-provisoire', preteur: 'Banque Compte unique',
  typeCredit: 'Prêt personnel (crédit à la consommation) à taux fixe', montant: 10000, dureeMois: 60, tauxNominalPct: 5.5,
  taegPct: 6.21, mensualite: 193.51, assuranceMensuelle: 2.5, tauxAssurancePct: 0.3, coutTotal: 1610.6, montantTotalDu: 11610.6,
  mentions: ['Un crédit vous engage et doit être remboursé. Vérifiez vos capacités de remboursement avant de vous engager.',
    'Droit de rétractation : vous disposez de 14 jours calendaires à compter de l\'acceptation de l\'offre pour renoncer à votre crédit, sans avoir à vous justifier.'],
  ouverteLe: '2026-12-15T10:30:00+01:00', lue: false,
};

async function ouvrir() {
  TestBed.configureTestingModule({ imports: [FicheCreditComponent], providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
  const fixture = TestBed.createComponent(FicheCreditComponent);
  fixture.componentRef.setInput('simulationId', 41);
  const http = TestBed.inject(HttpTestingController);
  const page = fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  await rafraichir();
  const el = <T extends HTMLElement>(test: string) => page.querySelector<T>(`[data-test="${test}"]`);
  const texte = (test: string) => el(test)?.textContent?.replace(/\s+/g, ' ').trim();
  const cliquer = async (test: string) => {
    el(test)!.click();
    await rafraichir();
  };
  const repondre = async (url: string, corps: object, statut = 200) => {
    const r = http.expectOne(url);
    expect(r.request.method).toBe('POST');
    expect(r.request.withCredentials).toBe(true);
    r.flush(corps, statut === 200 ? undefined : { status: statut, statusText: 'Refus' });
    await rafraichir();
  };
  return { http, el, texte, cliquer, repondre, rafraichir };
}

// CU-366 : fiche ouverte et case cochée, prête pour « Faire une demande ».
const DEMANDE = '/api/backend/simulateur-credit/simulations/41/demande';
const DEMANDEE = { id: 7, simulationId: 41, montant: 10000, dureeMois: 60, statut: 'Demandée', motif: null, demandeeLe: '2026-12-15T10:40:00+01:00' };

async function lue() {
  const outils = await ouvrir();
  await outils.cliquer('lire-fiche');
  await outils.repondre(URL, FICHE);
  await outils.cliquer('case-fiche');
  await outils.repondre(`${URL}/lue`, { ...FICHE, lue: true });
  return outils;
}

// CU-357 : lire la fiche d'information avant de s'engager.
describe('Fiche d’information du crédit', () => {
  it('critère 2 : avant ouverture, case et « Faire une demande » désactivés', async () => {
    const { http, el, texte } = await ouvrir();
    expect(el<HTMLInputElement>('case-fiche')!.disabled).toBe(true);
    expect(el<HTMLInputElement>('case-fiche')!.checked).toBe(false);
    expect(el<HTMLButtonElement>('faire-demande')!.disabled).toBe(true);
    expect(texte('aide-case')).toBe('Ouvrez la fiche pour pouvoir cocher la case.');
    expect(el('contenu-fiche')).toBeNull();
    http.verify();
  });

  it('critère 1 : « Lire la fiche d’information » enregistre l’ouverture et affiche la fiche de la simulation', async () => {
    const { el, texte, cliquer, repondre } = await ouvrir();
    await cliquer('lire-fiche');
    await repondre(URL, FICHE);

    // Une ligne « rubrique valeur » par couple dt / dd, puis les mentions.
    const contenu = [...el('contenu-fiche')!.querySelectorAll('dt')].map((dt) => `${dt.textContent} ${dt.nextElementSibling!.textContent}`).join(' | ').replace(/\s+/g, ' ')
      + texte('contenu-fiche')!;
    expect(contenu).toContain('Prêteur Banque Compte unique');
    expect(contenu).toContain('Montant du crédit 10 000,00 €');
    expect(contenu).toContain('Durée 60 mois');
    expect(contenu).toContain('Taux débiteur fixe 5,50 % par an');
    expect(contenu).toContain('TAEG 6,21 %, assurance emprunteur incluse');
    expect(contenu).toContain('Mensualité 193,51 €, dont 2,50 € d\'assurance');
    expect(contenu).toContain('Coût total du crédit 1 610,60 €');
    expect(contenu).toContain('Montant total dû 11 610,60 €');
    expect(contenu).toContain('Droit de rétractation : vous disposez de 14 jours');
    expect(texte('version-fiche')).toBe('Version 2026-12-provisoire, ouverte le 15/12/2026 à 10:30.');
    expect(el('lire-fiche')).toBeNull();
    expect(el<HTMLInputElement>('case-fiche')!.disabled).toBe(false);
    expect(el<HTMLButtonElement>('faire-demande')!.disabled).toBe(true);
  });

  it('critère 2 : case cochée → « Faire une demande » actif', async () => {
    const { http, el, cliquer } = await lue();
    expect(el<HTMLInputElement>('case-fiche')!.checked).toBe(true);
    expect(el<HTMLInputElement>('case-fiche')!.disabled).toBe(true);
    expect(el<HTMLButtonElement>('faire-demande')!.disabled).toBe(false);
    expect(el('recap-demande')).toBeNull();
    await cliquer('faire-demande');
    expect(http.expectOne(DEMANDE).request.method).toBe('GET');
  });

  // CU-366 : faire ma demande de crédit.
  it('CU-366 critère 2 : récapitulatif puis « Valider ma demande » → statut « Demandée »', async () => {
    const { http, el, texte, cliquer, rafraichir } = await lue();
    await cliquer('faire-demande');
    const preparation = http.expectOne(DEMANDE);
    expect(preparation.request.withCredentials).toBe(true);
    preparation.flush(null, { status: 204, statusText: 'No Content' });
    await rafraichir();

    const recap = texte('recap-demande')!;
    expect(recap).toContain('Montant');
    expect(recap).toContain('10 000,00 €');
    expect(recap).toContain('60 mois');
    expect(recap).toContain('193,51 €');
    expect(recap).toContain('6,21 %');

    await cliquer('valider-demande');
    const envoi = http.expectOne(DEMANDE);
    expect(envoi.request.method).toBe('POST');
    expect(envoi.request.withCredentials).toBe(true);
    envoi.flush(DEMANDEE);
    await rafraichir();
    expect(texte('demande-enregistree')).toBe('Votre demande de crédit a bien été enregistrée. Statut : Demandée. Vous serez informée de la décision.');
    expect(el('faire-demande')).toBeNull();
    expect(el('recap-demande')).toBeNull();
    http.verify();
  });

  it('CU-366 : demande déjà faite réaffichée ; refus « Montant hors cadre » affiché avec son motif', async () => {
    const { http, el, texte, cliquer, rafraichir } = await lue();
    await cliquer('faire-demande');
    http.expectOne(DEMANDE).flush({ ...DEMANDEE, statut: 'Refusée', motif: 'Montant hors cadre' });
    await rafraichir();
    expect(texte('demande-enregistree')).toBe('Votre demande de crédit est refusée. Motif : Montant hors cadre.');
    expect(el('recap-demande')).toBeNull();
  });

  it('CU-366 critère 1 et situation à déclarer : message du serveur, et lien vers le formulaire', async () => {
    const { http, el, texte, cliquer, rafraichir } = await lue();
    await cliquer('faire-demande');
    http.expectOne(DEMANDE).flush({ message: 'Pour demander un crédit, vous devez d\'abord avoir un compte courant ouvert.', lien: null },
      { status: 409, statusText: 'Refus' });
    await rafraichir();
    expect(texte('refus-demande')).toBe('Pour demander un crédit, vous devez d\'abord avoir un compte courant ouvert.');
    expect(el('lien-situation')).toBeNull();
    expect(el('recap-demande')).toBeNull();

    await cliquer('faire-demande');
    http.expectOne(DEMANDE).flush({ message: 'Déclarez vos revenus et vos charges avant de faire votre demande.', lien: 'situation-financiere' },
      { status: 409, statusText: 'Refus' });
    await rafraichir();
    expect(texte('refus-demande')).toContain('Déclarez vos revenus et vos charges avant de faire votre demande.');
    expect(el('lien-situation')!.getAttribute('href')).toBe('/situation-financiere?montant=10000&duree=60');

    await cliquer('faire-demande');
    http.expectOne(DEMANDE).flush(null, { status: 204, statusText: 'No Content' });
    await rafraichir();
    expect(el('refus-demande')).toBeNull();
    await cliquer('valider-demande');
    http.expectOne(DEMANDE).flush({}, { status: 500, statusText: 'Erreur' });
    await rafraichir();
    expect(texte('refus-demande')).toBe(DEMANDE_IMPOSSIBLE);
    expect(el('recap-demande')).toBeNull();
  });

  // CU-367 : décision sur la demande.
  it('CU-367 critère 1 : décision immédiate « Acceptée » avec le taux d’endettement et le seuil', async () => {
    const { http, el, texte, cliquer, rafraichir } = await lue();
    await cliquer('faire-demande');
    http.expectOne(DEMANDE).flush(null, { status: 204, statusText: 'No Content' });
    await rafraichir();
    await cliquer('valider-demande');
    const envoi = http.expectOne(DEMANDE);
    expect(envoi.request.body).toEqual({ casDeTest: 'SANS_INCIDENT' });
    envoi.flush({ ...DEMANDEE, statut: 'Acceptée', tauxEndettementPct: 27.9, seuilEndettementPct: 35, decideeLe: '2026-12-15T10:40:00+01:00' });
    await rafraichir();
    expect(texte('demande-enregistree')).toBe('Votre demande de crédit est acceptée. Taux d\'endettement : 27,9 % (seuil : 35 %).');
    expect(el('obtenir-decision')).toBeNull();
    expect(el('demander-explication')).toBeNull();
    http.verify();
  });

  it('CU-367 : Banque de France indisponible → « Obtenir la décision » avec le scénario choisi, puis refus et explication écrite', async () => {
    choisirScenario('credit.banque-de-france', 'INCIDENT');
    try {
      const { http, el, texte, cliquer, rafraichir } = await lue();
      await cliquer('faire-demande');
      http.expectOne(DEMANDE).flush({ ...DEMANDEE, message: 'La vérification n\'a pas pu être faite. Réessayez dans quelques minutes.' });
      await rafraichir();
      expect(texte('demande-enregistree')).toBe(
        'Votre demande de crédit a bien été enregistrée. Statut : Demandée. La vérification n\'a pas pu être faite. Réessayez dans quelques minutes.',
      );

      await cliquer('obtenir-decision');
      const relance = http.expectOne(DEMANDE);
      expect(relance.request.method).toBe('POST');
      expect(relance.request.body).toEqual({ casDeTest: 'INCIDENT' });
      relance.flush({ ...DEMANDEE, statut: 'Refusée', motif: 'Incident de paiement inscrit au fichier de la Banque de France', explicationDemandee: false });
      await rafraichir();
      expect(texte('demande-enregistree')).toBe('Votre demande de crédit est refusée. Motif : Incident de paiement inscrit au fichier de la Banque de France.');
      expect(el('obtenir-decision')).toBeNull();

      await cliquer('demander-explication');
      const explication = http.expectOne(`${DEMANDE}/explication`);
      expect(explication.request.method).toBe('POST');
      expect(explication.request.withCredentials).toBe(true);
      explication.flush({ ...DEMANDEE, statut: 'Refusée', motif: 'Incident de paiement inscrit au fichier de la Banque de France', explicationDemandee: true });
      await rafraichir();
      expect(texte('explication-deposee')).toBe('Votre explication écrite est disponible dans Mes documents.');
      expect(el('explication-deposee')!.querySelector('a')!.getAttribute('href')).toBe('/espace#documents');
      expect(el('demander-explication')).toBeNull();
      http.verify();
    } finally {
      revenirAuCasNominal();
    }
  });

  // CU-368 : offre de prêt.
  const OFFRE = {
    statut: 'Envoyée', montant: 10000, dureeMois: 60, mensualite: 193.51, tauxNominalPct: 5.5, tauxAssurancePct: 0.3, taegPct: 6.21,
    coutTotal: 1610.6, montantTotalDu: 11610.6, envoyeeLe: '2026-12-15T10:40:00+01:00', expireLe: '2026-12-30T10:40:00+01:00',
    retractation: 'Vous disposez d\'un délai de 14 jours calendaires à compter de l\'acceptation de cette offre pour renoncer à votre crédit, sans avoir à vous justifier.',
    version: '2026-12-provisoire', message: null,
  };
  const ACCEPTEE = { ...DEMANDEE, statut: 'Acceptée', tauxEndettementPct: 27.92, seuilEndettementPct: 35 };

  it('CU-368 critère 1 : offre affichée sous la décision (montant, mensualités, TAEG, coût total, rétractation)', async () => {
    const { http, el, texte, cliquer, rafraichir } = await lue();
    await cliquer('faire-demande');
    http.expectOne(DEMANDE).flush({ ...ACCEPTEE, offre: OFFRE });
    await rafraichir();
    const offre = [...el('offre-pret')!.querySelectorAll('dt')].map((dt) => `${dt.textContent} ${dt.nextElementSibling!.textContent}`).join(' | ').replace(/\s+/g, ' ')
      + texte('offre-pret')!;
    expect(offre).toContain('Mon offre de prêt');
    expect(offre).toContain('Montant du crédit 10 000,00 €');
    expect(offre).toContain('60 mois, soit 60 mensualités');
    expect(offre).toContain('Mensualité 193,51 €, assurance comprise');
    expect(offre).toContain('Taux débiteur fixe 5,50 % par an');
    expect(offre).toContain('TAEG 6,21 %');
    expect(offre).toContain('Coût total du crédit 1 610,60 €');
    expect(offre).toContain('Montant total dû 11 610,60 €');
    expect(offre).toContain('Envoyée le 15/12/2026 à 10:40');
    expect(offre).toContain('Valable jusqu\'au 30/12/2026 à 10:40');
    expect(offre).toContain('Version 2026-12-provisoire : document provisoire.');
    expect(texte('offre-retractation')).toContain('14 jours calendaires');
    expect(el('offre-document')!.querySelector('a')!.getAttribute('href')).toBe('/espace#documents');
    expect(el('offre-message')).toBeNull();
    expect(el('recevoir-offre')).toBeNull();
  });

  it('CU-368 critère 2 : offre bloquée, « en cours de vérification », sans conditions', async () => {
    const { http, texte, cliquer, rafraichir } = await lue();
    await cliquer('faire-demande');
    http.expectOne(DEMANDE).flush({
      ...ACCEPTEE,
      offre: { ...OFFRE, statut: 'Bloquée', montant: null, message: 'Votre offre est en cours de vérification par nos services.' },
    });
    await rafraichir();
    expect(texte('offre-message')).toBe('Votre offre est en cours de vérification par nos services.');
    expect(texte('offre-pret')).not.toContain('TAEG');
  });

  it('CU-368 critère 3 : offre expirée, nouvelle demande nécessaire', async () => {
    const { http, el, texte, cliquer, rafraichir } = await lue();
    await cliquer('faire-demande');
    http.expectOne(DEMANDE).flush({
      ...ACCEPTEE,
      offre: { ...OFFRE, statut: 'Expirée', message: 'Cette offre a expiré le 30/12/2026 : faites une nouvelle demande.' },
    });
    await rafraichir();
    expect(texte('offre-message')).toBe('Cette offre a expiré le 30/12/2026 : faites une nouvelle demande.');
    expect(el('offre-document')).toBeNull();
  });

  it('CU-368 : demande acceptée sans offre (avant cette version) → « Recevoir mon offre de prêt »', async () => {
    const { http, el, texte, cliquer, rafraichir } = await lue();
    await cliquer('faire-demande');
    http.expectOne(DEMANDE).flush(ACCEPTEE);
    await rafraichir();
    await cliquer('recevoir-offre');
    const envoi = http.expectOne(DEMANDE);
    expect(envoi.request.method).toBe('POST');
    envoi.flush({ ...ACCEPTEE, offre: OFFRE });
    await rafraichir();
    expect(texte('offre-pret')).toContain('Mon offre de prêt');
    expect(el('recevoir-offre')).toBeNull();
    http.verify();
  });

  // CU-369 : accepter et signer l'offre par code SMS.
  const OFFRE_URL = `${DEMANDE}/offre`;

  async function offreEnvoyee() {
    const outils = await lue();
    await outils.cliquer('faire-demande');
    outils.http.expectOne(DEMANDE).flush({ ...ACCEPTEE, offre: OFFRE });
    await outils.rafraichir();
    return outils;
  }

  it('CU-369 critère 1 : code demandé, saisi, offre acceptée avec sa date et le délai de rétractation', async () => {
    const { http, el, texte, cliquer, rafraichir } = await offreEnvoyee();
    expect(el('code-signature')).toBeNull();
    await cliquer('accepter-offre');
    const code = http.expectOne(`${OFFRE_URL}/code`);
    expect(code.request.method).toBe('POST');
    expect(code.request.withCredentials).toBe(true);
    code.flush({ ...OFFRE, codeEnvoyeLe: '2026-12-17T15:42:00+01:00' });
    await rafraichir();
    expect(el('accepter-offre')).toBeNull();

    const champ = el<HTMLInputElement>('code-signature')!;
    champ.value = '123456';
    champ.dispatchEvent(new Event('input'));
    await cliquer('signer-offre');
    const signature = http.expectOne(`${OFFRE_URL}/signature`);
    expect(signature.request.body).toEqual({ code: '123456' });
    signature.flush({ ...OFFRE, statut: 'Acceptée', accepteeLe: '2026-12-17T15:46:00+01:00' });
    await rafraichir();
    expect(texte('offre-acceptee')).toBe(
      'Votre offre est acceptée le 17/12/2026 à 15:46. Vous disposez de 14 jours calendaires pour vous rétracter.',
    );
    expect(el('signature-offre')).toBeNull();
    expect(el('accepter-offre')).toBeNull();
    http.verify();
  });

  it('CU-369 critères 2 à 4 : messages du serveur (code expiré, faux, blocage), nouveau code, erreur technique', async () => {
    const { http, texte, cliquer, rafraichir } = await offreEnvoyee();
    await cliquer('accepter-offre');
    http.expectOne(`${OFFRE_URL}/code`).flush({ ...OFFRE, codeEnvoyeLe: '2026-12-17T15:42:00+01:00' });
    await rafraichir();

    for (const [statut, message] of [
      [410, 'Code expiré, demandez-en un nouveau.'],
      [400, 'Code incorrect : vérifiez-le ou demandez un nouveau code.'],
      [423, 'Trois codes erronés : la signature est bloquée jusqu\'à 16 h 12.'],
    ] as const) {
      await cliquer('signer-offre');
      http.expectOne(`${OFFRE_URL}/signature`).flush({ message }, { status: statut, statusText: 'Refus' });
      await rafraichir();
      expect(texte('erreur-signature')).toBe(message);
    }

    await cliquer('nouveau-code-offre');
    http.expectOne(`${OFFRE_URL}/code`).flush({}, { status: 500, statusText: 'Erreur' });
    await rafraichir();
    expect(texte('erreur-signature')).toBe(SIGNATURE_IMPOSSIBLE);
    await cliquer('nouveau-code-offre');
    http.expectOne(`${OFFRE_URL}/code`).flush({ ...OFFRE, codeEnvoyeLe: '2026-12-17T15:50:00+01:00' });
    await rafraichir();
    expect(texte('erreur-signature')).toBeUndefined();
    http.verify();
  });

  it('CU-369 : pas de signature pour une offre expirée ou bloquée', async () => {
    const { http, el, cliquer, rafraichir } = await lue();
    await cliquer('faire-demande');
    http.expectOne(DEMANDE).flush({ ...ACCEPTEE, offre: { ...OFFRE, statut: 'Expirée', message: 'Cette offre a expiré le 30/12/2026 : faites une nouvelle demande.' } });
    await rafraichir();
    expect(el('accepter-offre')).toBeNull();
    expect(el('signature-offre')).toBeNull();
  });

  it('CU-367 : taux non calculé', async () => {
    const { http, texte, cliquer, rafraichir } = await lue();
    await cliquer('faire-demande');
    http.expectOne(DEMANDE).flush({ ...DEMANDEE, statut: 'Acceptée', tauxEndettementPct: null, seuilEndettementPct: 35.5 });
    await rafraichir();
    expect(texte('demande-enregistree')).toContain('Taux d\'endettement : non calculé (seuil : 35,5 %).');
  });

  it('refus du serveur : message affiché, la case reste décochée', async () => {
    const { el, texte, cliquer, repondre } = await ouvrir();
    await cliquer('lire-fiche');
    await repondre(URL, {}, 500);
    expect(texte('erreur-fiche')).toBe('La fiche d’information n’a pas pu être ouverte. Réessayez.');

    await cliquer('lire-fiche');
    await repondre(URL, FICHE);
    expect(el('erreur-fiche')).toBeNull();
    await cliquer('case-fiche');
    await repondre(`${URL}/lue`, { message: 'Ouvrez la fiche d\'information avant de cocher la case.' }, 409);
    expect(texte('erreur-fiche')).toBe('Ouvrez la fiche d\'information avant de cocher la case.');
    expect(el<HTMLButtonElement>('faire-demande')!.disabled).toBe(true);

    await cliquer('case-fiche');
    await repondre(`${URL}/lue`, {}, 500);
    expect(texte('erreur-fiche')).toBe('La case n’a pas pu être enregistrée. Réessayez.');
  });

  it('date et heure de Paris', () => {
    expect(dateHeure('2026-07-01T08:05:00Z')).toBe('01/07/2026 à 10:05');
  });
});
