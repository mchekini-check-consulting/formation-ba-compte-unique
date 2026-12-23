import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { getDocument } from 'pdfjs-dist/legacy/build/pdf.mjs';
import { montant } from '../suivi/suivi';
import { TAILLE_MAX, TROP_FLOU } from './avis-imposition';
import { SituationFiscale } from './fiscalite';
import { ImportAvis } from './import-avis';
import { Bibliotheques, MotOcr } from './lecture-avis';

// CU-545 (PER-26) : carte « Importer mon avis d'imposition (PDF) », avec les avis FICTIFS de la recette lus par le vrai
// PDF.js (version Node) ; l'OCR est remplacé par une doublure (le vrai est vérifié par les tests de bout en bout).
const URL = '/api/backend/situation-fiscale';
const MODULE_FS = 'node:fs';
const DOSSIER = '../backend/src/main/resources/avis-fictifs/';

const BAREMES: Record<number, { debutEuros: number; taux: number }[]> = {
  2025: [{ debutEuros: 0, taux: 0 }, { debutEuros: 11601, taux: 11 }, { debutEuros: 29580, taux: 30 }, { debutEuros: 84578, taux: 41 }, { debutEuros: 181918, taux: 45 }],
  2024: [{ debutEuros: 0, taux: 0 }, { debutEuros: 11498, taux: 11 }, { debutEuros: 29316, taux: 30 }, { debutEuros: 83824, taux: 41 }, { debutEuros: 180295, taux: 45 }],
};

async function octets(fichier: string): Promise<Uint8Array<ArrayBuffer>> {
  const fs = (await import(/* @vite-ignore */ MODULE_FS)) as { readFileSync(chemin: string): Uint8Array };
  return new Uint8Array(fs.readFileSync(DOSSIER + fichier));
}

/** Texte lu par la doublure d'OCR (avis scanné fictif), avec les étapes de progression. */
const TEXTE_OCR = [
  "AVIS D'IMPOT 2026 SUR LES REVENUS DE L'ANNEE 2025",
  'IMPOT SUR LE REVENU',
  'Nombre de parts 1,00',
  'Revenu fiscal de reference 30 100 €',
  'Revenu net imposable 27 500 €',
  'Plafond non utilise pour les revenus de 2023 | 700 €',
  'Plafond calcule sur les revenus de 2025 | 3 250 €',
  'PLAFOND POUR LES COTISATIONS VERSEES EN 2026 | 3 950 €',
].join('\n');

/** Mots lus par la doublure d'OCR : une ligne par ligne de texte, mots sûrs et proches les uns des autres. */
const mots = (texte: string): MotOcr[][] =>
  texte.split('\n').map((l) => l.split(' ').map((m, i) => ({ texte: m, confiance: 96, x0: i * 100, x1: i * 100 + 90, hauteur: 30 })));

interface SuiviOcr {
  pages: number[];
  lu: boolean;
  /** Texte rendu par la doublure d'OCR (avis scanné fictif par défaut). */
  texte?: string;
}

function bibliotheques(ocr: SuiviOcr = { pages: [], lu: false }): Bibliotheques {
  return {
    async ouvrirPdf(data) {
      const tache = getDocument({ data, verbosity: 0 });
      const doc = await tache.promise;
      return {
        numPages: doc.numPages,
        getPage: async (n) => {
          const page = await doc.getPage(n);
          return {
            getTextContent: () => page.getTextContent(),
            getViewport: () => ({ width: 10, height: 10 }),
            render: () => ({ promise: Promise.resolve() }),
          };
        },
        fermer: () => tache.destroy(),
      };
    },
    async creerOcr(progression) {
      return {
        async lire() {
          progression(0.5);
          ocr.pages.push(1);
          return mots(ocr.texte ?? TEXTE_OCR);
        },
        async arreter() {
          ocr.lu = true;
        },
      };
    },
  };
}

function situation(modif: Partial<SituationFiscale> = {}): SituationFiscale {
  return {
    enVigueur: { plafondEuros: 4710, anneePlafond: 2026, tmi: 30, saisieLe: '2026-12-11T10:00:00+01:00', origine: 'AVIS_IMPOSITION', methode: 'TEXTE' },
    historique: [], annee: 2026, annees: [2026], versements: [], totalDeductible: 0, plafondRestant: 4710, economieEstimee: 0, message: null,
    information: 'estimation', apres70Ans: false, ...modif,
  };
}

