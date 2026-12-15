import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { DEMANDE_BIENTOT, FicheCreditComponent, dateHeure } from './fiche-credit';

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
  TestBed.configureTestingModule({ imports: [FicheCreditComponent], providers: [provideHttpClient(), provideHttpClientTesting()] });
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

  it('critère 2 : case cochée → « Faire une demande » actif ; au clic, demande bientôt disponible (CU-366)', async () => {
    const { el, texte, cliquer, repondre } = await ouvrir();
    await cliquer('lire-fiche');
    await repondre(URL, FICHE);
    await cliquer('case-fiche');
    await repondre(`${URL}/lue`, { ...FICHE, lue: true });

    expect(el<HTMLInputElement>('case-fiche')!.checked).toBe(true);
    expect(el<HTMLInputElement>('case-fiche')!.disabled).toBe(true);
    expect(el<HTMLButtonElement>('faire-demande')!.disabled).toBe(false);
    expect(el('demande-bientot')).toBeNull();
    await cliquer('faire-demande');
    expect(texte('demande-bientot')).toBe(DEMANDE_BIENTOT);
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
