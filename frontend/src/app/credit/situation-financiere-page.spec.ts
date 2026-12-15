import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import { routes } from '../app.routes';
import { MONTANT_INVALIDE, REVENUS_MANQUANTS, SituationFinancierePage } from './situation-financiere-page';

const URL = '/api/backend/situation-financiere';
const VIDE = { revenusNets: null, loyerOuCreditImmobilier: null, creditsEnCours: null, declareeLe: null, aJour: false, message: null };
const DECLAREE = {
  revenusNets: 2500, loyerOuCreditImmobilier: 700, creditsEnCours: 150.5, declareeLe: '2026-03-02T10:00:00+01:00', aJour: true, message: null,
};
const A_VERIFIER = 'Ces montants datent de plus de 12 mois : vérifiez-les et validez.';

async function ouvrir(etat: object = VIDE, statut = 200, parametres: Record<string, string> = { montant: '10000', duree: '60' }) {
  TestBed.configureTestingModule({
    imports: [SituationFinancierePage],
    providers: [
      provideHttpClient(),
      provideHttpClientTesting(),
      provideRouter([]),
      { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap(parametres) } } },
    ],
  });
  const fixture = TestBed.createComponent(SituationFinancierePage);
  const http = TestBed.inject(HttpTestingController);
  const navigation = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
  const page = fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  await rafraichir();
  const chargement = http.expectOne(URL);
  expect(chargement.request.withCredentials).toBe(true);
  chargement.flush(etat, statut === 200 ? undefined : { status: statut, statusText: 'Refus' });
  await rafraichir();
  const texte = (selecteur: string) => page.querySelector(selecteur)?.textContent?.replace(/\s+/g, ' ').trim();
  const champ = (cle: string) => page.querySelector<HTMLInputElement>(`[data-test="saisie-${cle}"]`)!;
  const valider = async (revenus: string, loyer: string, credits: string) => {
    for (const [cle, valeur] of [['revenusNets', revenus], ['loyerOuCreditImmobilier', loyer], ['creditsEnCours', credits]]) {
      champ(cle).value = valeur;
      champ(cle).dispatchEvent(new Event('input'));
    }
    page.querySelector('[data-test="formulaire"]')!.dispatchEvent(new Event('submit'));
    await rafraichir();
  };
  const repondre = async (corps: object, statut = 200) => {
    const r = http.expectOne((req) => req.url === URL && req.method === 'PUT');
    r.flush(corps, statut === 200 ? undefined : { status: statut, statusText: 'Refus' });
    await rafraichir();
    return r.request;
  };
  return { page, http, rafraichir, texte, champ, valider, repondre, navigation };
}

