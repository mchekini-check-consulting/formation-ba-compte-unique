import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';
import { EtatAssurance, GarantieAssurance } from '../dossier-immo/assurance';
import { EtatDocument } from '../dossier-immo/documents';

// Outils de recette (PO, 30/11/2026) : appels des pages /test/..., sans session (aucun cookie envoyé, sauf CU-619). Une cliente est
// désignée par son identifiant saisi, jamais enregistré.

export type ProduitTest = 'PER' | 'AV';
export type ProfilTest = 'PRUDENT' | 'EQUILIBRE' | 'DYNAMIQUE';
export type ResultatControle = 'NORMAL' | 'PPE' | 'GEL' | 'SANS_REPONSE';

/** CU-619 : justificatifs du prêt immobilier. */
export type ResultatAntivirus = 'AUCUN_VIRUS' | 'VIRUS_TROUVE' | 'INDISPONIBLE';
/** CU-707 : gros virement, vu par le conseiller fictif. */
export interface VirementAValider {
  id: number;
  cliente: string;
  montantCentimes: number;
  nomBeneficiaire: string;
  ibanMasque: string;
  seuil: 'JOUR' | 'SEMAINE' | 'MOIS';
  totalCentimes: number;
  seuilCentimes: number;
  motif: string;
  echeance: string;
  conseiller: string;
  justificatifOuvert: boolean;
  statut: 'BLOQUE' | 'AUTORISE' | 'REFUSE' | 'ANNULE' | 'EXECUTE';
  decidePar: string | null;
  decideLe: string | null;
  motifDecision: string | null;
}

export interface VirementsAValider {
  enAttente: VirementAValider[];
  decidees: VirementAValider[];
}

/** Totaux comptés aujourd'hui pour les seuils ; fictifs : nombre de virements passés fictifs. */
export interface TotauxVirements {
  fictifs: number;
  jourCentimes: number;
  semaineCentimes: number;
  moisCentimes: number;
}

export type RaisonRemplacement = 'ILLISIBLE' | 'INCOMPLET' | 'TROP_ANCIEN' | 'MAUVAIS_DOCUMENT';

export interface DocumentTest {
  id: number;
  type: string;
  etat: EtatDocument;
  raison: RaisonRemplacement | null;
  le: string;
}

/** CU-619 partie 2 : assureur simulé. */
export type ReponseAssureur = 'ACCEPTEE' | 'AVEC_CONDITIONS' | 'REFUSEE' | 'EN_ATTENTE' | 'INDISPONIBLE';

/** nouveauTarif : en % par an, seulement avec des conditions. */
export interface ScenarioAssureurTest {
  reponse: ReponseAssureur;
  nouveauTarif: number | null;
}

export interface DemandeAssuranceTest {
  numero: number;
  dossier: number;
  etat: EtatAssurance;
  garanties: GarantieAssurance[];
  le: string;
}

export interface DossierDocumentsTest {
  id: number;
  documents: DocumentTest[];
}

export const PROFILS_TEST: Record<ProfilTest, string> = { PRUDENT: 'Prudent', EQUILIBRE: 'Équilibré', DYNAMIQUE: 'Dynamique' };
export const PRODUITS_TEST: Record<ProduitTest, string> = { PER: 'PER', AV: 'Assurance vie' };

export interface LigneGrille {
  id: number;
  profil: ProfilTest;
  anneesMin: number;
  partMinFaibleRisquePct: number;
  partMinNonCotePct: number;
  /** CU-544 : part du fonds en euros (75, 50 ou 25 % par défaut selon le profil). */
  partFondsEurosPct: number;
  defautFaibleRisquePct: number | null;
  defautNonCotePct: number | null;
  defautFondsEurosPct: number | null;
}

export interface QuotaTest {
  profil: ProfilTest;
  partMinNonCotePct: number;
  partFondsEurosPct: number;
  defautNonCotePct: number | null;
  defautFondsEurosPct: number | null;
}

