import { Type } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AssurancesImmobilierTest } from './assurances-immobilier-test';
import { AssureurSimule } from './assureur-simule';

const BASE = '/api/backend/test';
const LE = '2026-12-25T10:00:00+01:00';
const GARANTIES = [{ code: 'DECES', libelle: 'Décès', explication: '' }, { code: 'INVALIDITE', libelle: 'Invalidité', explication: '' }];
const ATTENTE = { numero: 31, dossier: 7, etat: 'EN_ATTENTE', garanties: GARANTIES, le: LE };
const ETUDE = { ...ATTENTE, numero: 32, etat: 'EN_ETUDE' };

function ouvrir<T>(composant: Type<T>) {
  TestBed.configureTestingModule({ imports: [composant], providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
  const fixture = TestBed.createComponent(composant);
  const http = TestBed.inject(HttpTestingController);
  const page = fixture.nativeElement as HTMLElement;
  fixture.detectChanges();
  const el = <E extends HTMLElement>(nom: string) => page.querySelector<E>(`[data-test="${nom}"]`)!;
  const repondre = (methode: string, chemin: string, corps: object, statut = 200) => {
    const appel = http.expectOne((r) => r.method === methode && r.url === `${BASE}/${chemin}`);
    expect(appel.request.withCredentials).toBe(true);
    appel.flush(corps, statut === 200 ? undefined : { status: statut, statusText: 'Refus' });
    fixture.detectChanges();
    return appel.request;
  };
  const lire = (chemin: string, corps: object, statut = 200) => {
    page.querySelector<HTMLInputElement>('[name="identifiant-cliente"]')!.value = '12345678';
    page.querySelector('form')!.dispatchEvent(new Event('submit'));
    expect(repondre('GET', chemin, corps, statut).params.get('identifiant')).toBe('12345678');
  };
  return { page, el, lire, repondre, rafraichir: () => fixture.detectChanges(), texte: (s: string) => page.querySelector(s)?.textContent?.trim() };
}

// CU-619 partie 2.
describe('Outils de recette : assurances du prêt immobilier (CU-619)', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('prochaine réponse de l’assureur : prix demandé avec des conditions, refus du serveur affiché', () => {
    const { page, el, lire, repondre, rafraichir, texte } = ouvrir(AssureurSimule);
    lire('assureur', { reponse: 'ACCEPTEE', nouveauTarif: null });
    expect(page.querySelector<HTMLInputElement>('input:checked')!.value).toBe('ACCEPTEE');
    const prix = el<HTMLInputElement>('nouveau-prix');
    expect(prix.closest('label')!.hidden).toBe(true);
    page.querySelector('input[value="AVEC_CONDITIONS"]')!.dispatchEvent(new Event('change'));
    rafraichir();
    expect(prix.closest('label')!.hidden).toBe(false);
    const envoyer = () => el('reponses-assureur').dispatchEvent(new Event('submit'));
    envoyer();
    expect(repondre('PUT', 'assureur', { message: 'Indiquez le nouveau prix.' }, 400).body).toEqual({ identifiant: '12345678', reponse: 'AVEC_CONDITIONS', nouveauTarif: null });
    expect(texte('[role="alert"]')).toBe('Indiquez le nouveau prix.');
    prix.value = '0,45';
    envoyer();
    expect(repondre('PUT', 'assureur', { reponse: 'AVEC_CONDITIONS', nouveauTarif: 0.45 }).body.nouveauTarif).toBe(0.45);
    expect(texte('[role="status"]')).toBe('Choix enregistré pour la prochaine demande.');
    lire('assureur', { message: 'Aucune cliente.' }, 404);
    expect(texte('[role="alert"]')).toBe('Aucune cliente.');
  });

  it('demande en attente : acceptée, refusée ou avec un nouveau prix', () => {
    const { el, lire, repondre, texte } = ouvrir(AssurancesImmobilierTest);
    lire('assurances-immobilier', [ATTENTE]);
    expect(texte('h2')).toBe('Dossier n° 7 : demande en attente de l’assureur');
    const url = 'assurances-immobilier/31/reponse';
    el<HTMLInputElement>('prix-31').value = '0,45';
    el('conditions-31').click();
    expect(repondre('POST', url, { message: 'Ce choix n’est plus celui en cours.' }, 409).body).toEqual({ identifiant: '12345678', reponse: 'AVEC_CONDITIONS', nouveauTarif: 0.45 });
    expect(texte('[role="alert"]')).toContain('plus celui en cours');
    el('refuser-31').click();
    expect(repondre('POST', url, [ATTENTE]).body.reponse).toBe('REFUSEE');
    el('accepter-31').click();
    expect(repondre('POST', url, []).body.reponse).toBe('ACCEPTEE');
    expect(texte('[role="status"]')).toContain('Un e-mail est envoyé');
    expect(el('aucune')).not.toBeNull();
  });

  it('contrat en étude : refus avec garanties et texte, message sans garantie, puis accord', () => {
    const { page, el, lire, repondre, texte } = ouvrir(AssurancesImmobilierTest);
    lire('assurances-immobilier', [ETUDE]);
    expect(page.textContent).toContain('N’écrivez aucune information de santé');
    const url = 'assurances-immobilier/32/contrat';
    const refuser = () => el('refuser-32').dispatchEvent(new Event('submit'));
    refuser();
    expect(repondre('POST', url, { message: 'Choisissez au moins une garantie manquante.' }, 400).body).toEqual({ identifiant: '12345678', accepte: false, garanties: [], texte: '' });
    expect(texte('[role="alert"]')).toContain('au moins une garantie');
    page.querySelector<HTMLInputElement>('input[value="INVALIDITE"]')!.checked = true;
    page.querySelector('textarea')!.value = 'Garantie absente';
    refuser();
    const corps = repondre('POST', url, [ETUDE]).body;
    expect([corps.garanties, corps.texte]).toEqual([['INVALIDITE'], 'Garantie absente']);
    el('accepter-32').click();
    expect(repondre('POST', url, []).body.accepte).toBe(true);
    lire('assurances-immobilier', { message: 'Aucune cliente.' }, 404);
    expect(texte('[role="alert"]')).toBe('Aucune cliente.');
  });
});