// CU-363 : déclarer ses revenus et ses charges.
describe('Ma situation financière', () => {
  it('première déclaration : formulaire vide, sans date ni message', async () => {
    const { page, champ } = await ouvrir();
    expect(champ('revenusNets').value).toBe('');
    expect(page.querySelector('[data-test="date"]')).toBeNull();
    expect(page.querySelector('[data-test="a-verifier"]')).toBeNull();
  });

  it('critère 1 : montants pré-remplis avec la date de leur dernière déclaration', async () => {
    const { page, champ, texte } = await ouvrir(DECLAREE);
    expect(champ('revenusNets').value).toBe('2500,00');
    expect(champ('loyerOuCreditImmobilier').value).toBe('700,00');
    expect(champ('creditsEnCours').value).toBe('150,50');
    expect(texte('[data-test="date"]')).toBe('Montants déclarés le 02/03/2026.');
    expect(page.querySelector('[data-test="a-verifier"]')).toBeNull();
  });

  it('plus de 12 mois (BA) : montants pré-remplis avec le message à vérifier', async () => {
    const { champ, texte } = await ouvrir({ ...DECLAREE, aJour: false, message: A_VERIFIER });
    expect(champ('revenusNets').value).toBe('2500,00');
    expect(texte('[data-test="a-verifier"]')).toBe(A_VERIFIER);
  });

  it('critère 2 : les nouveaux montants sont envoyés, puis retour au simulateur avec le montant et la durée', async () => {
    const { http, valider, repondre, navigation } = await ouvrir(DECLAREE);
    await valider('3 000', '0', '89,90');
    const requete = await repondre({ ...DECLAREE, revenusNets: 3000, loyerOuCreditImmobilier: 0, creditsEnCours: 89.9 });
    expect(requete.body).toEqual({ revenusNets: 3000, loyerOuCreditImmobilier: 0, creditsEnCours: 89.9 });
    expect(requete.withCredentials).toBe(true);
    expect(navigation).toHaveBeenCalledWith(['/simulateur-credit'], { queryParams: { montant: '10000', duree: '60' } });
    http.verify();
  });

  it('critère 3 : un revenu à 0 € (ou vide) affiche « Indiquez vos revenus mensuels », sans appel au serveur', async () => {
    const { page, http, texte, valider } = await ouvrir();
    await valider('0', '0', '0');
    expect(texte('[data-test="erreur-revenusNets"]')).toBe(REVENUS_MANQUANTS);
    expect(page.querySelector('[data-test="saisie-revenusNets"]')!.getAttribute('aria-invalid')).toBe('true');
    await valider('', '0', '0');
    expect(texte('[data-test="erreur-revenusNets"]')).toBe(REVENUS_MANQUANTS);
    http.verify();
  });

  it('montants invalides : texte, négatif, plus de deux décimales ou au-delà de 1 000 000 €', async () => {
    const { http, texte, valider } = await ouvrir();
    await valider('abc', '-1', '12,345');
    expect(texte('[data-test="erreur-revenusNets"]')).toBe(MONTANT_INVALIDE);
    expect(texte('[data-test="erreur-loyerOuCreditImmobilier"]')).toBe(MONTANT_INVALIDE);
    expect(texte('[data-test="erreur-creditsEnCours"]')).toBe(MONTANT_INVALIDE);
    await valider('1000000,01', '', '0');
    expect(texte('[data-test="erreur-revenusNets"]')).toBe(MONTANT_INVALIDE);
    expect(texte('[data-test="erreur-loyerOuCreditImmobilier"]')).toBe(MONTANT_INVALIDE);
    http.verify();
  });

  it('refus du serveur : erreurs par champ, ou message général', async () => {
    const { texte, valider, repondre, navigation } = await ouvrir();
    await valider('2500', '700', '0');
    await repondre({ message: 'Vérifiez', champs: { revenusNets: REVENUS_MANQUANTS } }, 400);
    expect(texte('[data-test="erreur-revenusNets"]')).toBe(REVENUS_MANQUANTS);

    await valider('2500', '700', '0');
    await repondre({}, 500);
    expect(texte('[data-test="erreur-page"]')).toBe('Vos montants n’ont pas pu être enregistrés. Réessayez.');
    expect(navigation).not.toHaveBeenCalled();
  });

  it('sans simulation en cours : « Revenir au simulateur » sans paramètres', async () => {
    const { page } = await ouvrir(VIDE, 200, {});
    expect(page.querySelector('[data-test="annuler"]')!.getAttribute('href')).toBe('/simulateur-credit');
  });

  it('fonctionnalité indisponible puis « Réessayer »', async () => {
    const { page, http, rafraichir, texte } = await ouvrir({ message: 'Le simulateur de crédit sera bientôt disponible.' }, 409);
    expect(texte('[data-test="erreur-page"]')).toBe('Le simulateur de crédit sera bientôt disponible.');
    page.querySelector<HTMLElement>('[data-test="reessayer"]')!.click();
    await rafraichir();
    http.expectOne(URL).flush({}, { status: 500, statusText: 'Erreur' });
    await rafraichir();
    expect(texte('[data-test="erreur-page"]')).toBe('Votre situation financière n’a pas pu être chargée. Réessayez.');
  });

  it('page de la rubrique Simulateurs, sous « Simuler un crédit »', () => {
    const espace = routes.find((r) => r.children?.some((c) => c.path === 'situation-financiere'));
    const route = espace!.children!.find((c) => c.path === 'situation-financiere')!;
    expect(route.data?.['ariane']).toEqual(expect.objectContaining({ rubrique: 'Simulateurs', page: 'Ma situation financière' }));
  });
});