/** GL-01 (CU-525) : minimum par support d'une répartition en gestion libre. */
export interface GestionLibreTest {
  minimumParSupport: number;
  defautMinimumParSupport: number;
}

export interface ParametresTest {
  grille: LigneGrille[];
  quotas: QuotaTest[];
  gestionLibre?: GestionLibreTest;
}

export type TypeFrais = 'UNITES_DE_COMPTE' | 'FONDS_EUROS' | 'GESTION_PILOTEE' | 'MANDAT';

export const TYPES_FRAIS: Record<TypeFrais, string> = {
  UNITES_DE_COMPTE: 'Unités de compte',
  FONDS_EUROS: 'Fonds en euros',
  GESTION_PILOTEE: 'Surcoût de gestion pilotée',
  MANDAT: 'Mandat, tout compris',
};

/** CU-529 : taux null = non renseigné (jamais 0). */
export interface TauxProduit {
  type: TypeFrais;
  tauxPct: number | null;
}

export interface ConditionsTarifaires {
  produit: ProduitTest;
  version: string;
  dateEffet: string;
  taux: TauxProduit[];
}

export interface TauxDuContrat extends TauxProduit {
  version: string;
  dateEffet: string;
  origine: 'SOUSCRIPTION' | 'REPRISE';
}

export interface RepriseTaux {
  repris: string[];
  dejaRenseignes: number;
}

export interface ContratTest {
  numeroContrat: string;
  produit: ProduitTest;
  mode: string;
  profil: ProfilTest;
}

/** Bénéficiaire désigné par son rang dans la clause (à partir de 1). */
export interface AcceptationTest {
  rang: number;
  quotePartPct: number;
  accepte: boolean;
}

export interface FraisTest {
  numeroContrat: string;
  annee: number;
  nature: 'ANNUEL' | 'TEST';
  calculeLe: string;
  encours: number;
  tauxToutComprisPct: number;
  fraisCliente: number;
  coutReelSupports: number;
  ecartEtablissement: number;
}

export interface FraisMandatTest {
  contratsSousMandat: ContratTest[];
  frais: FraisTest[];
}

export interface SignalementTest {
  numeroContrat: string;
  codeIsin: string;
  support: string | null;
  montant: number;
  niveauRisque: number;
  profil: ProfilTest;
  signaleLe: string;
  statut: string;
}

export interface RapportTest {
  proposeLe: string;
  produit: ProduitTest;
  profil: string;
  nombre: number;
  niveauMaximum: number | null;
  supports: { codeIsin: string; nom: string | null; niveauRisque: number | null }[];
}

export interface DemandePpe {
  id: number;
  cliente: string;
  operation: 'SOUSCRIPTION' | 'PROPOSITION' | 'RACHAT';
  produit: ProduitTest;
  statut: 'ATTENTE_RESPONSABLE' | 'ACCORDE' | 'REFUSE' | 'BLOQUE' | 'EN_ATTENTE' | 'CLOS' | 'VALIDE';
  essais: number;
  controleLe: string;
  alerteConformiteLe: string | null;
  conseillerAlerteLe: string | null;
  responsable: string | null;
  motif: string | null;
  decideLe: string | null;
  informeeLe: string | null;
}

export interface EtatPpe {
  arretees: DemandePpe[];
  decisions: DemandePpe[];
}

export interface PpeLivretA {
  reference: string;
  cliente: string;
  demandeeLe: string;
}

export interface LigneJournal {
  modifieeLe: string;
  page: string;
  objet: string;
  avant: string | null;
  apres: string | null;
}

export interface DemarcheLivretA {
  demande: { reference: string; statut: string; message: string; interrogationLe: string | null; retard: boolean } | null;
  controle: { reference: string; statut: string; message: string } | null;
}

export interface CompteTest {
  ibanMasque: string;
  executes: { virementId: number; date: string; libelle: string; montantCentimes: number }[];
}

export interface ClienteDeTest {
  identifiant: string;
  profil: ProfilTest;
  soldeCentimes: number;
}

