package com.example.compteunique.souscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.beneficiaire.CodesSms;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.clausedeces.Beneficiaire;
import com.example.compteunique.clausedeces.Clause;
import com.example.compteunique.clausedeces.ClauseStandard;
import com.example.compteunique.clausedeces.TypeClause;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.compte.Mouvement;
import com.example.compteunique.compte.MouvementRepository;
import com.example.compteunique.conformite.Controle;
import com.example.compteunique.conformite.ControleConformite;
import com.example.compteunique.conformite.ControleConformite.Verdict;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.decouverte.DocumentsProduits;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.fiscalite.Fiscalite;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeDeGestion.ChoixRefuse;
import com.example.compteunique.gestion.ModeDeGestion.LigneContrat;
import com.example.compteunique.gestion.ModeDeGestion.LigneVersementLibre;
import com.example.compteunique.gestion.ModeGestion;
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.gestion.RepartitionGestionLibre;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilClientService.Statut;
import com.example.compteunique.profil.ProfilKyc;
import com.example.compteunique.profil.Reponses;
import com.example.compteunique.souscription.GestionAvantSignature.DemandeGestion;
import com.example.compteunique.souscription.SouscriptionService.DemandeVersement;
import com.example.compteunique.souscription.SouscriptionService.Etape;
import com.example.compteunique.souscription.SouscriptionService.Etat;
import com.example.compteunique.souscription.SouscriptionService.VersionsVues;
import com.example.compteunique.tarifs.TauxDuContrat;
import com.example.compteunique.tarifs.TauxDuContrat.FraisAffiche;
import com.example.compteunique.tarifs.TypeFrais;

// CU-312 (PER-04) et CU-330 (AV-01) : critères d'acceptation de la souscription et du premier versement.
class SouscriptionServiceTest {

	private static final ZonedDateTime DEBUT = ZonedDateTime.of(2026, 11, 27, 10, 0, 0, 0, DateMetier.PARIS);
	private static final UUID CLIENTE = UUID.randomUUID();
	private static final String JETON = "jeton";
	private static final String VERSION = "AV-2026-12-03-2";
	private static final String BON_CODE = "123456";
	private static final String MAUVAIS_CODE = "654321";
	private static final BigDecimal CINQ_CENTS = new BigDecimal("500");
	private static final Produit PER = Produit.PER;
	private static final Produit AV = Produit.AV;

	private final CompteService comptes = mock(CompteService.class);
	private final CompteRepository comptesVerrouilles = mock(CompteRepository.class);
	private final MouvementRepository mouvements = mock(MouvementRepository.class);
	private final DossierRepository dossiers = mock(DossierRepository.class);
	private final ProfilClientService profils = mock(ProfilClientService.class);
	private final ModeDeGestion gestion = mock(ModeDeGestion.class);
	private final CodesSms codes = mock(CodesSms.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final SouscriptionRepository souscriptions = mock(SouscriptionRepository.class);
	private final BeneficiaireClauseRepository clauses = mock(BeneficiaireClauseRepository.class);
	private final DocumentsProduits documents = mock(DocumentsProduits.class);
	private final ControleConformite conformite = mock(ControleConformite.class);
	private final TauxDuContrat tarifs = mock(TauxDuContrat.class);
	private final Compte compte = mock(Compte.class);
	private final AtomicReference<ZonedDateTime> maintenant = new AtomicReference<>(DEBUT);
	/** Version des conditions en vigueur (CU-539). */
	private final AtomicReference<String> version = new AtomicReference<>(VERSION);
	private final List<Souscription> base = new ArrayList<>();
	private final List<BeneficiaireClause> baseClauses = new ArrayList<>();

	/** PER-08 (CU-315) : estimation fiscale ; ses règles sont testées dans FiscaliteTest. */
	private final Fiscalite fiscalite = mock(Fiscalite.class);

	/** CU-528 : règles testées dans GestionAvantSignatureTest ; ici, une répartition de 100 % sur le fonds en euros. */
	private final RepartitionGestionLibre libre = mock(RepartitionGestionLibre.class);
	private final RepartitionChoisieRepository repartitions = mock(RepartitionChoisieRepository.class);
	private final AtomicReference<String> support = new AtomicReference<>("FONDS_EUROS");
	private final GestionAvantSignature gestionChoisie = new GestionAvantSignature(gestion, libre, repartitions,
			conformite, mock(CatalogueService.class), dateMetier);

	/** CU-343 : interrupteur « beneficiaires-deces », désactivé par défaut comme avant ce lot. */
	private final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);

	private final SouscriptionService service = new SouscriptionService(comptes, comptesVerrouilles, mouvements,
			dossiers, profils, gestion, gestionChoisie, codes, dateMetier, souscriptions, clauses, documents, conformite, tarifs,
			fiscalite, fonctionnalites);

	@BeforeEach
	void cliente() {
		when(fiscalite.confirmer(any(), any(), any(), any(), any(), any(), any())).thenReturn(true);
		when(tarifs.versionASouscrire(any())).thenAnswer(appel -> version.get());
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(compte.getId()).thenReturn(7L);
		when(compte.getDossierId()).thenReturn(3L);
		when(compte.isActif()).thenReturn(true);
		when(compte.getSoldeCentimes()).thenReturn(100_000L);
		when(comptes.compteCourant(JETON)).thenReturn(compte);
		when(comptesVerrouilles.verrouiller(7L)).thenReturn(Optional.of(compte));
		Dossier dossier = mock(Dossier.class);
		when(dossier.getDateNaissance()).thenReturn(LocalDate.of(1980, 11, 28));
		when(dossiers.findById(3L)).thenReturn(Optional.of(dossier));
		when(dateMetier.maintenant()).thenAnswer(appel -> maintenant.get());
		when(gestion.profilParDefaut("EQUILIBRE")).thenReturn(ProfilGestion.EQUILIBRE);
		when(codes.envoyer(eq(compte), any())).thenAnswer(appel -> CodesSms.hacher(BON_CODE));
		when(gestion.repartirAvantContrat(any(), any(), any(), any(), any())).thenAnswer(appel -> List.of(
				new LigneVersementLibre(support.get(), appel.getArgument(4), false, new BigDecimal("100.00"))));
		// Comme la base : refuse une souscription sans montant ni origine (CU-521), attribue l'identifiant.
		when(souscriptions.saveAndFlush(any())).thenAnswer(appel -> {
			Souscription s = appel.getArgument(0);
			assertThat(s.getMontant()).as("montant obligatoire en base").isNotNull();
			assertThat(s.getOrigineFonds()).as("origine obligatoire en base").isNotNull();
			if (s.getId() == null) {
				ReflectionTestUtils.setField(s, "id", (long) base.size() + 1);
				base.add(s);
			}
			return s;
		});
		when(souscriptions.findByCustomerIdAndProduitAndStatut(eq(CLIENTE), any(), any()))
				.thenAnswer(appel -> souscription(appel.getArgument(1), appel.getArgument(2)));
		when(souscriptions.findWithLockByCustomerIdAndProduitAndStatut(eq(CLIENTE), any(), any()))
				.thenAnswer(appel -> souscription(appel.getArgument(1), appel.getArgument(2)));
		when(souscriptions.findFirstByCustomerIdAndProduitOrderByIdDesc(eq(CLIENTE), any()))
				.thenAnswer(appel -> derniere(appel.getArgument(1)));
		when(souscriptions.findWithLockById(any())).thenAnswer(
				appel -> base.stream().filter(s -> s.getId().equals(appel.getArgument(0))).findFirst());
		when(clauses.save(any())).thenAnswer(appel -> {
			baseClauses.add(appel.getArgument(0));
			return appel.getArgument(0);
		});
		doAnswer(appel -> baseClauses.removeIf(b -> ReflectionTestUtils.getField(b, "souscriptionId")
				.equals(appel.getArgument(0)))).when(clauses).supprimer(anyLong());
		when(clauses.findBySouscriptionIdOrderByRang(anyLong())).thenAnswer(appel -> baseClauses.stream()
				.filter(b -> ReflectionTestUtils.getField(b, "souscriptionId").equals(appel.getArgument(0))).toList());
		when(conformite.utiliser(any())).thenReturn(true);
		when(conformite.etatSouscription(any())).thenReturn(Optional.empty());
		profilValide(true);
		when(documents.peutContinuer(eq(CLIENTE), any())).thenReturn(true);
	}

