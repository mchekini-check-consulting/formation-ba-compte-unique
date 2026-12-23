import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { choisirScenario } from '../outils-test/scenarios';
import { AnnulationControles, CAS_DE_TEST, EtapeIdentite } from './etape-identite';
import { MESSAGE_REPRISE_INDISPONIBLE } from './dossier';
import { IDENTITE_EXEMPLE } from './exemple';
import { Identite, MESSAGE_ANNULATION } from './regles';

const SANCTIONS = '/api/bouchons-identite/sanctions-pep/controles';
const IDENTITE = '/api/backend/dossiers/dossier-1/identite';
const CONTROLES = '/api/backend/dossiers/dossier-1/controles';
const DOSSIER = {
  reference: 'dossier-1',
  statut: 'EN_COURS_DE_VERIFICATION',
  indiceAmericain: false,
  residenceFrancaise: true,
  controleSanctions: null,
  controlePep: null,
  controleLe: null,
};

describe('EtapeIdentite', () => {
  let fixture: ComponentFixture<EtapeIdentite>;
  let page: HTMLElement;
  let http: HttpTestingController;
  let validee: Identite | undefined;
  let annulation: AnnulationControles | undefined;

  const saisir = (identite: Partial<Identite>) => {
    for (const [champ, valeur] of Object.entries(identite)) {
      if (champ === 'nationalite') {
        const radio = page.querySelector<HTMLInputElement>(`input[name=nationalite][value="${valeur}"]`)!;
        radio.checked = true;
        radio.dispatchEvent(new Event('change'));
        continue;
      }
      const element = page.querySelector<HTMLInputElement | HTMLSelectElement>(`#id-${champ}`)!;
      element.value = valeur;
      element.dispatchEvent(new Event(element.tagName === 'SELECT' ? 'change' : 'input'));
    }
  };
  const valider = async () => {
    page.querySelector('form')!.dispatchEvent(new Event('submit'));
    await fixture.whenStable();
  };
  // D4 : le cas du bouchon se choisit sur /test/scenarios (mémorisé dans le navigateur), plus dans l'écran.
  const choisirCas = async (libelle: string) => {
    choisirScenario('ouverture.identite', CAS_DE_TEST.find((c) => c.libelle === libelle)!.code);
    await fixture.whenStable();
  };
  /** Le dossier est enregistré, puis le contrôle sanctions/PEP est demandé au bouchon. */
  const enregistrerPuisControler = () => {
    http.expectOne(IDENTITE).flush(DOSSIER);
    return http.expectOne(SANCTIONS);
  };

  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [EtapeIdentite],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(EtapeIdentite);
    fixture.componentRef.setInput('dossierId', 'dossier-1');
    validee = undefined;
    annulation = undefined;
    fixture.componentInstance.valide.subscribe((i) => (validee = i));
    fixture.componentInstance.annule.subscribe((a) => (annulation = a));
    await fixture.whenStable();
    page = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => http.verify());

  it('affiche les rubriques de la maquette', () => {
    const rubriques = [...page.querySelectorAll('legend')].map((l) => l.textContent);
    expect(rubriques).toEqual(['Identité', 'Adresse postale', 'Contact', "Pièce d'identité"]);
  });

  it('propose les catégories de pays de naissance de CUB-8, États-Unis compris', () => {
    const options = [...page.querySelectorAll('#id-paysNaissance option')].map((o) => o.textContent?.trim());
    expect(options).toEqual(['France', 'Union européenne hors France', 'Hors Union européenne', 'États-Unis']);
  });

  it('fait choisir une seule catégorie de nationalité', () => {
    const radios = [...page.querySelectorAll<HTMLInputElement>('input[name=nationalite]')];
    expect(radios.map((r) => r.parentElement?.textContent?.trim())).toEqual([
      'France',
      'Union européenne hors France',
      'Hors Union européenne',
    ]);
    expect(radios.every((r) => r.type === 'radio')).toBe(true);
    expect(page.textContent).toContain('Une seule catégorie possible');
  });

  it("ne propose pas le passeport et indique la résidence française", () => {
    const types = [...page.querySelectorAll('#id-typePiece option')].map((o) => o.textContent?.trim());
    expect(types).toEqual(["Carte nationale d'identité", 'Titre de séjour']);
    expect(page.textContent).toContain("Le passeport n'est pas accepté.");
    expect(page.textContent).toContain('vous rend résidente française');
  });

  it('bloque la suite et signale les champs manquants, sans appeler les backends', async () => {
    await valider();
    expect([...page.querySelectorAll('[role=alert]')].some((a) => a.textContent?.includes('Corrigez les champs signalés'))).toBe(true);
    expect(page.querySelector('#id-nomNaissance')?.getAttribute('aria-invalid')).toBe('true');
    // Lot 7 : message mot pour mot sous le champ, relié à lui (composant commun).
    expect(page.querySelector('#id-nomNaissance')?.getAttribute('aria-describedby')).toBe('id-nomNaissance-erreur');
    expect(page.querySelector('#id-nomNaissance-erreur')?.textContent).toBe('Nom de naissance obligatoire');
    expect(page.textContent).toContain('Nom de naissance obligatoire');
    expect(validee).toBeUndefined();
    http.expectNone(IDENTITE);
    http.expectNone(SANCTIONS);
  });

  it('enregistre le dossier, contrôle sanctions et PEP, enregistre le résultat puis passe à la suite', async () => {
    saisir({ ...IDENTITE_EXEMPLE, paysNaissance: 'ETATS_UNIS', nationalite: 'HORS_UE' });
    await valider();
    const enregistrement = http.expectOne(IDENTITE);
    expect(enregistrement.request.method).toBe('PUT');
    expect(enregistrement.request.body).toEqual({
      ...IDENTITE_EXEMPLE,
      paysNaissance: 'ETATS_UNIS',
      nationalite: 'HORS_UE',
      dateNaissance: '1990-05-14',
      dateExpiration: '2031-06-30',
    });
    enregistrement.flush({ ...DOSSIER, indiceAmericain: true });
    const controle = http.expectOne(SANCTIONS);
    expect(controle.request.body).toEqual({
      nomNaissance: 'Dupont',
      prenoms: 'Marie Claire',
      dateNaissance: '1990-05-14',
      nationalite: 'HORS_UE',
      casDeTest: 'CONFORME',
    });
    controle.flush({ resultat: 'AUCUNE_CORRESPONDANCE', suite: 'POURSUIVRE', statutDossier: 'EN_COURS_DE_VERIFICATION', message: null });
    const resultat = http.expectOne(CONTROLES);
    expect(resultat.request.body).toEqual({ sanctions: 'OK', pep: 'OK' });
    resultat.flush(DOSSIER);
    expect(validee?.paysNaissance).toBe('ETATS_UNIS');
    expect(annulation).toBeUndefined();
  });

  it('annule la demande en cas de correspondance PEP, avec le seul contrôle PEP en échec', async () => {
    saisir(IDENTITE_EXEMPLE);
    await choisirCas('Test PEP');
    await valider();
    const controle = enregistrerPuisControler();
    expect(controle.request.body.casDeTest).toBe('PEP');
    controle.flush({ resultat: 'CORRESPONDANCE_PEP', suite: 'ANNULER', statutDossier: 'ANNULE', message: MESSAGE_ANNULATION });
    const resultat = http.expectOne(CONTROLES);
    expect(resultat.request.body).toEqual({ sanctions: 'OK', pep: 'NOK' });
    resultat.flush({ ...DOSSIER, statut: 'ANNULE' });
    expect(annulation).toEqual({ message: MESSAGE_ANNULATION, controles: { sanctions: 'OK', pep: 'NOK' } });
    expect(validee).toBeUndefined();
  });

  it('annule la demande en cas de sanction, avec le message générique par défaut', async () => {
    saisir(IDENTITE_EXEMPLE);
    await choisirCas('Test Sanctionné');
    await valider();
    enregistrerPuisControler().flush({ resultat: 'CORRESPONDANCE_SANCTIONS', suite: 'ANNULER', statutDossier: 'ANNULE', message: null });
    http.expectOne(CONTROLES).flush({ ...DOSSIER, statut: 'ANNULE' });
    expect(annulation).toEqual({ message: MESSAGE_ANNULATION, controles: { sanctions: 'NOK', pep: 'OK' } });
  });

  it('affiche « Vérification impossible » si le contrôle ne répond pas, sans relance automatique', async () => {
    saisir(IDENTITE_EXEMPLE);
    await choisirCas('Mode indisponible');
    await valider();
    const controle = enregistrerPuisControler();
    expect(controle.request.body.casDeTest).toBe('INDISPONIBLE');
    controle.flush('', { status: 503, statusText: 'Service Unavailable' });
    await fixture.whenStable();
    expect(page.querySelector('h2')?.textContent).toBe('Vérification impossible');
    expect(page.querySelector('.status')?.textContent).toContain('En cours de vérification');
    expect(page.querySelector('[role=alert]')?.textContent).toContain('Vérification impossible, réessayez plus tard');
    http.expectNone(CONTROLES);
    expect(validee).toBeUndefined();
    expect(annulation).toBeUndefined();

    page.querySelector<HTMLButtonElement>('.pbtn.ghost')!.click();
    await fixture.whenStable();
    expect(page.querySelector('h2')?.textContent).toBe('Mon identité');
    expect(page.querySelector<HTMLInputElement>('#id-nomNaissance')?.value).toBe('Dupont');
  });

  it("affiche « Vérification impossible » si le dossier ne peut pas être enregistré", async () => {
    saisir(IDENTITE_EXEMPLE);
    await valider();
    http.expectOne(IDENTITE).flush('', { status: 500, statusText: 'Erreur' });
    await fixture.whenStable();
    http.expectNone(SANCTIONS);
    expect(page.querySelector('h2')?.textContent).toBe('Vérification impossible');
  });

  // CU-9 : refus d'une nouvelle ouverture pour une personne déjà connue.
  const refuser = async (refus: object) => {
    saisir(IDENTITE_EXEMPLE);
    await valider();
    http.expectOne(IDENTITE).flush(refus, { status: 409, statusText: 'Conflict' });
    await fixture.whenStable();
    http.expectNone(SANCTIONS);
  };

  it('CU-9 : compte activé, message et lien vers la connexion, sans contrôle', async () => {
    const message = 'Vous avez déjà un espace client. Connectez-vous avec votre identifiant.';
    await refuser({ code: 'ESPACE_EXISTANT', message, reprise: null, conseiller: null });
    expect(page.querySelector('[role=alert]')?.textContent).toBe(message);
    expect(page.querySelector('a')?.getAttribute('href')).toBe('/connexion');
    expect(page.querySelector('button')).toBeNull();
    expect(validee).toBeUndefined();
  });

  it("CU-9 : compte pas encore activé, message d'activation sans lien", async () => {
    const message = 'Votre espace n’est pas encore activé. Ouvrez le lien d’activation reçu par SMS.';
    await refuser({ code: 'ACTIVATION_ATTENDUE', message, reprise: null, conseiller: null });
    expect(page.querySelector('[role=alert]')?.textContent).toBe(message);
    expect(page.querySelector('a, button')).toBeNull();
  });

  it('CU-9 : ouverture annulée par contrôle, message et coordonnées du conseiller, sans motif', async () => {
    await refuser({
      code: 'OUVERTURE_ANNULEE',
      message: 'Votre demande d’ouverture en ligne est annulée. Pour ouvrir un compte à la banque, contactez un conseiller.',
      reprise: null,
      conseiller: 'Service client 01 23 45 67 89',
    });
    expect(page.querySelector('.conseiller')?.textContent).toBe('Service client 01 23 45 67 89');
    expect(page.textContent).not.toContain('Motif');
  });

  const enCours = (reference: string, etape: string) => ({
    code: 'OUVERTURE_EN_COURS',
    message: 'Vous avez déjà une ouverture de compte en cours. Reprenez-la.',
    reprise: { reference, etape },
    conseiller: null,
  });
  /** « Reprendre » une ouverture sans accès direct à la signature : réponse du serveur aux contrôles de la reprise. */
  const reprendre = async () => {
    let reprise: unknown;
    fixture.componentInstance.reprise.subscribe((r) => (reprise = r));
    await choisirCas('Test PEP');
    await refuser(enCours('reprise-1', 'IDENTITE'));
    expect(page.querySelector('h2')?.textContent).toBe('Ouverture déjà en cours');
    page.querySelector<HTMLButtonElement>('button.pbtn')!.click();
    await fixture.whenStable();
    const requete = http.expectOne('/api/backend/dossiers/reprise-1/reprise/controles');
    expect(requete.request.body).toEqual({ casDeTest: 'PEP' });
    return { requete, reprise: () => reprise };
  };
  const reponseReprise = (suite: string, dossierAnnule = false) => ({
    suite, motif: null, message: suite === 'ANNULER' ? 'Refus' : null, dossierAnnule, etape: null,
    controles: suite === 'ANNULER' ? { sanctions: 'OK', pep: 'NOK' } : null,
  });

  it('CU-573 : « Reprendre » passe par une reprise : contrôles par le serveur, rien n’est envoyé sur le dossier', async () => {
    const { requete, reprise } = await reprendre();
    requete.flush(reponseReprise('POURSUIVRE'));
    await fixture.whenStable();
    expect(reprise()).toEqual({ reference: 'reprise-1', etape: 'IDENTITE' });
    expect(validee).toEqual(IDENTITE_EXEMPLE);
    http.expectNone(SANCTIONS);
  });

  it('CU-573 : contrôle positif pendant une reprise, dossier annulé ou inchangé selon le serveur', async () => {
    const { requete } = await reprendre();
    requete.flush(reponseReprise('ANNULER'));
    expect(annulation).toEqual({ message: 'Refus', controles: { sanctions: 'OK', pep: 'NOK' }, dossierInchange: true });
    expect(validee).toBeUndefined();
  });

  it('CU-573 : service sans réponse (ou sans adresse en préproduction et production) : message clair, dossier inchangé', async () => {
    const { requete, reprise } = await reprendre();
    requete.flush('', { status: 503, statusText: 'Indisponible' });
    await fixture.whenStable();
    expect(page.querySelector('[role=alert]')?.textContent).toBe(MESSAGE_REPRISE_INDISPONIBLE);
    expect(reprise()).toBeUndefined();
  });

  it('CU-573 : même pièce, même identité, code déjà demandé : signature directe, sans nouvelle vérification', async () => {
    let reprise: unknown;
    fixture.componentInstance.reprise.subscribe((r) => (reprise = r));
    await refuser(enCours('dossier-1', 'SIGNATURE'));
    page.querySelector<HTMLButtonElement>('button.pbtn')!.click();
    await fixture.whenStable();
    expect(reprise).toEqual({ reference: 'dossier-1', etape: 'SIGNATURE' });
  });

  it('un autre conflit que le doublon reste « Vérification impossible »', async () => {
    saisir(IDENTITE_EXEMPLE);
    await valider();
    http.expectOne(IDENTITE).flush('', { status: 409, statusText: 'Conflict' });
    await fixture.whenStable();
    expect(page.querySelector('h2')?.textContent).toBe('Vérification impossible');
  });

  it('reprend la saisie déjà validée et signale le retour', async () => {
    fixture.componentRef.setInput('initiale', { ...IDENTITE_EXEMPLE, paysNaissance: 'ETATS_UNIS', nationalite: 'UE_HORS_FRANCE', typePiece: 'TITRE_SEJOUR' });
    await fixture.whenStable();
    expect(page.querySelector<HTMLInputElement>('#id-nomNaissance')?.value).toBe('Dupont');
    expect(page.querySelector<HTMLSelectElement>('#id-paysNaissance')?.value).toBe('ETATS_UNIS');
    expect(page.querySelector<HTMLSelectElement>('#id-typePiece')?.value).toBe('TITRE_SEJOUR');
    expect(page.querySelector<HTMLInputElement>('input[name=nationalite]:checked')?.value).toBe('UE_HORS_FRANCE');
    let retour = false;
    fixture.componentInstance.retour.subscribe(() => (retour = true));
    page.querySelector<HTMLButtonElement>('.pbtn.ghost')!.click();
    expect(retour).toBe(true);
  });

  describe('Contrôles en direct (PO, 13/12/2026)', () => {
    const continuer = () => page.querySelector<HTMLButtonElement>('button[type=submit]')!;
    const erreur = (champ: string) => page.querySelector(`#id-${champ}-erreur`)?.textContent?.trim();
    const saisirEtAttendre = async (identite: Partial<Identite>) => {
      saisir(identite);
      await fixture.whenStable();
    };

    it('code postal : « Code postal invalide » sous le champ et « Continuer » bloqué ; le serveur n’est pas appelé', async () => {
      await saisirEtAttendre({ codePostal: '00000' });
      expect(erreur('codePostal')).toBe('Code postal invalide');
      expect(page.querySelector('#id-codePostal')?.getAttribute('aria-invalid')).toBe('true');
      expect(continuer().disabled).toBe(true);
      await saisirEtAttendre({ codePostal: '01000' });
      expect(erreur('codePostal')).toBeUndefined();
      expect(continuer().disabled).toBe(false);
    });

    it('code postal recontrôlé quand le pays change (Belgique : 4 chiffres)', async () => {
      await saisirEtAttendre({ codePostal: '1000' });
      expect(erreur('codePostal')).toBe('Code postal invalide');
      await saisirEtAttendre({ paysAdresse: 'Belgique' });
      expect(erreur('codePostal')).toBeUndefined();
      await saisirEtAttendre({ paysAdresse: 'Autre pays', codePostal: '000' });
      expect(erreur('codePostal')).toBe('Code postal invalide');
    });

    it('date de naissance : signalée dès que la date est complète, avant « Continuer »', async () => {
      await saisirEtAttendre({ dateNaissance: '31/02/19' });
      expect(erreur('dateNaissance')).toBeUndefined();
      await saisirEtAttendre({ dateNaissance: '31/02/1990' });
      expect(erreur('dateNaissance')).toBe('Date de naissance invalide');
      expect(continuer().disabled).toBe(true);
      const mineure = new Date();
      mineure.setFullYear(mineure.getFullYear() - 17);
      await saisirEtAttendre({ dateNaissance: mineure.toLocaleDateString('fr-FR') });
      expect(erreur('dateNaissance')).toBe('Vous devez être majeure pour ouvrir un compte');
      await saisirEtAttendre({ dateNaissance: '14/05/1990' });
      expect(erreur('dateNaissance')).toBeUndefined();
    });

    it('date d’expiration passée : « Votre pièce d’identité est expirée », sauf carte d’identité française prolongée', async () => {
      // Imprimée le 30/06/2022, délivrée le 30/06/2012 à une majeure : valable jusqu'au 30/06/2027.
      await saisirEtAttendre({ dateNaissance: '14/05/1990', dateExpiration: '30/06/2022' });
      expect(erreur('dateExpiration')).toBeUndefined();
      await saisirEtAttendre({ typePiece: 'TITRE_SEJOUR' });
      expect(erreur('dateExpiration')).toBe("Votre pièce d'identité est expirée");
      await saisirEtAttendre({ typePiece: 'CARTE_NATIONALE_IDENTITE', nationalite: 'HORS_UE' });
      expect(erreur('dateExpiration')).toBe("Votre pièce d'identité est expirée");
      await saisirEtAttendre({ nationalite: 'FRANCE' });
      expect(erreur('dateExpiration')).toBeUndefined();
      // Mineure à la délivrance (30/06/2012) : pas d'exception.
      await saisirEtAttendre({ dateNaissance: '01/07/1994' });
      expect(erreur('dateExpiration')).toBe("Votre pièce d'identité est expirée");
    });

    it('une erreur « obligatoire » déjà affichée reste tant que le champ dépendant est incomplet', async () => {
      await valider();
      expect(erreur('dateExpiration')).toBe("Date d'expiration obligatoire");
      await saisirEtAttendre({ typePiece: 'TITRE_SEJOUR' });
      expect(erreur('dateExpiration')).toBe("Date d'expiration obligatoire");
    });

    it('les dates ont un calendrier ; celui de la naissance grise les dates d’une mineure', async () => {
      const boutons = [...page.querySelectorAll<HTMLButtonElement>('.bouton-calendrier')];
      expect(boutons.map((b) => b.getAttribute('aria-label'))).toEqual([
        'Choisir la date de naissance dans un calendrier',
        "Choisir la date d'expiration dans un calendrier",
      ]);
      boutons[0].click();
      await fixture.whenStable();
      const annees = [...page.querySelectorAll<HTMLOptionElement>('.calendrier [id$="-annee"] option')];
      const cetteAnnee = new Date().getFullYear();
      expect(Number(annees[0].value)).toBe(cetteAnnee - 120);
      expect(Number(annees.at(-1)!.value)).toBe(cetteAnnee - 18);
      const aujourdhuiMoins18 = new Date();
      aujourdhuiMoins18.setFullYear(cetteAnnee - 18);
      const lendemain = new Date(aujourdhuiMoins18.getFullYear(), aujourdhuiMoins18.getMonth(), aujourdhuiMoins18.getDate() + 1);
      const cle = (d: Date) => d.toLocaleDateString('fr-FR');
      const choisirMoisDe = async (d: Date) => {
        const [mois, annee] = [...page.querySelectorAll<HTMLSelectElement>('.calendrier select')];
        annee.value = String(d.getFullYear());
        annee.dispatchEvent(new Event('change'));
        mois.value = String(d.getMonth());
        mois.dispatchEvent(new Event('change'));
        await fixture.whenStable();
      };
      await choisirMoisDe(lendemain);
      expect(page.querySelector(`[data-jour="${cle(lendemain)}"]`)?.getAttribute('aria-disabled')).toBe('true');
      await choisirMoisDe(aujourdhuiMoins18);
      page.querySelector<HTMLButtonElement>(`[data-jour="${cle(aujourdhuiMoins18)}"]`)!.click();
      await fixture.whenStable();
      expect(page.querySelector<HTMLInputElement>('#id-dateNaissance')!.value).toBe(cle(aujourdhuiMoins18));
      expect(erreur('dateNaissance')).toBeUndefined();
    });

    it('le calendrier de l’expiration grise les dates passées, sauf celles d’une carte prolongée', async () => {
      await saisirEtAttendre({ dateNaissance: '14/05/1990' });
      page.querySelectorAll<HTMLButtonElement>('.bouton-calendrier')[1].click();
      await fixture.whenStable();
      const [mois, annee] = [...page.querySelectorAll<HTMLSelectElement>('.calendrier select')];
      annee.value = '2023';
      annee.dispatchEvent(new Event('change'));
      mois.value = '5';
      mois.dispatchEvent(new Event('change'));
      await fixture.whenStable();
      expect(page.querySelector('[data-jour="30/06/2023"]')?.getAttribute('aria-disabled')).toBeNull();
      saisir({ typePiece: 'TITRE_SEJOUR' });
      await fixture.whenStable();
      expect(page.querySelector('[data-jour="30/06/2023"]')?.getAttribute('aria-disabled')).toBe('true');
    });

    it('signale la première saisie au parcours (confirmation avant de quitter)', async () => {
      let modifiee = 0;
      fixture.componentInstance.modifiee.subscribe(() => modifiee++);
      await saisirEtAttendre({ nomNaissance: 'D' });
      expect(modifiee).toBe(1);
    });
  });
});