async function ouvrir(ocr?: SuiviOcr) {
  TestBed.configureTestingModule({ imports: [ImportAvis], providers: [provideHttpClient(), provideHttpClientTesting()] });
  const fixture = TestBed.createComponent(ImportAvis);
  fixture.componentRef.setInput('anneeEnCours', 2026);
  fixture.componentRef.setInput('bibliotheques', bibliotheques(ocr));
  const enregistres: SituationFiscale[] = [];
  fixture.componentInstance.enregistre.subscribe((s) => enregistres.push(s));
  const http = TestBed.inject(HttpTestingController);
  const page = fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  await rafraichir();
  return { http, page, rafraichir, fixture, enregistres };
}

const element = <T extends HTMLElement = HTMLElement>(page: HTMLElement, test: string) => page.querySelector<T>(`[data-test="${test}"]`);
const texte = (page: HTMLElement, test: string) => element(page, test)?.textContent?.replace(/[ \t\n]+/g, ' ').trim();

async function attendre(condition: () => boolean, diagnostic: () => string = () => ''): Promise<void> {
  // La condition n'est évaluée qu'une fois par tour : http.match() retire la requête trouvée.
  for (let i = 0; i < 1000; i++) {
    if (condition()) {
      return;
    }
    await new Promise((r) => setTimeout(r, 10));
  }
  expect.fail(diagnostic());
}

async function deposer(o: Awaited<ReturnType<typeof ouvrir>>, fichier: File): Promise<void> {
  const champ = element<HTMLInputElement>(o.page, 'fichier-avis')!;
  Object.defineProperty(champ, 'files', { value: [fichier], configurable: true });
  champ.dispatchEvent(new Event('change'));
}

/** Dépose un avis fictif, répond au barème de l'année de ses revenus, attend la confirmation. */
async function lu(o: Awaited<ReturnType<typeof ouvrir>>, fichier: string, anneeRevenus: number | null = 2025) {
  await deposer(o, new File([await octets(fichier)], fichier, { type: 'application/pdf' }));
  if (anneeRevenus !== null) {
    let demande: TestRequest[] = [];
    await attendre(() => (demande = o.http.match(`${URL}/bareme/${anneeRevenus}`)).length === 1, () => {
      o.fixture.detectChanges();
      return o.page.textContent ?? '';
    });
    expect(demande[0].request.withCredentials).toBe(true);
    const bareme = BAREMES[anneeRevenus];
    if (bareme) {
      demande[0].flush(bareme);
    } else {
      demande[0].flush({ message: 'Barème indisponible' }, { status: 404, statusText: 'Not Found' });
    }
  }
  await attendre(() => {
    o.fixture.detectChanges();
    return !!element(o.page, 'confirmation-avis') || !!element(o.page, 'refus-avis');
  });
  await o.rafraichir();
}

function saisir(champ: HTMLInputElement, valeur: string) {
  champ.value = valeur;
  champ.dispatchEvent(new Event('input'));
}