export interface VersementReparti {
  repartition: { codeIsin: string; montant: number }[];
}

/** CU-354, CU-709 : sources et contrats en panne pour une cliente. */
export interface PannesPatrimoine {
  sources: string[];
  contrats: { produit: 'PER' | 'AV'; numeroContrat: string; enPanne: boolean }[];
}

@Injectable({ providedIn: 'root' })
export class RecetteService {
  private readonly http = inject(HttpClient);
  private readonly base = `${apiBase('backend')}/test`;

  parametres(): Observable<ParametresTest> {
    return this.http.get<ParametresTest>(`${this.base}/gestion`);
  }

  modifierGrille(id: number, partMinFaibleRisquePct: number, partMinNonCotePct: number, partFondsEurosPct: number): Observable<unknown> {
    return this.http.put(`${this.base}/gestion/grille/${id}`, { partMinFaibleRisquePct, partMinNonCotePct, partFondsEurosPct });
  }

  modifierQuota(profil: ProfilTest, partMinNonCotePct: number, partFondsEurosPct: number): Observable<unknown> {
    return this.http.put(`${this.base}/gestion/quotas/${profil}`, { partMinNonCotePct, partFondsEurosPct });
  }

  modifierMinimumParSupport(minimumParSupport: number): Observable<unknown> {
    return this.http.put(`${this.base}/gestion/gestion-libre`, { minimumParSupport });
  }

  valeursParDefaut(): Observable<ParametresTest> {
    return this.http.post<ParametresTest>(`${this.base}/gestion/valeurs-par-defaut`, {});
  }

  tarifs(): Observable<ConditionsTarifaires[]> {
    return this.http.get<ConditionsTarifaires[]>(`${this.base}/tarifs`);
  }

  modifierTaux(produit: ProduitTest, type: TypeFrais, tauxPct: number): Observable<ConditionsTarifaires> {
    return this.http.put<ConditionsTarifaires>(`${this.base}/tarifs/${produit}/${type}`, { tauxPct });
  }

  tauxInitiaux(): Observable<ConditionsTarifaires[]> {
    return this.http.post<ConditionsTarifaires[]>(`${this.base}/tarifs/valeurs-initiales`, {});
  }

  tauxDuContrat(numero: string): Observable<TauxDuContrat[]> {
    return this.http.get<TauxDuContrat[]>(`${this.base}/tarifs/contrat`, { params: { numero } });
  }

  reprendreTaux(): Observable<RepriseTaux> {
    return this.http.post<RepriseTaux>(`${this.base}/gestion/reprise-taux`, {});
  }

  fraisMandat(): Observable<FraisMandatTest> {
    return this.http.get<FraisMandatTest>(`${this.base}/gestion/frais`);
  }

  calculerFrais(): Observable<FraisMandatTest> {
    return this.http.post<FraisMandatTest>(`${this.base}/gestion/frais/annee`, {});
  }

  /** dateNaissance (AAAA-MM-JJ) : facultative, tirée au hasard par le serveur si elle est vide. */
  creerCliente(profil: ProfilTest, motDePasse: string, confirmation: string, dateNaissance: string): Observable<ClienteDeTest> {
    return this.http.post<ClienteDeTest>(`${this.base}/clientes`, { profil, motDePasse, confirmation, ...(dateNaissance && { dateNaissance }) });
  }

  supprimerFrais(contrat: string): Observable<FraisMandatTest> {
    return this.http.delete<FraisMandatTest>(`${this.base}/gestion/frais`, { params: { contrat } });
  }

  signalements(): Observable<SignalementTest[]> {
    return this.http.get<SignalementTest[]>(`${this.base}/gestion/signalements`);
  }

  creerContrat(identifiant: string, produit: ProduitTest): Observable<ContratTest> {
    return this.http.post<ContratTest>(`${this.base}/gestion/contrats`, { identifiant, produit });
  }

  verser(numeroContrat: string, montant: number): Observable<VersementReparti> {
    return this.http.post<VersementReparti>(`${this.base}/gestion/versements`, { numeroContrat, id: crypto.randomUUID(), montant });
  }