	private Optional<Souscription> souscription(Produit produit) {
		return derniere(produit);
	}

	private Optional<Souscription> souscription(Produit produit, String statut) {
		return base.stream().filter(s -> s.getProduit() == produit && s.getStatut().equals(statut)).findFirst();
	}

	private Optional<Souscription> derniere(Produit produit) {
		return base.stream().filter(s -> s.getProduit() == produit).reduce((a, b) -> b);
	}

	private void profilValide(boolean valide) {
		ProfilKyc kyc = mock(ProfilKyc.class);
		Reponses reponses = mock(Reponses.class);
		when(reponses.anneeDepartRetraite()).thenReturn(2041);
		when(kyc.getReponses()).thenReturn(reponses);
		when(kyc.getProfilInvestisseur()).thenReturn("EQUILIBRE");
		when(profils.profilValide(CLIENTE)).thenReturn(valide ? Optional.of(kyc) : Optional.empty());
		when(profils.statut(CLIENTE)).thenReturn(valide ? Statut.VALIDE : Statut.A_REVALIDER);
	}

	private void avancer(int minutes) {
		maintenant.set(maintenant.get().plusMinutes(minutes));
	}

	private static DemandeVersement versement(String montant, String origine, String precision,
			Beneficiaire... beneficiaires) {
		return new DemandeVersement(montant == null ? null : new BigDecimal(montant), origine, precision, null,
				List.of(beneficiaires));
	}

	private static Beneficiaire beneficiaire(String nom, String part) {
		return new Beneficiaire(nom, "Léa", LocalDate.of(2010, 5, 1), new BigDecimal(part));
	}

	private Etat verser(Produit produit, DemandeVersement demande) {
		return service.choisirVersement(JETON, produit, demande);
	}

	private Etat souscrire(Produit produit, DemandeVersement demande) {
		verser(produit, demande);
		service.envoyerCode(JETON, produit);
		return signer(produit, BON_CODE, VERSION);
	}

	/** Signe en renvoyant la version de la gestion affichée au récapitulatif, comme l'écran. */
	private Etat signer(Produit produit, String code, String conditions) {
		Etat etat = service.etat(JETON, produit);
		GestionAvantSignature.Vue vue = etat.gestion();
		return service.signer(JETON, produit, etat.souscriptionId(), code, new VersionsVues(conditions, vue == null ? null : vue.version()));
	}

	private static DemandeRefusee refus(Runnable action) {
		try {
			action.run();
		} catch (DemandeRefusee refus) {
			return refus;
		}
		throw new AssertionError("refus attendu");
	}

	private void verifierPremierVersement(Etat signe) {
		verify(gestion).passerVersementLibre(signe.numeroContrat(),
				ContratsSouscrits.idPremierVersement(signe.numeroContrat()), List.of(new LigneVersementLibre("FONDS_EUROS",
						new BigDecimal("500.00"), false, new BigDecimal("100.00"))));
	}

	@Test
	@DisplayName("PER-02 / AV-02 : documents pas lus (adresse /souscrire tapée) : l'état le signale, le versement et la "
			+ "signature sont refusés, rien n'est débité ni créé")
	void documentsNonLus() {
		Etat saisi = verser(AV, versement("500", "REVENUS", null));
		assertThat(saisi.documentsLus()).isTrue();
		service.envoyerCode(JETON, AV);
		when(documents.peutContinuer(CLIENTE, DocumentsProduits.Produit.AV)).thenReturn(false);

		assertThat(service.etat(JETON, AV).documentsLus()).isFalse();
		assertThat(refus(() -> verser(AV, versement("500", "REVENUS", null))).getMessage())
				.isEqualTo(SouscriptionService.DOCUMENTS_REQUIS);
		assertThat(refus(() -> signer(AV, BON_CODE, VERSION)).getMessage())
				.isEqualTo(SouscriptionService.DOCUMENTS_REQUIS);
		verify(compte, never()).debiter(anyLong(), any());
		verify(gestion, never()).initialiser(any(), any(), any(), anyInt(), any(), any(), any());
	}

	@Test
	@DisplayName("PER critère 1 (et CU-521) : profil validé, versement de 500 € enregistré, signature par code SMS : "
			+ "contrat créé, compte courant débité, versement placé sur le compartiment 1")
	void souscriptionPer() {
		// Lot 5 : profil de gestion annoncé avant la signature (règle PER-07 / AV-07 du module Gestion).
		assertThat(service.etat(JETON, PER).profilGestionParDefaut()).isEqualTo(ProfilGestion.EQUILIBRE);
		Etat saisi = verser(PER, versement("500", "REVENUS", null));
		assertThat(saisi.etape()).isEqualTo(Etape.SIGNATURE);
		assertThat(saisi.montant()).isEqualByComparingTo("500");
		Etat envoye = service.envoyerCode(JETON, PER);
		assertThat(envoye.codeEnvoyeLe()).isNotNull();

		Etat signe = signer(PER, BON_CODE, VERSION);

		assertThat(signe.etape()).isEqualTo(Etape.SIGNEE);
		assertThat(signe.numeroContrat()).startsWith("PER-");
		verify(compte).debiter(eq(50_000L), any());
		ArgumentCaptor<Mouvement> mouvement = ArgumentCaptor.forClass(Mouvement.class);
		verify(mouvements).save(mouvement.capture());
		assertThat(mouvement.getValue().isSortant()).isTrue();
		assertThat(mouvement.getValue().getBeneficiaire()).isEqualTo("PER Hi-Tech Bank " + signe.numeroContrat());
		verify(gestion).initialiser(signe.numeroContrat(), CLIENTE, PER, 2041, "EQUILIBRE", ModeGestion.PILOTEE,
				ProfilGestion.EQUILIBRE);
		verifierPremierVersement(signe);
		Souscription enBase = base.get(0);
		assertThat(enBase.getCompartiment()).isEqualTo((short) 1);
		assertThat(enBase.getAgeTitulaire()).isNull();
		assertThat(enBase.getOrigineFonds()).isEqualTo("REVENUS");
	}