describe('ImportAvis (CU-545, PER-26)', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('scénario 1 : plafond, année et TMI (barème 2025) proposés, modifiables, en moins de 5 secondes ; rien d’enregistré', async () => {
    const o = await ouvrir();
    const debut = performance.now();
    await lu(o, 'avis-fictif-personne-seule-2025.pdf');
    expect(performance.now() - debut).toBeLessThan(5000);
    expect(element<HTMLInputElement>(o.page, 'plafond-avis')!.value).toBe('4710');
    expect(element<HTMLInputElement>(o.page, 'annee-avis')!.value).toBe('2026');
    expect(element<HTMLSelectElement>(o.page, 'tmi-avis')!.value).toBe('30');
    expect(texte(o.page, 'tmi-estimee')).toContain('revenus 2025');
    expect(element(o.page, 'lu-sur-image')).toBeNull();
    expect(element(o.page, 'annee-passee')).toBeNull();
    expect(o.enregistres).toEqual([]);
  });

  it('scénario 2 : « Enregistrer » envoie plafond, année, TMI et méthode seulement ; 3 000 € envisagés : 900 € ; montant jamais envoyé', async () => {
    const o = await ouvrir();
    await lu(o, 'avis-fictif-personne-seule-2025.pdf');
    element(o.page, 'enregistrer-avis')!.click();
    const envoi = o.http.expectOne(`${URL}/avis`);
    expect(envoi.request.method).toBe('POST');
    expect(envoi.request.body).toEqual({ plafondEuros: '4710', anneePlafond: 2026, tmi: 30, methode: 'TEXTE' });
    envoi.flush(situation());
    await o.rafraichir();
    expect(o.enregistres.length).toBe(1);
    expect(texte(o.page, 'aide-plafond-restant')).toBe(montant(4710));
    expect(texte(o.page, 'economie-avis')).toBe(`Économie d’impôt maximale estimée : ${montant(1413)}`);
    saisir(element<HTMLInputElement>(o.page, 'montant-envisage')!, '3 000');
    await o.rafraichir();
    expect(texte(o.page, 'economie-avis')).toBe(`Économie d’impôt estimée : ${montant(900)}`);
    expect(texte(o.page, 'mention-estimation')).toContain('Estimation');
    // Après l'enregistrement, plus aucune valeur de l'avis n'est gardée par la carte.
    expect(element(o.page, 'plafond-avis')).toBeNull();
  });

  it('scénario 3 : avis de couple : choix déclarant 1 / 2 obligatoire avant d’enregistrer', async () => {
    const o = await ouvrir();
    await lu(o, 'avis-fictif-couple-2025.pdf');
    const bouton = element<HTMLButtonElement>(o.page, 'enregistrer-avis')!;
    expect(bouton.disabled).toBe(true);
    expect(texte(o.page, 'declarant-a-choisir')).toBe('Choisissez « déclarant 1 » ou « déclarant 2 » avant d’enregistrer.');
    expect(texte(o.page, 'choix-declarant')).toContain(`Déclarant 1 : ${montant(6180)}`);
    expect(element<HTMLInputElement>(o.page, 'plafond-avis')!.value).toBe('');
    // Les deux plafonds ont été lus : pas de « Plafond introuvable », même avant le choix du déclarant.
    expect(element(o.page, 'plafond-introuvable')).toBeNull();
    element<HTMLInputElement>(o.page, 'declarant-2')!.dispatchEvent(new Event('change'));
    await o.rafraichir();
    expect(element<HTMLInputElement>(o.page, 'plafond-avis')!.value).toBe('4390');
    expect(bouton.disabled).toBe(false);
    bouton.click();
    const envoi = o.http.expectOne(`${URL}/avis`);
    expect(envoi.request.body.plafondEuros).toBe('4390');
    envoi.flush(situation());
    await o.rafraichir();
  });

  it('scénario 4 : avis scanné : OCR avec progression, mention « Lu sur une image », méthode OCR', async () => {
    const ocr = { pages: [] as number[], lu: false };
    const o = await ouvrir(ocr);
    await deposer(o, new File([await octets('avis-fictif-scanne-2025.pdf')], 'scan.pdf', { type: 'application/pdf' }));
    let demande: TestRequest[] = [];
    await attendre(() => (demande = o.http.match(`${URL}/bareme/2025`)).length === 1);
    o.fixture.detectChanges();
    expect(texte(o.page, 'lecture')).toBe('Lecture de l’image de votre avis…');
    expect(element<HTMLProgressElement>(o.page, 'progression')!.value).toBe(100);
    demande[0].flush(BAREMES[2025]);
    await attendre(() => {
      o.fixture.detectChanges();
      return !!element(o.page, 'confirmation-avis');
    });
    expect(ocr).toEqual({ pages: [1], lu: true });
    expect(texte(o.page, 'lu-sur-image')).toBe('Lu sur une image : vérifiez chaque valeur');
    expect(element<HTMLInputElement>(o.page, 'plafond-avis')!.value).toBe('3950');
    expect(element<HTMLSelectElement>(o.page, 'tmi-avis')!.value).toBe('11');
    element(o.page, 'enregistrer-avis')!.click();
    const envoi = o.http.expectOne(`${URL}/avis`);
    expect(envoi.request.body.methode).toBe('OCR');
    envoi.flush(situation());
    await o.rafraichir();
  });

  /** Dépose l'avis scanné fictif dont l'OCR (doublure) rend ce texte ; attend la confirmation ou le refus. */
  async function scanne(texteLu: string, anneeRevenus: number | null) {
    const o = await ouvrir({ pages: [], lu: false, texte: texteLu });
    await deposer(o, new File([await octets('avis-fictif-scanne-flou-moyen-2025.pdf')], 'scan.pdf', { type: 'application/pdf' }));
    if (anneeRevenus !== null) {
      let demande: TestRequest[] = [];
      await attendre(() => {
        demande = o.http.match(`${URL}/bareme/${anneeRevenus}`);
        return demande.length === 1;
      });
      demande[0].flush(BAREMES[anneeRevenus]);
    }
    await attendre(() => {
      o.fixture.detectChanges();
      return !!element(o.page, 'confirmation-avis') || !!element(o.page, 'refus-avis');
    });
    await o.rafraichir();
    return o;
  }

  it('recette dev, avis flou : total différent de la somme du détail (3 050 €) : plafond vide, « Plafond illisible »', async () => {
    const o = await scanne(TEXTE_OCR.replace('2026 | 3 950 €', '2026 | 3 050 €'), 2025);
    expect(element<HTMLInputElement>(o.page, 'plafond-avis')!.value).toBe('');
    expect(texte(o.page, 'plafond-illisible')).toBe('Plafond illisible sur votre avis : saisissez-le.');
    expect(element(o.page, 'plafond-introuvable')).toBeNull();
    expect(element<HTMLInputElement>(o.page, 'annee-avis')!.value).toBe('2026');
    expect(element<HTMLSelectElement>(o.page, 'tmi-avis')!.value).toBe('11');
    // Une fois saisi, le plafond n'est plus signalé illisible.
    saisir(element<HTMLInputElement>(o.page, 'plafond-avis')!, '3950');
    await o.rafraichir();
    expect(element(o.page, 'plafond-illisible')).toBeNull();
  });

  it('recette dev, avis trop flou : ressemble à un avis mais rien de sûr : « trop flou », pas « n’est pas reconnu »', async () => {
    const peuLisible = await scanne("AVIS D'IMPOT 72026\nHeaven tr; pots 27 400 €\nPLAFOND DE DEDUC TION", null);
    expect(texte(peuLisible.page, 'refus-avis')).toBe(TROP_FLOU);
    TestBed.resetTestingModule();
    const rienDeSur = await scanne("AVIS D'IMPOT\nIMPOT SUR LE REVENU\nNorntre de parts 100", null);
    expect(texte(rienDeSur.page, 'refus-avis')).toBe(TROP_FLOU);
    expect(element(rienDeSur.page, 'confirmation-avis')).toBeNull();
  });

  it('image qui ne ressemble pas à un avis : « n’est pas reconnu »', async () => {
    const o = await scanne('RELEVE DE COMPTE\nSolde 1 250,00 €', null);
    expect(texte(o.page, 'refus-avis')).toBe("Ce document n'est pas reconnu comme un avis d'imposition. Vous pouvez saisir votre plafond vous-même.");
  });

  it('scénario 6 : PDF qui n’est pas un avis, fichier de plus de 10 Mo ou pas un PDF : message, rien d’envoyé', async () => {
    const message = "Ce document n'est pas reconnu comme un avis d'imposition. Vous pouvez saisir votre plafond vous-même.";
    const o = await ouvrir();
    await lu(o, 'document-fictif-non-avis.pdf', null);
    expect(texte(o.page, 'refus-avis')).toBe(message);
    expect(element(o.page, 'confirmation-avis')).toBeNull();

    const gros = new File(['%PDF-1.7'], 'gros.pdf', { type: 'application/pdf' });
    Object.defineProperty(gros, 'size', { value: TAILLE_MAX + 1 });
    await deposer(o, gros);
    await attendre(() => {
      o.fixture.detectChanges();
      return texte(o.page, 'refus-avis') === message;
    });
    await deposer(o, new File(['bonjour'], 'avis.pdf', { type: 'application/pdf' }));
    await attendre(() => {
      o.fixture.detectChanges();
      return texte(o.page, 'refus-avis') === message;
    });
    await deposer(o, new File(['%PDF-1.7 abîmé'], 'abime.pdf', { type: 'application/pdf' }));
    await attendre(() => {
      o.fixture.detectChanges();
      return texte(o.page, 'refus-avis') === message;
    });
  });

  it('scénario 7 : plafond introuvable : champ vide à remplir, autres valeurs proposées', async () => {
    const o = await ouvrir();
    await lu(o, 'avis-fictif-sans-plafond-2025.pdf');
    expect(element<HTMLInputElement>(o.page, 'plafond-avis')!.value).toBe('');
    expect(texte(o.page, 'plafond-introuvable')).toBe('Plafond introuvable sur votre avis : saisissez-le.');
    expect(element<HTMLInputElement>(o.page, 'annee-avis')!.value).toBe('2026');
    expect(element<HTMLSelectElement>(o.page, 'tmi-avis')!.value).toBe('11');
    saisir(element<HTMLInputElement>(o.page, 'plafond-avis')!, '2 500');
    await o.rafraichir();
    element(o.page, 'enregistrer-avis')!.click();
    const envoi = o.http.expectOne(`${URL}/avis`);
    expect(envoi.request.body.plafondEuros).toBe('2 500');
    envoi.flush({ message: 'refus', champs: { plafondEuros: 'Saisissez le montant indiqué sur votre avis d\'imposition' } }, { status: 400, statusText: 'Bad Request' });
    await o.rafraichir();
    expect(texte(o.page, 'erreur-import')).toBe('Saisissez le montant indiqué sur votre avis d\'imposition');
  });

  it('scénario 8 : 70 ans ou plus : situation enregistrée, économie 0 € et message', async () => {
    const o = await ouvrir();
    await lu(o, 'avis-fictif-personne-seule-2025.pdf');
    element(o.page, 'enregistrer-avis')!.click();
    o.http.expectOne(`${URL}/avis`).flush(situation({ apres70Ans: true, plafondRestant: null }));
    await o.rafraichir();
    saisir(element<HTMLInputElement>(o.page, 'montant-envisage')!, '3000');
    await o.rafraichir();
    expect(texte(o.page, 'economie-avis')).toBe(`Économie d’impôt estimée : ${montant(0)}`);
    // Ligne « Plafond restant » masquée, comme sur la page « Ma situation fiscale » (décision PO du 11/12/2026).
    expect(element(o.page, 'aide-plafond-restant')).toBeNull();
    expect(texte(o.page, 'message-70-ans')).toBe('Depuis 2026, les versements effectués à partir de 70 ans ne sont plus déductibles.');
    // Recette dev : économie affichée 0 € : pas de mention « le montant est surestimé… ».
    expect(element(o.page, 'mention-estimation')).toBeNull();
  });

  it('scénario 9 : avis revenus 2024 : barème 2024 (TMI 30 %) et message sur les versements de 2025', async () => {
    const o = await ouvrir();
    await lu(o, 'avis-fictif-revenus-2024.pdf', 2024);
    expect(element<HTMLSelectElement>(o.page, 'tmi-avis')!.value).toBe('30');
    expect(element<HTMLInputElement>(o.page, 'annee-avis')!.value).toBe('2025');
    expect(texte(o.page, 'annee-passee')).toBe("Ce plafond concerne les versements de 2025. Déposez votre dernier avis si vous l'avez.");
  });

  it('année de revenus absente du barème : TMI vide, à choisir', async () => {
    const o2 = await ouvrir();
    const sansBareme = BAREMES[2025];
    delete BAREMES[2025];
    try {
      await lu(o2, 'avis-fictif-personne-seule-2025.pdf', 2025);
    } finally {
      BAREMES[2025] = sansBareme;
    }
    expect(element<HTMLSelectElement>(o2.page, 'tmi-avis')!.value).toBe('');
    expect(texte(o2.page, 'tmi-a-saisir')).toBe('TMI non calculée : choisissez-la.');
  });

  it('modifier les valeurs, annuler, échec réseau à l’enregistrement', async () => {
    const o = await ouvrir();
    await lu(o, 'avis-fictif-personne-seule-2025.pdf');
    saisir(element<HTMLInputElement>(o.page, 'annee-avis')!, '2025');
    const tmi = element<HTMLSelectElement>(o.page, 'tmi-avis')!;
    tmi.value = '41';
    tmi.dispatchEvent(new Event('change'));
    await o.rafraichir();
    element(o.page, 'enregistrer-avis')!.click();
    const envoi = o.http.expectOne(`${URL}/avis`);
    expect(envoi.request.body).toEqual({ plafondEuros: '4710', anneePlafond: 2025, tmi: 41, methode: 'TEXTE' });
    envoi.error(new ProgressEvent('error'));
    await o.rafraichir();
    expect(texte(o.page, 'erreur-import')).toBe('Votre situation fiscale n’a pas pu être enregistrée. Réessayez.');
    element(o.page, 'annuler-avis')!.click();
    await o.rafraichir();
    expect(element(o.page, 'confirmation-avis')).toBeNull();
  });

  it('ouvrir() place le curseur sur le choix du fichier (bouton de « Mon profil »)', async () => {
    const o = await ouvrir();
    document.body.appendChild(o.page);
    o.fixture.componentInstance.ouvrir();
    const champ = element<HTMLInputElement>(o.page, 'fichier-avis')!;
    expect(document.activeElement).toBe(champ);
    o.page.remove();
    Object.defineProperty(champ, 'files', { value: [], configurable: true });
    champ.dispatchEvent(new Event('change'));
    await o.rafraichir();
    expect(element(o.page, 'refus-avis')).toBeNull();
  });
});