  adequation(identifiant: string): Observable<RapportTest[]> {
    return this.http.get<RapportTest[]>(`${this.base}/adequation`, { params: { identifiant } });
  }

  controlePpe(identifiant: string): Observable<{ resultat: ResultatControle }> {
    return this.http.get<{ resultat: ResultatControle }>(`${this.base}/controle-ppe`, { params: { identifiant } });
  }

  choisirControlePpe(identifiant: string, resultat: ResultatControle): Observable<{ resultat: ResultatControle }> {
    return this.http.put<{ resultat: ResultatControle }>(`${this.base}/controle-ppe`, { identifiant, resultat });
  }

  /** CU-343 / CU-620 : bénéficiaires de la clause en vigueur, sans leur nom. */
  acceptations(contrat: string): Observable<AcceptationTest[]> {
    return this.http.get<AcceptationTest[]>(`${this.base}/clauses-deces`, { params: { contrat } });
  }

  choisirAcceptation(numeroContrat: string, rang: number, accepte: boolean): Observable<AcceptationTest[]> {
    return this.http.put<AcceptationTest[]>(`${this.base}/clauses-deces`, { numeroContrat, rang, accepte });
  }

  /** CU-543 scénario 3 : panne du prochain versement libre de la cliente (local, dev, qualif). */
  panneVersement(identifiant: string): Observable<{ armee: boolean }> {
    return this.http.get<{ armee: boolean }>(`${this.base}/panne-versement`, { params: { identifiant } });
  }

  choisirPanneVersement(identifiant: string, armee: boolean): Observable<{ armee: boolean }> {
    return this.http.put<{ armee: boolean }>(`${this.base}/panne-versement`, { identifiant, armee });
  }

  /** CU-354 : sources de Mon patrimoine en panne pour la cliente (local, dev, qualif). */
  pannesPatrimoine(identifiant: string): Observable<PannesPatrimoine> {
    return this.http.get<PannesPatrimoine>(`${this.base}/panne-patrimoine`, { params: { identifiant } });
  }

  choisirPannePatrimoine(identifiant: string, source: string, enPanne: boolean): Observable<PannesPatrimoine> {
    return this.http.put<PannesPatrimoine>(`${this.base}/panne-patrimoine`, { identifiant, source, enPanne });
  }

  /** CU-709 : un seul contrat de la cliente en panne. */
  choisirPanneContrat(identifiant: string, numeroContrat: string, enPanne: boolean): Observable<PannesPatrimoine> {
    return this.http.put<PannesPatrimoine>(`${this.base}/panne-patrimoine/contrat`, { identifiant, numeroContrat, enPanne });
  }

  /** CU-619 : appels avec la session (PO, 24/12/2026). */
  antivirus(identifiant: string): Observable<{ resultat: ResultatAntivirus }> {
    return this.http.get<{ resultat: ResultatAntivirus }>(`${this.base}/antivirus`, { params: { identifiant }, withCredentials: true });
  }

  choisirAntivirus(identifiant: string, resultat: ResultatAntivirus): Observable<{ resultat: ResultatAntivirus }> {
    return this.http.put<{ resultat: ResultatAntivirus }>(`${this.base}/antivirus`, { identifiant, resultat }, { withCredentials: true });
  }

  assureur(identifiant: string): Observable<ScenarioAssureurTest> {
    return this.http.get<ScenarioAssureurTest>(`${this.base}/assureur`, { params: { identifiant }, withCredentials: true });
  }

  choisirAssureur(identifiant: string, reponse: ReponseAssureur, nouveauTarif: number | null): Observable<ScenarioAssureurTest> {
    return this.http.put<ScenarioAssureurTest>(`${this.base}/assureur`, { identifiant, reponse, nouveauTarif }, { withCredentials: true });
  }

  assurancesImmobilier(identifiant: string): Observable<DemandeAssuranceTest[]> {
    return this.http.get<DemandeAssuranceTest[]>(`${this.base}/assurances-immobilier`, { params: { identifiant }, withCredentials: true });
  }