	@Test
	@DisplayName("AV critère 1 : signature par code SMS et versement de 500 € : contrat créé, versement enregistré avec "
			+ "l'âge de la titulaire, sans compartiment")
	void souscriptionAssuranceVie() {
		Etat signe = souscrire(AV, versement("500", "EPARGNE", null, beneficiaire("Martin", "60"),
				beneficiaire("Durand", "40")));

		assertThat(signe.numeroContrat()).startsWith("AV-");
		Souscription enBase = base.get(0);
		// Née le 28/11/1980, signature le 27/11/2026 : 45 ans (anniversaire le lendemain).
		assertThat(enBase.getAgeTitulaire()).isEqualTo((short) 45);
		assertThat(enBase.getCompartiment()).isNull();
		verify(gestion).initialiser(signe.numeroContrat(), CLIENTE, AV, 2041, "EQUILIBRE", ModeGestion.PILOTEE,
				ProfilGestion.EQUILIBRE);
		verifierPremierVersement(signe);
		ArgumentCaptor<Mouvement> mouvement = ArgumentCaptor.forClass(Mouvement.class);
		verify(mouvements).save(mouvement.capture());
		assertThat(mouvement.getValue().getBeneficiaire()).startsWith("Assurance vie Hi-Tech Bank AV-");
		assertThat(signe.beneficiaires()).extracting(Beneficiaire::nom).containsExactly("Martin", "Durand");
		assertThat(baseClauses).allSatisfy(b -> assertThat(b.getVersion()).isEqualTo(1));
	}

	@Test
	@DisplayName("AV : quotes-parts qui ne totalisent pas 100 % : « Les quotes-parts doivent totaliser 100 % » ; ligne "
			+ "incomplète refusée")
	void quotesParts() {
		assertThat(refus(() -> verser(AV, versement("500", "REVENUS", null, beneficiaire("Martin", "60"),
				beneficiaire("Durand", "30")))).getMessage()).isEqualTo("Les quotes-parts doivent totaliser 100 %");
		assertThat(refus(() -> verser(AV, versement("500", "REVENUS", null, beneficiaire(" ", "100")))).getMessage())
				.isEqualTo(Clause.BENEFICIAIRE_INCOMPLET);
		assertThat(refus(() -> verser(AV, versement("500", "REVENUS", null,
				new Beneficiaire("Martin", "Léa", null, new BigDecimal("100"))))).getMessage())
				.isEqualTo(Clause.BENEFICIAIRE_INCOMPLET);
		assertThat(refus(() -> verser(AV, versement("500", "REVENUS", null, beneficiaire("Martin", "0")))).getMessage())
				.isEqualTo(Clause.BENEFICIAIRE_INCOMPLET);
		Beneficiaire[] onze = new Beneficiaire[11];
		java.util.Arrays.fill(onze, beneficiaire("Martin", "1"));
		assertThat(refus(() -> verser(AV, versement("500", "REVENUS", null, onze))).getMessage())
				.isEqualTo(Clause.TROP_DE_BENEFICIAIRES);
		assertThat(base).isEmpty();
	}

	@Test
	@DisplayName("AV : clause laissée vide : contrat créé sans bénéficiaire (le capital entrera dans la succession) ; "
			+ "une nouvelle saisie remplace la clause")
	void clauseVide() {
		verser(AV, versement("500", "REVENUS", null, beneficiaire("Martin", "100")));
		assertThat(baseClauses).hasSize(1);

		Etat etat = verser(AV, versement("500", "REVENUS", null));

		assertThat(etat.beneficiaires()).isEmpty();
		service.envoyerCode(JETON, AV);
		assertThat(signer(AV, BON_CODE, VERSION).etape()).isEqualTo(Etape.SIGNEE);
		assertThat(baseClauses).isEmpty();
	}

	private void interrupteur(boolean actif) {
		when(fonctionnalites.etats()).thenReturn(Map.of("beneficiaires-deces", actif));
	}

	private static DemandeVersement avecClause(TypeClause type, Beneficiaire... beneficiaires) {
		return new DemandeVersement(new BigDecimal("500"), "REVENUS", null, type, List.of(beneficiaires));
	}

	@Test
	@DisplayName("CU-343 : interrupteur désactivé : l'assurance vie garde ses personnes nommées et ne propose pas la clause "
			+ "standard ; la clause standard est refusée avec l'étape à corriger")
	void clauseStandardFermee() {
		interrupteur(false);
		Etat etat = verser(AV, avecClause(null, beneficiaire("Martin", "100")));
		assertThat(etat.typeClause()).isEqualTo(TypeClause.NOMMEE);
		assertThat(etat.clauseStandard()).isNull();

		DemandeRefusee refus = refus(() -> verser(AV, avecClause(TypeClause.STANDARD)));

		assertThat(refus.getMessage()).isEqualTo(SouscriptionService.CLAUSE_INDISPONIBLE);
		assertThat(((GestionRefusee) refus).getEtape()).isEqualTo(GestionRefusee.EtapeACorriger.VERSEMENT);
	}

	@Test
	@DisplayName("CU-343 : clause standard choisie avec son texte ; changer de type annule le code et l'accord d'un "
			+ "responsable ; renvoyer le même type ne change rien")
	void typeDeClauseEtCode() {
		interrupteur(true);
		Etat etat = verser(AV, avecClause(TypeClause.STANDARD));
		assertThat(etat.typeClause()).isEqualTo(TypeClause.STANDARD);
		assertThat(etat.texteClause()).isEqualTo(ClauseStandard.ACTUELLE.texte());
		assertThat(etat.clauseStandard()).isEqualTo(ClauseStandard.ACTUELLE);
		service.envoyerCode(JETON, AV);

		assertThat(verser(AV, avecClause(TypeClause.STANDARD)).codeEnvoyeLe()).isNotNull();
		verify(conformite, never()).nouvelleSaisie(any());

		Etat aucun = verser(AV, avecClause(TypeClause.AUCUN));
		assertThat(aucun.typeClause()).isEqualTo(TypeClause.AUCUN);
		assertThat(aucun.codeEnvoyeLe()).isNull();
		verify(conformite).nouvelleSaisie(1L);
	}

	@Test
	@DisplayName("Précision 3 : même clause sans tenir compte des accents ni de l'ordre : code conservé, orthographe à jour")
	void memeClauseAutreOrthographe() {
		interrupteur(true);
		verser(AV, avecClause(TypeClause.NOMMEE, beneficiaire("Lefevre", "60"), beneficiaire("Martin", "40")));
		service.envoyerCode(JETON, AV);

		Etat etat = verser(AV, avecClause(null, beneficiaire("MARTIN", "40"), beneficiaire("Lefèvre", "60")));

		assertThat(etat.codeEnvoyeLe()).isNotNull();
		assertThat(etat.beneficiaires()).extracting(Beneficiaire::nom).containsExactly("MARTIN", "Lefèvre");
		assertThat(baseClauses).hasSize(2);
	}

	@Test
	@DisplayName("Nouveaux refus à la souscription, même interrupteur désactivé : date future, personne en double")
	void nouveauxRefus() {
		interrupteur(false);
		assertThat(refus(() -> verser(AV, avecClause(null, new Beneficiaire("Martin", "Léa",
				DEBUT.toLocalDate().plusDays(1), new BigDecimal("100"))))).getMessage()).isEqualTo(Clause.NAISSANCE_FUTURE);
		assertThat(refus(() -> verser(AV, avecClause(null, beneficiaire("Martin", "50"), beneficiaire("martin", "50"))))
				.getMessage()).isEqualTo(Clause.EN_DOUBLE);
		assertThat(base).isEmpty();
	}

