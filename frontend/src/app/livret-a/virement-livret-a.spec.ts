import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { PreparationVirement, VirementLivretA } from './livret-a';
import { VIREMENT_IMPOSSIBLE, VirementLivretAComponent } from './virement-livret-a';

const BASE = '/api/backend/livret-a/virements';
const PREPARATION: PreparationVirement = {
  compteDebite: 'FR76 •••• •••• 0105', soldeDisponibleCentimes: 124050, versableCentimes: 2285000, minimumCentimes: 1000, plafondAtteint: false,
};
const EN_ATTENTE: VirementLivretA = {
  id: 9, statut: 'EN_ATTENTE', compteDebite: 'FR76 •••• •••• 0105', montantCentimes: 15050, nouveauSoldeCentimes: 25050,
  codeEnvoyeLe: '2026-12-15T10:00:00Z', effectueLe: null, interetsAPartirDu: '2027-01-01',
  information: 'Ce versement rapporte des intérêts à partir du 1er janvier 2027.',
};
const EFFECTUE: VirementLivretA = { ...EN_ATTENTE, statut: 'EFFECTUE', codeEnvoyeLe: null, effectueLe: '2026-12-15T10:02:00Z' };

async function ouvrir(plafondAtteint = false) {
  TestBed.configureTestingModule({ imports: [VirementLivretAComponent], providers: [provideHttpClient(), provideHttpClientTesting()] });
  const fixture = TestBed.createComponent(VirementLivretAComponent);
  fixture.componentRef.setInput('plafondAtteint', plafondAtteint);
  const effectues: VirementLivretA[] = [];
  fixture.componentInstance.effectue.subscribe((v) => effectues.push(v));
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
  const saisir = async (test: string, valeur: string) => {
    const champ = el<HTMLInputElement>(test)!;
    champ.value = valeur;
    champ.dispatchEvent(new Event('input'));
    await rafraichir();
  };
  const repondre = async (url: string, methode: string, corps: object | null, statut = 200) => {
    const r = http.expectOne(url);
    expect(r.request.method).toBe(methode);
    expect(r.request.withCredentials).toBe(true);
    r.flush(corps, statut === 200 ? undefined : { status: statut, statusText: 'Refus' });
    await rafraichir();
    return r.request;
  };
  return { http, el, texte, cliquer, saisir, repondre, effectues };
}

describe('Virement sur mon Livret A (CU-41)', () => {
  it('compte courant proposé, montant, code SMS, puis récapitulatif', async () => {
    const { http, el, texte, cliquer, saisir, repondre, effectues } = await ouvrir();
    expect(texte('ouvrir-virement')).toBe('Faire un virement sur mon Livret A');
    await cliquer('ouvrir-virement');
    await repondre(`${BASE}/preparation`, 'GET', PREPARATION);
    expect(texte('compte-debite')).toContain('Compte débité : compte courant FR76 •••• •••• 0105');
    expect(texte('compte-debite')).toContain('Solde disponible : 1 240,50 €');
    expect(texte('aide-montant')).toBe('Minimum 10,00 € · vous pouvez encore verser 22 850,00 €.');

    await saisir('montant', '150,50');
    await cliquer('valider-virement');
    const demande = await repondre(BASE, 'POST', EN_ATTENTE);
    expect(demande.body).toEqual({ montant: '150,50' });
    expect(texte('virement-en-attente')).toContain('Virement de 150,50 € depuis votre compte courant FR76 •••• •••• 0105.');
    expect(texte('virement-en-attente')).toContain('Nouveau solde prévu de votre Livret A : 250,50 €.');

    await cliquer('nouveau-code');
    await repondre(`${BASE}/9/code`, 'POST', EN_ATTENTE);

    await saisir('code', '123456');
    await cliquer('confirmer-virement');
    const confirmation = await repondre(`${BASE}/9/confirmation`, 'POST', EFFECTUE);
    expect(confirmation.body).toEqual({ code: '123456' });
    const recap = texte('recap-virement')!;
    expect(recap).toContain('Votre virement est effectué');
    expect(recap).toContain('Compte courant FR76 •••• •••• 0105');
    expect(recap).toContain('150,50 €');
    expect(recap).toContain('15/12/2026 à 11:02');
    expect(recap).toContain('250,50 €');
    expect(texte('info-interets')).toBe('Ce versement rapporte des intérêts à partir du 1er janvier 2027.');
    expect(effectues).toEqual([EFFECTUE]);
    expect(texte('ouvrir-virement')).toBe('Faire un autre virement');
    expect(el('code')).toBeNull();
    http.verify();
  });

  it('refus du serveur affichés (montant, code faux, blocage), erreur technique, annulation', async () => {
    const { http, el, texte, cliquer, saisir, repondre, effectues } = await ouvrir();
    await cliquer('ouvrir-virement');
    await repondre(`${BASE}/preparation`, 'GET', PREPARATION);
    await saisir('montant', '5');
    await cliquer('valider-virement');
    await repondre(BASE, 'POST', { message: 'Le montant minimum d\'un versement est de 10 €', termine: false }, 400);
    expect(texte('erreur-virement')).toBe('Le montant minimum d\'un versement est de 10 €');
    expect(el('montant')).not.toBeNull();

    await saisir('montant', '100');
    await cliquer('valider-virement');
    await repondre(BASE, 'POST', EN_ATTENTE);
    expect(el('erreur-virement')).toBeNull();
    await saisir('code', '000000');
    await cliquer('confirmer-virement');
    await repondre(`${BASE}/9/confirmation`, 'POST', { message: 'Code incorrect : vérifiez-le ou demandez un nouveau code.', termine: false }, 400);
    expect(texte('erreur-virement')).toBe('Code incorrect : vérifiez-le ou demandez un nouveau code.');
    await cliquer('confirmer-virement');
    await repondre(`${BASE}/9/confirmation`, 'POST', { message: 'Trois codes erronés : les virements sur votre Livret A sont bloqués jusqu\'à 11 h 36.' }, 423);
    expect(texte('erreur-virement')).toContain('bloqués jusqu\'à 11 h 36');
    await cliquer('nouveau-code');
    await repondre(`${BASE}/9/code`, 'POST', {}, 500);
    expect(texte('erreur-virement')).toBe(VIREMENT_IMPOSSIBLE);
    expect(effectues).toEqual([]);

    await cliquer('annuler-virement');
    expect(el('erreur-virement')).toBeNull();
    expect(el('ouvrir-virement')).not.toBeNull();
    await cliquer('ouvrir-virement');
    await repondre(`${BASE}/preparation`, 'GET', PREPARATION);
    expect(el<HTMLInputElement>('montant')!.value).toBe('');
    await cliquer('annuler-virement');
    expect(el('montant')).toBeNull();
    http.verify();
  });

  it('plafond atteint : pas de bouton', async () => {
    const { el, http } = await ouvrir(true);
    expect(el('ouvrir-virement')).toBeNull();
    http.verify();
  });
});