  repondreAssurance(numero: number, identifiant: string, reponse: ReponseAssureur, nouveauTarif: number | null): Observable<DemandeAssuranceTest[]> {
    return this.http.post<DemandeAssuranceTest[]>(`${this.base}/assurances-immobilier/${numero}/reponse`, { identifiant, reponse, nouveauTarif }, { withCredentials: true });
  }

  /** Sans liste de garanties : accepté. */
  etudierContrat(numero: number, identifiant: string, garanties: string[] | null, texte: string): Observable<DemandeAssuranceTest[]> {
    return this.http.post<DemandeAssuranceTest[]>(`${this.base}/assurances-immobilier/${numero}/contrat`, { identifiant, accepte: garanties === null, garanties, texte }, { withCredentials: true });
  }

  documentsImmobilier(identifiant: string): Observable<DossierDocumentsTest[]> {
    return this.http.get<DossierDocumentsTest[]>(`${this.base}/documents-immobilier`, { params: { identifiant }, withCredentials: true });
  }

  /** Sans raison : accepté. */
  deciderDocument(id: number, identifiant: string, raison: RaisonRemplacement | null): Observable<DossierDocumentsTest[]> {
    return this.http.post<DossierDocumentsTest[]>(`${this.base}/documents-immobilier/${id}/decision`, { identifiant, accepte: raison === null, raison }, { withCredentials: true });
  }

  ppe(): Observable<EtatPpe> {
    return this.http.get<EtatPpe>(`${this.base}/ppe`);
  }

  virementsAValider(): Observable<VirementsAValider> {
    return this.http.get<VirementsAValider>(`${this.base}/virements-a-valider`);
  }

  /** L'ouverture est notée par le serveur : obligatoire avant de décider. */
  ouvrirJustificatif(id: number): Observable<Blob> {
    return this.http.post(`${this.base}/virements-a-valider/${id}/justificatif`, null, { responseType: 'blob' });
  }

  deciderVirement(id: number, accord: boolean, motif: string): Observable<VirementsAValider> {
    return this.http.post<VirementsAValider>(`${this.base}/virements-a-valider/${id}/decision`, { accord, motif });
  }

  retarderVirement(id: number): Observable<VirementsAValider> {
    return this.http.post<VirementsAValider>(`${this.base}/virements-a-valider/${id}/retard`, null);
  }

  totauxVirements(identifiant: string): Observable<TotauxVirements> {
    return this.http.get<TotauxVirements>(`${this.base}/virements-a-valider/fictifs`, { params: { identifiant } });
  }

  ajouterVirementFictif(identifiant: string, le: string, montant: string): Observable<TotauxVirements> {
    return this.http.post<TotauxVirements>(`${this.base}/virements-a-valider/fictifs`, { identifiant, le, montant });
  }

  effacerVirementsFictifs(identifiant: string): Observable<TotauxVirements> {
    return this.http.delete<TotauxVirements>(`${this.base}/virements-a-valider/fictifs`, { params: { identifiant } });
  }

  deciderPpe(id: number, accord: boolean, responsable: string, motif: string): Observable<DemandePpe> {
    return this.http.post<DemandePpe>(`${this.base}/ppe/${id}/decision`, { accord, responsable, motif });
  }

  clorePpe(id: number): Observable<DemandePpe> {
    return this.http.post<DemandePpe>(`${this.base}/ppe/${id}/cloture`, {});
  }

  ppeLivretA(): Observable<PpeLivretA[]> {
    return this.http.get<PpeLivretA[]>(`${this.base}/livret-a/identite`);
  }

  journal(): Observable<LigneJournal[]> {
    return this.http.get<LigneJournal[]>(`${this.base}/journal`);
  }

  livretA(identifiant: string): Observable<DemarcheLivretA> {
    return this.http.get<DemarcheLivretA>(`${this.base}/livret-a`, { params: { identifiant } });
  }