	@Test
	@DisplayName("Précision 5 : interrupteur désactivé après le choix de la clause standard : ni code ni signature, retour au "
			+ "versement, clause conservée tant que la cliente n'a pas refait son choix")
	void interrupteurDesactiveEnCours() {
		interrupteur(true);
		verser(AV, avecClause(TypeClause.STANDARD));
		service.envoyerCode(JETON, AV);
		interrupteur(false);

		for (Runnable action : List.<Runnable>of(() -> signer(AV, BON_CODE, VERSION),
				() -> service.verifierAvantCode(JETON, AV))) {
			assertThat(refus(action)).isInstanceOfSatisfying(GestionRefusee.class, r -> {
				assertThat(r.getMessage()).isEqualTo(SouscriptionService.CLAUSE_INDISPONIBLE);
				assertThat(r.getEtape()).isEqualTo(GestionRefusee.EtapeACorriger.VERSEMENT);
			});
		}
		assertThat(service.etat(JETON, AV).typeClause()).isEqualTo(TypeClause.STANDARD);
		verify(compte, never()).debiter(anyLong(), any());

		verser(AV, avecClause(TypeClause.AUCUN));
		service.envoyerCode(JETON, AV);
		assertThat(signer(AV, BON_CODE, VERSION).etape()).isEqualTo(Etape.SIGNEE);
	}

	@Test
	@DisplayName("CU-620 : PER signé avec la clause standard, avec deux personnes ou sans bénéficiaire")
	void perAvecClause() {
		interrupteur(true);
		assertThat(verser(PER, versement("500", "REVENUS", null)).typeClause()).isEqualTo(TypeClause.AUCUN);
		assertThat(verser(PER, avecClause(TypeClause.STANDARD)).texteClause()).isEqualTo(ClauseStandard.ACTUELLE.texte());
		Etat nommee = verser(PER, avecClause(TypeClause.NOMMEE, beneficiaire("Martin", "60"), beneficiaire("Petit", "40")));
		assertThat(nommee.typeClause()).isEqualTo(TypeClause.NOMMEE);
		assertThat(baseClauses).hasSize(2);
		service.envoyerCode(JETON, PER);

		Etat signee = signer(PER, BON_CODE, VERSION);

		assertThat(signee.etape()).isEqualTo(Etape.SIGNEE);
		assertThat(signee.beneficiaires()).extracting(Beneficiaire::nom).containsExactly("Martin", "Petit");
	}

	@Test
	@DisplayName("CU-620 : interrupteur désactivé : PER sans clause comme avant ; des bénéficiaires sont refusés, jamais ignorés")
	void perInterrupteurDesactive() {
		interrupteur(false);
		assertThat(refus(() -> verser(PER, avecClause(null, beneficiaire("Martin", "100")))).getMessage())
				.isEqualTo(SouscriptionService.CLAUSE_INDISPONIBLE);
		Etat etat = verser(PER, versement("500", "REVENUS", null));
		assertThat(etat.typeClause()).isEqualTo(TypeClause.AUCUN);
		assertThat(etat.clauseStandard()).isNull();
	}

	@Test
	@DisplayName("CU-620, précision 5 : bénéficiaires d'un PER choisis avant la désactivation : signature refusée, clause "
			+ "conservée, puis signature possible après un nouveau choix")
	void perInterrupteurDesactiveEnCours() {
		interrupteur(true);
		verser(PER, avecClause(TypeClause.NOMMEE, beneficiaire("Martin", "100")));
		service.envoyerCode(JETON, PER);
		interrupteur(false);

		assertThat(refus(() -> signer(PER, BON_CODE, VERSION))).isInstanceOfSatisfying(GestionRefusee.class, r -> {
			assertThat(r.getMessage()).isEqualTo(SouscriptionService.CLAUSE_INDISPONIBLE);
			assertThat(r.getEtape()).isEqualTo(GestionRefusee.EtapeACorriger.VERSEMENT);
		});
		assertThat(baseClauses).hasSize(1);
		verify(compte, never()).debiter(anyLong(), any());

		verser(PER, avecClause(TypeClause.AUCUN));
		service.envoyerCode(JETON, PER);
		assertThat(signer(PER, BON_CODE, VERSION).etape()).isEqualTo(Etape.SIGNEE);
	}