  compte(identifiant: string): Observable<CompteTest> {
    return this.http.get<CompteTest>(`${this.base}/virements`, { params: { identifiant } });
  }
}

/** Message du refus du serveur, sinon un texte général. */
export function messageRefus(refus: HttpErrorResponse, parDefaut = 'Page de test indisponible dans cet environnement ou pour le moment.'): string {
  const message: unknown = (refus.error as { message?: unknown } | null)?.message;
  return typeof message === 'string' ? message : parDefaut;
}

/** Nombre saisi (virgule ou point) ; null si la saisie n'est pas un nombre positif ou nul à deux décimales au plus. */
export function nombreSaisi(saisie: string): number | null {
  const texte = saisie.replace(/\s/g, '').replace(',', '.');
  return /^\d{1,9}(\.\d{1,2})?$/.test(texte) ? Number(texte) : null;
}

export const enEuros = (montant: number): string =>
  `${montant.toLocaleString('fr-FR', { minimumFractionDigits: 2, maximumFractionDigits: 2 }).replace(/[\u202f\u00a0]/g, ' ')} €`;

export const enPourcent = (valeur: number): string => `${valeur.toLocaleString('fr-FR', { maximumFractionDigits: 2 })} %`;

/** Taux affiché à deux décimales ; null : « Non renseigné ». */
export const enTaux = (taux: number | null): string =>
  taux === null ? 'Non renseigné' : `${taux.toLocaleString('fr-FR', { minimumFractionDigits: 2, maximumFractionDigits: 2 })} %`;

/** Date AAAA-MM-JJ affichée JJ/MM/AAAA. */
export const enJour = (date: string): string => date.split('-').reverse().join('/');

export const leDate = (date: string | null): string =>
  date ? new Date(date).toLocaleString('fr-FR', { dateStyle: 'short', timeStyle: 'short', timeZone: 'Europe/Paris' }) : '—';

/** Mise en page commune des pages de test. */
export const STYLE_TEST = `
  main { max-width: 1120px; margin: 0 auto; padding: 32px 16px 64px; font-family: system-ui, -apple-system, "Segoe UI", Roboto, sans-serif; color: #0f1b33; line-height: 1.5; }
  a { color: #0b2545; font-weight: 700; }
  h1 { color: #0b2545; margin: 20px 0 8px; }
  h2 { color: #0b2545; margin: 28px 0 8px; font-size: 20px; }
  .tableau { position: relative; overflow-x: auto; border: 1px solid #e5eaf3; border-radius: 10px; }
  table { border-collapse: collapse; width: 100%; font-size: 14px; font-variant-numeric: tabular-nums; }
  th, td { text-align: left; vertical-align: top; padding: 8px 12px; border-bottom: 1px solid #eef1f5; }
  th { background: #f4f6fa; }
  .droite { text-align: right; white-space: nowrap; }
  form.ligne, .ligne { display: flex; flex-wrap: wrap; gap: 12px; align-items: flex-end; margin: 12px 0; }
  label { display: grid; gap: 4px; font-weight: 700; font-size: 14px; }
  input, select { padding: 8px 10px; border: 1px solid #b7c3d9; border-radius: 8px; font: inherit; font-weight: 400; }
  input.court { width: 80px; }
  button { padding: 9px 16px; border-radius: 8px; border: 1px solid #0b2545; background: #0b2545; color: #fff; font: inherit; font-weight: 700; cursor: pointer; }
  button.secondaire { background: #fff; color: #0b2545; }
  button:disabled { opacity: 0.55; cursor: default; }
  .aide { color: #4b587a; max-width: 80ch; }
  .erreur { color: #b42318; font-weight: 700; }
  .succes { color: #067647; font-weight: 700; }
  .etiquette { display: inline-block; padding: 1px 9px; border-radius: 999px; background: #eef2f9; font-size: 13px; font-weight: 700; }
  .etiquette.alerte { background: #fdecea; color: #8a1c12; }
  .masque { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap; }
`;