	@Test
	@DisplayName("Critère profil (PER 2, AV 9 et 10) : profil à compléter ou à revalider : souscription refusée, rien "
			+ "d'enregistré ; profil expiré avant la signature : aucun versement, souscription en cours conservée")
	void profilNonValide() {
		verser(AV, versement("500", "REVENUS", null));
		service.envoyerCode(JETON, AV);
		profilValide(false);

		assertThat(refus(() -> signer(AV, BON_CODE, VERSION)).getMessage())
				.isEqualTo(SouscriptionService.PROFIL_REQUIS);
		DemandeRefusee refus = refus(() -> verser(PER, versement("500", "REVENUS", null)));
		assertThat(refus.getStatut()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(refus.getMessage()).isEqualTo(SouscriptionService.PROFIL_REQUIS);
		verify(compte, never()).debiter(anyLong(), any());
		verify(gestion, never()).initialiser(any(), any(), any(), any(), any(), any(), any());
		assertThat(service.etat(JETON, AV).etape()).isEqualTo(Etape.SIGNATURE);
		assertThat(service.etat(JETON, AV).profil()).isEqualTo(Statut.A_REVALIDER);
	}

	@Test
	@DisplayName("Origine des fonds absente, ou « autre » sans précision : la cliente ne peut pas continuer")
	void origineDesFonds() {
		assertThat(refus(() -> verser(PER, versement("500", null, null))).getMessage())
				.isEqualTo(SouscriptionService.ORIGINE_REQUISE);
		assertThat(refus(() -> verser(PER, versement("500", "LOTO", null))).getMessage())
				.isEqualTo(SouscriptionService.ORIGINE_REQUISE);
		assertThat(refus(() -> verser(AV, versement("500", "AUTRE", "  "))).getMessage())
				.isEqualTo(SouscriptionService.PRECISION_REQUISE);

		Etat etat = verser(PER, versement("500", "AUTRE", " Prime de départ "));

		assertThat(etat.originePrecision()).isEqualTo("Prime de départ");
	}

	@Test
	@DisplayName("Versement sous 100 € : message propre à chaque produit ; montant invalide ou supérieur au solde refusé")
	void montant() {
		assertThat(refus(() -> verser(PER, versement("99.99", "REVENUS", null))).getMessage())
				.isEqualTo("Le premier versement minimum est de 100 €");
		assertThat(refus(() -> verser(AV, versement("99.99", "REVENUS", null))).getMessage())
				.isEqualTo("Le versement initial minimum est de 100 €");
		assertThat(refus(() -> verser(PER, versement("100.001", "REVENUS", null))).getMessage())
				.isEqualTo(SouscriptionService.MONTANT_INVALIDE);
		assertThat(refus(() -> verser(PER, versement(null, "REVENUS", null))).getMessage())
				.isEqualTo(SouscriptionService.MONTANT_INVALIDE);
		assertThat(refus(() -> verser(PER, versement("1000.01", "REVENUS", null))).getMessage())
				.isEqualTo(SouscriptionService.SOLDE_INSUFFISANT);
		assertThat(verser(PER, versement("100", "REVENUS", null)).montant()).isEqualByComparingTo("100");
	}

	@Test
	@DisplayName("Code erroné : signature refusée, un nouveau code peut être demandé puis signé")
	void codeErrone() {
		verser(PER, versement("500", "REVENUS", null));
		service.envoyerCode(JETON, PER);

		assertThat(refus(() -> signer(PER, MAUVAIS_CODE, VERSION)).getMessage())
				.isEqualTo(SouscriptionService.CODE_INCORRECT);

		assertThat(base.get(0).getCodesFaux()).isEqualTo(1);
		service.envoyerCode(JETON, PER);
		assertThat(signer(PER, BON_CODE, VERSION).etape()).isEqualTo(Etape.SIGNEE);
	}

	@Test
	@DisplayName("Code saisi après 5 minutes : signature refusée, un nouveau code peut être demandé")
	void codeExpire() {
		verser(AV, versement("500", "REVENUS", null));
		service.envoyerCode(JETON, AV);
		avancer(6);

		DemandeRefusee refus = refus(() -> signer(AV, BON_CODE, VERSION));

		assertThat(refus.getStatut()).isEqualTo(HttpStatus.GONE);
		assertThat(refus(() -> signer(AV, BON_CODE, VERSION)).getMessage())
				.isEqualTo(SouscriptionService.CODE_REQUIS);
		service.envoyerCode(JETON, AV);
		assertThat(signer(AV, BON_CODE, VERSION).etape()).isEqualTo(Etape.SIGNEE);
	}

	@Test
	@DisplayName("Trois codes erronés : signature bloquée pendant 30 minutes, puis de nouveau possible")
	void blocage() {
		verser(PER, versement("500", "REVENUS", null));
		service.envoyerCode(JETON, PER);
		refus(() -> signer(PER, MAUVAIS_CODE, VERSION));
		refus(() -> signer(PER, MAUVAIS_CODE, VERSION));

		DemandeRefusee troisieme = refus(() -> signer(PER, MAUVAIS_CODE, VERSION));

		assertThat(troisieme.getStatut()).isEqualTo(HttpStatus.LOCKED);
		assertThat(troisieme.getMessage()).isEqualTo("Trois codes erronés : la signature est bloquée jusqu'à 10 h 30.");
		avancer(29);
		assertThat(refus(() -> service.envoyerCode(JETON, PER)).getStatut()).isEqualTo(HttpStatus.LOCKED);
		assertThat(refus(() -> signer(PER, BON_CODE, VERSION)).getStatut()).isEqualTo(HttpStatus.LOCKED);
		avancer(1);
		service.envoyerCode(JETON, PER);
		assertThat(base.get(0).getCodesFaux()).isZero();
		assertThat(signer(PER, BON_CODE, VERSION).etape()).isEqualTo(Etape.SIGNEE);
	}

	@Test
	@DisplayName("Un nouveau montant annule le code déjà envoyé ; sans versement, pas de code")
	void nouveauMontant() {
		assertThat(refus(() -> service.envoyerCode(JETON, PER)).getMessage())
				.isEqualTo(SouscriptionService.VERSEMENT_REQUIS);
		verser(PER, versement("500", "REVENUS", null));
		service.envoyerCode(JETON, PER);

		verser(PER, versement("300", "REVENUS", null));

		assertThat(refus(() -> signer(PER, BON_CODE, VERSION)).getMessage())
				.isEqualTo(SouscriptionService.CODE_REQUIS);
		assertThat(base).hasSize(1);
	}

	@Test
	@DisplayName("Solde devenu insuffisant à la signature : refus, rien n'est débité")
	void soldeInsuffisantALaSignature() {
		verser(PER, versement("500", "REVENUS", null));
		service.envoyerCode(JETON, PER);
		when(compte.getSoldeCentimes()).thenReturn(10_000L);

		assertThat(refus(() -> signer(PER, BON_CODE, VERSION)).getMessage())
				.isEqualTo(SouscriptionService.SOLDE_INSUFFISANT);
		verify(compte, never()).debiter(anyLong(), any());
	}

	@Test
	@DisplayName("CU-705 : cliente qui a déjà un contrat : jamais « signée » ; son contrat est listé, une nouvelle "
			+ "souscription est acceptée")
	void dejaUnContrat() {
		contratExistant(AV, "AV-TEST-1");

		Etat etat = service.etat(JETON, AV);

		assertThat(etat.etape()).isEqualTo(Etape.VERSEMENT);
		assertThat(etat.numeroContrat()).isNull();
		assertThat(etat.montant()).isNull();
		assertThat(etat.contrats()).extracting(LigneContrat::numeroContrat).containsExactly("AV-TEST-1");
		assertThat(service.etat(JETON, PER).contrats()).isEmpty();
		assertThat(verser(AV, versement("500", "REVENUS", null)).etape()).isEqualTo(Etape.SIGNATURE);
	}

	private void contratExistant(Produit produit, String numero) {
		when(gestion.contratsDe(CLIENTE)).thenReturn(List.of(new LigneContrat(produit, numero, DEBUT.toOffsetDateTime(),
				ModeGestion.PILOTEE, ProfilGestion.EQUILIBRE)));
	}

	@Test
	@DisplayName("CU-705 : deux PER et deux assurances vie : numéros différents, la première souscription est inchangée, "
			+ "la confirmation porte le numéro et le montant du nouveau contrat")
	void deuxiemeContrat() {
		for (Produit produit : List.of(PER, AV)) {
			Etat premier = souscrire(produit, versement("300", "REVENUS", null));
			// Rechargement après la signature : aucune confirmation, aucun ancien montant.
			assertThat(service.etat(JETON, produit)).satisfies(e -> {
				assertThat(e.etape()).isEqualTo(Etape.VERSEMENT);
				assertThat(e.montant()).isNull();
			});
			Etat second = souscrire(produit, versement("500", "REVENUS", null));

			assertThat(second.etape()).isEqualTo(Etape.SIGNEE);
			assertThat(second.numeroContrat()).isNotEqualTo(premier.numeroContrat());
			assertThat(second.montant()).isEqualByComparingTo("500");
			assertThat(base).filteredOn(s -> premier.numeroContrat().equals(s.getNumeroContrat())).singleElement()
					.satisfies(s -> assertThat(s.getMontant()).isEqualByComparingTo("300"));
			DocumentsProduits.Produit lus = DocumentsProduits.Produit.valueOf(produit.name());
			verify(documents).rattacher(CLIENTE, lus, second.souscriptionId());
			verify(documents).servir(CLIENTE, lus, second.souscriptionId());
			// Contrôle de conformité propre à chaque souscription.
			verify(conformite).utiliser(premier.souscriptionId());
			verify(conformite).utiliser(second.souscriptionId());
		}
	}

	@Test
	@DisplayName("CU-705 : confirmation : documents « Lus » ; la souscription suivante repart avec des documents à relire")
	void documentsLusALaConfirmation() {
		doAnswer(appel -> when(documents.peutContinuer(eq(CLIENTE), any())).thenReturn(false)).when(documents)
				.servir(any(), any(), any());

		assertThat(souscrire(AV, versement("500", "REVENUS", null)).documentsLus()).isTrue();
		assertThat(service.etat(JETON, AV).documentsLus()).isFalse();
	}

	@Test
	@DisplayName("CU-705 : signature envoyée deux fois : même confirmation, un seul contrat et un seul débit")
	void signatureEnvoyeeDeuxFois() {
		Etat signee = souscrire(AV, versement("500", "REVENUS", null));

		Etat encore = service.signer(JETON, AV, signee.souscriptionId(), BON_CODE, new VersionsVues(VERSION, null));

		assertThat(encore.etape()).isEqualTo(Etape.SIGNEE);
		assertThat(encore.numeroContrat()).isEqualTo(signee.numeroContrat());
		verify(compte, times(1)).debiter(anyLong(), any());
	}

	@Test
	@DisplayName("CU-705 : souscription d'une autre cliente : ni signature ni abandon, même refus qu'une inconnue")
	void souscriptionDUneAutreCliente() {
		Souscription autre = new Souscription(UUID.randomUUID(), AV, DEBUT.toOffsetDateTime());
		autre.versement(CINQ_CENTS, "REVENUS", null);
		souscriptions.saveAndFlush(autre);

		for (Long id : new Long[] { autre.getId(), 99L, null }) {
			assertThat(refus(() -> service.abandonner(JETON, AV, id)).getMessage())
					.isEqualTo(SouscriptionService.VERSEMENT_REQUIS);
			assertThat(refus(() -> service.signer(JETON, AV, id, BON_CODE, new VersionsVues(VERSION, null))).getMessage())
					.isEqualTo(SouscriptionService.VERSEMENT_REQUIS);
		}
		assertThat(autre.getStatut()).isEqualTo(Souscription.EN_COURS);
	}

	@Test
	@DisplayName("CU-705 : abandon : rien n'est débité, bénéficiaires et précision effacés, le reste gardé ; plus de signature")
	void abandon() {
		Long id = verser(AV, versement("500", "AUTRE", "Vente d'un tableau", beneficiaire("Martin", "100")))
				.souscriptionId();
		service.envoyerCode(JETON, AV);

		Etat apres = service.abandonner(JETON, AV, id);

		assertThat(apres.etape()).isEqualTo(Etape.VERSEMENT);
		assertThat(apres.souscriptionId()).isNull();
		Souscription abandonnee = base.getFirst();
		assertThat(abandonnee.getStatut()).isEqualTo(Souscription.ABANDONNEE);
		assertThat(abandonnee.getAbandonneeLe()).isEqualTo(DEBUT.toOffsetDateTime());
		assertThat(abandonnee.getMontant()).isEqualByComparingTo("500");
		assertThat(abandonnee.getOrigineFonds()).isEqualTo("AUTRE");
		assertThat(abandonnee.getOriginePrecision()).isNull();
		assertThat(abandonnee.getCodeHache()).isNull();
		assertThat(baseClauses).isEmpty();
		verify(documents).servir(CLIENTE, DocumentsProduits.Produit.AV, id);
		assertThat(refus(() -> service.signer(JETON, AV, id, BON_CODE, new VersionsVues(VERSION, null))).getMessage())
				.isEqualTo("Cette souscription a été abandonnée. Aucun contrat n'est créé et rien n'est débité.");
		// Deuxième envoi de l'abandon : sans effet.
		service.abandonner(JETON, AV, id);
		verify(clauses, times(2)).supprimer(id); // une saisie, un abandon
		verify(compte, never()).debiter(anyLong(), any());
	}

	@Test
	@DisplayName("CU-705 : abandon après 3 codes faux : la nouvelle souscription reste bloquée jusqu'à la même heure")
	void abandonPendantLeBlocage() {
		Long id = verser(PER, versement("500", "REVENUS", null)).souscriptionId();
		service.envoyerCode(JETON, PER);
		for (int essai = 0; essai < 3; essai++) {
			refus(() -> signer(PER, MAUVAIS_CODE, VERSION));
		}
		OffsetDateTime fin = base.getFirst().getBloqueeJusquAu();
		avancer(10);
		service.abandonner(JETON, PER, id);

		assertThat(verser(PER, versement("300", "REVENUS", null)).bloqueeJusquAu()).isEqualTo(fin);
		assertThat(refus(() -> service.verifierAvantCode(JETON, PER)).getStatut()).isEqualTo(HttpStatus.LOCKED);
		avancer(21);
		service.envoyerCode(JETON, PER);
		assertThat(signer(PER, BON_CODE, VERSION).etape()).isEqualTo(Etape.SIGNEE);
	}

	@Test
	@DisplayName("CU-705 : 2 codes faux, abandon, nouvelle souscription, 1 code faux : blocage de 30 minutes")
	void codesFauxGardesApresAbandon() {
		Long id = verser(AV, versement("500", "REVENUS", null)).souscriptionId();
		service.envoyerCode(JETON, AV);
		refus(() -> signer(AV, MAUVAIS_CODE, VERSION));
		refus(() -> signer(AV, MAUVAIS_CODE, VERSION));
		service.abandonner(JETON, AV, id);

		verser(AV, versement("300", "REVENUS", null));
		service.envoyerCode(JETON, AV);
		assertThat(refus(() -> signer(AV, MAUVAIS_CODE, VERSION)).getStatut()).isEqualTo(HttpStatus.LOCKED);
		assertThat(derniere(AV).orElseThrow().getBloqueeJusquAu()).isEqualTo(DEBUT.plusMinutes(30).toOffsetDateTime());
	}

	@Test
	@DisplayName("CU-705 : abandon refusé pendant une attente, un blocage, sans réponse ou après un refus de conformité "
			+ "(souscription ou supports)")
	void abandonRefuseParLaConformite() {
		Long id = verser(AV, versement("500", "REVENUS", null)).souscriptionId();
		for (Controle.Statut statut : List.of(Controle.Statut.ATTENTE_RESPONSABLE, Controle.Statut.BLOQUE,
				Controle.Statut.EN_ATTENTE, Controle.Statut.REFUSE)) {
			Optional<Verdict> arret = Optional.of(new Verdict(statut, "arrêt"));
			when(conformite.etatSouscription(id)).thenReturn(arret);
			assertThat(refus(() -> service.abandonner(JETON, AV, id)).getMessage()).isEqualTo("Vous ne pouvez pas "
					+ "abandonner cette souscription : une vérification est en cours ou n'a pas abouti.");
			when(conformite.etatSouscription(id)).thenReturn(Optional.empty());
			when(conformite.etatProposition(CLIENTE, AV, null)).thenReturn(arret);
			assertThat(refus(() -> service.abandonner(JETON, AV, id)).getMessage())
					.isEqualTo(SouscriptionService.ABANDON_IMPOSSIBLE);
			when(conformite.etatProposition(CLIENTE, AV, null)).thenReturn(Optional.empty());
		}
		assertThat(base.getFirst().getStatut()).isEqualTo(Souscription.EN_COURS);
		// Contrat déjà signé : pas d'abandon.
		service.envoyerCode(JETON, AV);
		signer(AV, BON_CODE, VERSION);
		assertThat(refus(() -> service.abandonner(JETON, AV, id)).getMessage()).isEqualTo(SouscriptionService.DEJA_SIGNEE);
	}

	@Test
	@DisplayName("CU-705 : accord sur les supports : celui du produit pour le premier contrat, propre à la souscription ensuite")
	void porteeDesSupports() {
		assertThat(service.porteeDesSupports(JETON, AV)).isNull();
		Long id = verser(AV, versement("500", "REVENUS", null)).souscriptionId();
		assertThat(service.verifierAvantGestion(JETON, AV).porteeDesSupports()).isNull();

		contratExistant(AV, "AV-1");
		assertThat(service.porteeDesSupports(JETON, AV)).isEqualTo(id);
		assertThat(service.verifierAvantGestion(JETON, AV).porteeDesSupports()).isEqualTo(id);
	}

	@Test
	@SuppressWarnings("unchecked")
	@DisplayName("Le SMS nomme le contrat à signer et la validité de 5 minutes")
	void texteDuSms() {
		verser(AV, versement("500", "REVENUS", null));
		ArgumentCaptor<UnaryOperator<String>> texte = ArgumentCaptor.forClass(UnaryOperator.class);
		service.envoyerCode(JETON, AV);
		verify(codes).envoyer(eq(compte), texte.capture());
		assertThat(texte.getValue().apply("111111")).contains("assurance vie", "111111", "5 minutes");
	}

	@Test
	@DisplayName("CU-539 : au récapitulatif avant signature, l'état porte les frais des conditions en vigueur du produit")
	void fraisAuRecapitulatif() {
		List<FraisAffiche> frais = List.of(new FraisAffiche(TypeFrais.UNITES_DE_COMPTE, new BigDecimal("0.65")),
				new FraisAffiche(TypeFrais.GESTION_PILOTEE, new BigDecimal("0.20")));
		when(tarifs.fraisASouscrire(AV, SouscriptionService.typesDeFrais(null))).thenReturn(frais);
		verser(AV, versement("500", "REVENUS", null));

		Etat etat = service.etat(JETON, AV);

		assertThat(etat.etape()).isEqualTo(Etape.SIGNATURE);
		assertThat(etat.frais()).isEqualTo(frais);
		assertThat(etat.versionConditions()).isEqualTo(VERSION);
	}

	@Test
	@DisplayName("CU-539 (PO 03/12/2026) : tarif changé entre l'affichage du récapitulatif et la signature → signature "
			+ "refusée (409, « Les frais de votre contrat ont été mis à jour… »), ni contrat ni débit, code toujours "
			+ "valable ; après le nouvel affichage, signature acceptée")
	void tarifChangeAvantLaSignature() {
		verser(AV, versement("500", "REVENUS", null));
		String vue = service.etat(JETON, AV).versionConditions();
		service.envoyerCode(JETON, AV);
		version.set("AV-2026-12-04");

		DemandeRefusee refus = refus(() -> signer(AV, BON_CODE, vue));

		assertThat(refus.getStatut()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(refus.getMessage())
				.isEqualTo("Les frais de votre contrat ont été mis à jour. Vérifiez-les avant de signer.");
		verify(compte, never()).debiter(anyLong(), any());
		verify(gestion, never()).initialiser(any(), any(), any(), any(), any(), any(), any());
		assertThat(base.getFirst().estSignee()).isFalse();
		assertThat(base.getFirst().getCodesFaux()).isZero();
		assertThat(refus(() -> signer(AV, BON_CODE, null)).getMessage())
				.isEqualTo(SouscriptionService.FRAIS_MIS_A_JOUR);

		Etat nouvelAffichage = service.etat(JETON, AV);
		assertThat(nouvelAffichage.versionConditions()).isEqualTo("AV-2026-12-04");
		assertThat(signer(AV, BON_CODE, nouvelAffichage.versionConditions()).etape())
				.isEqualTo(Etape.SIGNEE);
	}

	@Test
	@DisplayName("PER-08 (CU-315) : versement initial PER, part déductible estimée au récapitulatif (encaissement le jour "
			+ "de la signature) puis enregistrée à la signature avec le numéro du contrat")
	void estimationFiscalePer() {
		Fiscalite.Estimation estimation = mock(Fiscalite.Estimation.class);
		when(fiscalite.estimer(any(), any(), any(), any(), any(), any(), any())).thenReturn(estimation);
		when(fiscalite.lire(eq(Fiscalite.Origine.SOUSCRIPTION), any())).thenReturn(Optional.of(estimation));

		Etat recap = verser(PER, versement("500", "REVENUS", null));
		service.envoyerCode(JETON, PER);
		Etat signe = signer(PER, BON_CODE, VERSION);

		String reference = base.getFirst().getId().toString();
		LocalDate jour = maintenant.get().toLocalDate();
		assertThat(recap.estimationFiscale()).isSameAs(estimation);
		assertThat(signe.estimationFiscale()).isSameAs(estimation);
		verify(fiscalite, atLeastOnce()).estimer(eq(CLIENTE), any(), eq(Fiscalite.Origine.SOUSCRIPTION), eq(reference),
				eq(null), argThat(m -> m.compareTo(new BigDecimal("500")) == 0), eq(jour));
		verify(fiscalite).confirmer(eq(CLIENTE), any(), eq(Fiscalite.Origine.SOUSCRIPTION), eq(reference), eq(null), any(),
				eq(jour));
		verify(fiscalite).signer(Fiscalite.Origine.SOUSCRIPTION, reference, signe.numeroContrat());
	}

	@Test
	@DisplayName("PER-08 (CU-315, décision F) : estimation fiscale changée depuis le récapitulatif : refus avant le code, "
			+ "ni débit ni contrat ; assurance vie : aucune estimation")
	void estimationFiscaleChangee() {
		verser(PER, versement("500", "REVENUS", null));
		service.envoyerCode(JETON, PER);
		when(fiscalite.confirmer(any(), any(), any(), any(), any(), any(), any())).thenReturn(false);

		DemandeRefusee refus = refus(() -> signer(PER, BON_CODE, VERSION));

		assertThat(refus.getStatut()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(refus.getMessage()).isEqualTo(SouscriptionService.ESTIMATION_CHANGEE);
		verify(compte, never()).debiter(anyLong(), any());
		verify(gestion, never()).initialiser(any(), any(), any(), any(), any(), any(), any());
		verify(fiscalite, never()).signer(any(), any(), any());
		assertThat(base.getFirst().estSignee()).isFalse();
		assertThat(base.getFirst().getCodesFaux()).isZero();

		Etat av = souscrire(AV, versement("500", "REVENUS", null));
		assertThat(av.estimationFiscale()).isNull();
		verify(fiscalite, never()).estimer(any(), any(), eq(Fiscalite.Origine.SOUSCRIPTION),
				eq(souscription(AV).orElseThrow().getId().toString()), any(), any(), any());
	}

	@Test
	@DisplayName("CU-10 : sans contrôle favorable de cette souscription, aucune signature : ni débit ni contrat")
	void signatureSansControle() {
		verser(PER, versement("500", "REVENUS", null));
		service.envoyerCode(JETON, PER);
		when(conformite.utiliser(any())).thenReturn(false);

		assertThat(refus(() -> signer(PER, BON_CODE, VERSION)).getMessage())
				.isEqualTo(SouscriptionService.CODE_REQUIS);
		assertThat(base.getFirst().estSignee()).isFalse();
		assertThat(service.etat(JETON, PER).codeEnvoyeLe()).isNull();
	}

	@Test
	@DisplayName("CU-503 : PPE en attente : l'état porte le message, une nouvelle saisie est refusée")
	void etatEnAttente() {
		verser(PER, versement("500", "REVENUS", null));
		when(conformite.etatSouscription(1L)).thenReturn(Optional.of(new ControleConformite.Verdict(
				com.example.compteunique.conformite.Controle.Statut.ATTENTE_RESPONSABLE, "m")));
		assertThat(service.etat(JETON, PER).messageControle()).isEqualTo("m");
		assertThat(service.etat(JETON, PER).statutControle()).isEqualTo("ATTENTE_RESPONSABLE");
		assertThat(service.verifierAvantCode(JETON, PER).souscriptionId()).isEqualTo(1L);

		org.mockito.Mockito.doThrow(new DemandeRefusee(org.springframework.http.HttpStatus.CONFLICT, "m"))
				.when(conformite).nouvelleSaisie(1L);
		assertThat(refus(() -> verser(PER, versement("600", "REVENUS", null))).getMessage()).isEqualTo("m");
	}

	private Etat choisir(Produit produit, ModeGestion mode, ProfilGestion profil) {
		return service.choisirGestion(JETON, produit, new DemandeGestion(mode, profil, null));
	}

	@Test
	@DisplayName("CU-528 règles 3 et 8 : mode choisi enregistré avec sa date ; un changement de gestion ou de montant "
			+ "annule le code et l'accord d'un responsable ; la même saisie renvoyée ne change rien")
	void choixDeGestionEtCode() {
		verser(AV, versement("500", "REVENUS", null, beneficiaire("Martin", "100")));
		service.envoyerCode(JETON, AV);

		Etat choisi = choisir(AV, ModeGestion.PILOTEE, ProfilGestion.PRUDENT);

		assertThat(choisi.codeEnvoyeLe()).isNull();
		assertThat(choisi.gestion().profil()).isEqualTo(ProfilGestion.PRUDENT);
		assertThat(choisi.gestion().choisieLe()).isEqualTo(DEBUT.toOffsetDateTime());
		verify(conformite).nouvelleSaisie(1L);

		service.envoyerCode(JETON, AV);
		assertThat(choisir(AV, ModeGestion.PILOTEE, ProfilGestion.PRUDENT).codeEnvoyeLe()).isNotNull();
		assertThat(verser(AV, versement("500.0", "REVENUS", null, beneficiaire("Martin", "100"))).codeEnvoyeLe())
				.isNotNull();
		verify(conformite).nouvelleSaisie(1L);

		assertThat(verser(AV, versement("600", "REVENUS", null, beneficiaire("Martin", "100"))).codeEnvoyeLe()).isNull();
		verify(conformite, times(2)).nouvelleSaisie(1L);
		assertThat(base.getFirst().getModeGestion()).isEqualTo(ModeGestion.PILOTEE);
	}

	@Test
	@DisplayName("CU-528 règle 11 : souscription commencée sans mode : confirmer la gestion pilotée par défaut garde le code "
			+ "et l'accord d'un responsable")
	void confirmerLeDefaut() {
		verser(PER, versement("500", "REVENUS", null));
		service.envoyerCode(JETON, PER);
		assertThat(service.etat(JETON, PER).gestion().choisieLe()).isNull();

		Etat confirme = choisir(PER, ModeGestion.PILOTEE, null);

		assertThat(confirme.codeEnvoyeLe()).isNotNull();
		assertThat(confirme.gestion().choisieLe()).isNotNull();
		verify(conformite, never()).nouvelleSaisie(any());
		assertThat(signer(PER, BON_CODE, VERSION).gestion().mode()).isEqualTo(ModeGestion.PILOTEE);
	}

	@Test
	@DisplayName("CU-528 règle 12 : demande en attente ou refusée par un responsable : la même saisie passe par le contrôle, "
			+ "qui refuse pendant l'attente et rouvre une demande refusée")
	void demandeArretee() {
		verser(PER, versement("500", "REVENUS", null));
		when(conformite.etatSouscription(1L)).thenReturn(Optional.of(new Verdict(Controle.Statut.REFUSE, "refusée")));

		verser(PER, versement("500", "REVENUS", null));
		choisir(PER, ModeGestion.PILOTEE, null);
		service.verifierAvantGestion(JETON, PER);

		verify(conformite, times(2)).nouvelleSaisie(1L);
		verify(conformite).refuserPendantAttente(1L);
	}

	@Test
	@DisplayName("CU-528 : mandat choisi puis montant trop faible : montant accepté, étape à corriger, ni code ni signature")
	void choixQuiNeConvientPlus() {
		verser(PER, versement("500", "REVENUS", null));
		choisir(PER, ModeGestion.MANDAT, ProfilGestion.EQUILIBRE);
		service.envoyerCode(JETON, PER);
		when(gestion.repartirAvantContrat(any(), any(), any(), any(), any())).thenThrow(new ChoixRefuse("minimum"));

		Etat etat = service.etat(JETON, PER);
		assertThat(etat.gestion().refus()).isEqualTo("minimum");
		assertThat(etat.gestion().etapeACorriger()).isEqualTo(GestionRefusee.EtapeACorriger.GESTION);
		assertThat(refus(() -> service.verifierAvantCode(JETON, PER)).getMessage()).isEqualTo("minimum");
		assertThat(refus(() -> signer(PER, BON_CODE, VERSION))).isInstanceOf(GestionRefusee.class)
				.hasMessage("minimum");
		assertThat(base.getFirst().getCodeHache()).isNull();
		verify(compte, never()).debiter(anyLong(), any());
	}

	@Test
	@DisplayName("CU-528 : répartition changée par le catalogue ou la grille : refus, nouveau code, accord conservé")
	void repartitionChangeeDepuisLeRecapitulatif() {
		verser(AV, versement("500", "REVENUS", null));
		String vue = service.etat(JETON, AV).gestion().version();
		service.envoyerCode(JETON, AV);
		support.set("QZ0000000215");

		assertThat(refus(() -> service.signer(JETON, AV, 1L, BON_CODE, new VersionsVues(VERSION, vue))).getMessage())
				.isEqualTo(SouscriptionService.GESTION_CHANGEE);

		assertThat(refus(() -> signer(AV, BON_CODE, VERSION)).getMessage()).isEqualTo(SouscriptionService.CODE_REQUIS);
		verify(conformite, never()).nouvelleSaisie(any());
		verify(compte, never()).debiter(anyLong(), any());
		service.envoyerCode(JETON, AV);
		assertThat(signer(AV, BON_CODE, VERSION).etape()).isEqualTo(Etape.SIGNEE);
	}

	@Test
	@DisplayName("CU-528 règle 7 : frais du mode choisi")
	void fraisDuMode() {
		assertThat(SouscriptionService.typesDeFrais(ModeGestion.MANDAT)).containsExactly(TypeFrais.MANDAT);
		assertThat(SouscriptionService.typesDeFrais(ModeGestion.LIBRE)).doesNotContain(TypeFrais.GESTION_PILOTEE);
		assertThat(SouscriptionService.typesDeFrais(null)).isEqualTo(SouscriptionService.typesDeFrais(ModeGestion.PILOTEE));
	}

}
