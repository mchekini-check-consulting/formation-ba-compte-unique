package com.example.compteunique.gestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.catalogue.Adequation;
import com.example.compteunique.catalogue.Adequation.SupportInadapte;
import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.CatalogueService.SupportUc;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.catalogue.SupportsEligibles;
import com.example.compteunique.catalogue.SupportsEligibles.SupportEligible;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.gestion.ModeDeGestion.LigneVersementLibre;
import com.example.compteunique.gestion.RepartitionGestionLibre.Choix;
import com.example.compteunique.gestion.RepartitionGestionLibre.Demande;
import com.example.compteunique.gestion.RepartitionGestionLibre.LigneChoisie;
import com.example.compteunique.gestion.RepartitionGestionLibre.Repartition;
import com.example.compteunique.gestion.RepartitionGestionLibre.RepartitionRefusee;
import com.example.compteunique.gestion.RepartitionGestionLibre.Saisie;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilKyc;

// GL-01 (CU-525) : critères d'acceptation et décisions PO du 03/12/2026 (base, catalogue et profil simulés).
class RepartitionGestionLibreTest {

	private static final String CONTRAT = "PER-1E093D88";
	private static final UUID CLIENTE = UUID.fromString("00000000-0000-0000-0000-000000000525");
	private static final String FE = FondsEuros.CODE;
	private static final String UC = "QZ0000000215";
	private static final String UC2 = "QZ0000000041";
	private static final String UC3 = "QZ0000000306";
	private static final String NON_COTE = "QZ0000000751";
	private static final String RETIRE = "QZ0000000999";
	private static final ZonedDateTime MAINTENANT = ZonedDateTime.of(2026, 12, 4, 9, 0, 0, 0, DateMetier.PARIS);

	private final ContratGestionRepository contrats = mock(ContratGestionRepository.class);
	private final ProfilClientService profils = mock(ProfilClientService.class);
	private final SupportsEligibles supports = mock(SupportsEligibles.class);
	private final CatalogueService catalogue = mock(CatalogueService.class);
	private final Adequation adequation = mock(Adequation.class);
	private final ParametreGestionLibreRepository parametres = mock(ParametreGestionLibreRepository.class);
	private final RepartitionLibreRepository repartitions = mock(RepartitionLibreRepository.class);
	private final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final ProfilKyc kyc = mock(ProfilKyc.class);
	private final List<RepartitionLibre> enBase = new ArrayList<>();
	private final Map<String, Boolean> interrupteurs = new HashMap<>();
	private final ParametreGestionLibre minimum = new ParametreGestionLibre(new BigDecimal("50.00"),
			MAINTENANT.toOffsetDateTime());

	private final RepartitionGestionLibre service = new RepartitionGestionLibre(contrats, profils, supports, catalogue,
			adequation, parametres, repartitions, fonctionnalites, dateMetier);

	@BeforeEach
	void contratEnGestionLibre() {
		ContratGestion contrat = new ContratGestion(CONTRAT, CLIENTE, Produit.PER, 2050, ProfilGestion.PRUDENT,
				MAINTENANT.toOffsetDateTime());
		ReflectionTestUtils.setField(contrat, "mode", ModeGestion.LIBRE);
		when(contrats.findByNumeroContrat(CONTRAT)).thenReturn(Optional.of(contrat));
		when(kyc.getProfilInvestisseur()).thenReturn("PRUDENT");
		when(profils.profilValide(CLIENTE)).thenReturn(Optional.of(kyc));
		interrupteurs.put(RepartitionGestionLibre.INTERRUPTEUR, true);
		when(fonctionnalites.etats()).thenReturn(interrupteurs);
		when(parametres.findById(ParametreGestionLibre.UNIQUE)).thenReturn(Optional.of(minimum));
		when(dateMetier.maintenant()).thenReturn(MAINTENANT);
		support(UC, "Crédit Euro ISR", true, false);
		support(UC2, "Monétaire Euro ISR", true, false);
		support(UC3, "Patrimoine Dynamique", true, false);
		support(NON_COTE, "Immobilier non coté", false, false);
		support(RETIRE, "Ancien support", true, true);
		when(supports.lister(Produit.PER, "PRUDENT")).thenReturn(List.of(eligible(UC, true), eligible(UC2, true),
				eligible(UC3, true), eligible(NON_COTE, false)));
		when(repartitions.findByNumeroContratOrderByRang(CONTRAT)).thenAnswer(appel -> List.copyOf(enBase));
		when(repartitions.save(any())).thenAnswer(appel -> {
			enBase.add(appel.getArgument(0));
			return appel.getArgument(0);
		});
	}

	private void support(String code, String nom, boolean cote, boolean retire) {
		when(catalogue.support(code)).thenReturn(Optional.of(new SupportUc(code, nom, "Obligations", "Crédit",
				"PER|AV", 2, cote, BigDecimal.ONE, retire, new BigDecimal("100"), LocalDate.of(2026, 12, 3), "EUR",
				"quotidienne", null, "Aurévia AM")));
	}

	private static SupportEligible eligible(String code, boolean cote) {
		return new SupportEligible(code, code, "Crédit", 2, BigDecimal.ONE, new BigDecimal("100"),
				LocalDate.of(2026, 12, 3), !cote, null, "quotidienne");
	}

	private void actuelle(Object... codesEtParts) {
		for (int i = 0; i < codesEtParts.length; i += 2) {
			enBase.add(new RepartitionLibre(CONTRAT, i / 2, (String) codesEtParts[i],
					new BigDecimal((String) codesEtParts[i + 1]), MAINTENANT.toOffsetDateTime()));
		}
	}

	private static Demande nouvelle(Saisie saisie, Object... codesEtValeurs) {
		List<LigneChoisie> lignes = new ArrayList<>();
		for (int i = 0; i < codesEtValeurs.length; i += 2) {
			lignes.add(new LigneChoisie((String) codesEtValeurs[i], new BigDecimal((String) codesEtValeurs[i + 1])));
		}
		return new Demande(Choix.NOUVELLE, saisie, lignes);
	}

	private Repartition repartir(String montant, Demande demande) {
		return service.repartir(CONTRAT, new BigDecimal(montant), demande);
	}

	private static String refus(Runnable action) {
		try {
			action.run();
		} catch (RepartitionRefusee | SupportInadapte refus) {
			return refus.getMessage();
		}
		throw new AssertionError("refus attendu");
	}

	@Test
	@DisplayName("Critère 1 : 1 000 € répartis 60 % fonds en euros / 40 % sur une unité de compte éligible → 600 € et "
			+ "400 €, parts enregistrées avec les lignes")
	void soixanteQuarante() {
		Repartition r = repartir("1000.00", nouvelle(Saisie.POURCENTAGE, FE, "60", UC, "40"));

		assertThat(r.choix()).isEqualTo(Choix.NOUVELLE);
		assertThat(r.lignes()).extracting(LigneVersementLibre::codeIsin, LigneVersementLibre::montant,
				LigneVersementLibre::partPct)
				.containsExactly(tuple(FE, new BigDecimal("600.00"), new BigDecimal("60.00")),
						tuple(UC, new BigDecimal("400.00"), new BigDecimal("40.00")));
		verify(adequation).controler(CLIENTE, Produit.PER, "PRUDENT", UC, "VERSEMENT");
	}

	@Test
	@DisplayName("Critère 2 : total différent de 100 % (en %) ou du montant versé (en €) → « La répartition doit "
			+ "totaliser 100 % »")
	void totalDifferentDeCent() {
		assertThat(refus(() -> repartir("1000.00", nouvelle(Saisie.POURCENTAGE, FE, "60", UC, "30"))))
				.isEqualTo("La répartition doit totaliser 100 %");
		assertThat(refus(() -> repartir("1000.00", nouvelle(Saisie.MONTANT, FE, "600", UC, "399.99"))))
				.isEqualTo("La répartition doit totaliser 100 %");
		assertThat(refus(() -> repartir("1000.00", new Demande(Choix.NOUVELLE, Saisie.POURCENTAGE, List.of()))))
				.isEqualTo("La répartition doit totaliser 100 %");
	}

	@Test
	@DisplayName("Critère 3 : versement de 500 € et une ligne de 30 € → « Le montant minimum par support est de 50 € »")
	void minimumParSupport() {
		assertThat(refus(() -> repartir("500.00", nouvelle(Saisie.MONTANT, FE, "470", UC, "30"))))
				.isEqualTo("Le montant minimum par support est de 50 €");
		assertThat(refus(() -> repartir("500.00", nouvelle(Saisie.POURCENTAGE, FE, "94", UC, "6"))))
				.isEqualTo("Le montant minimum par support est de 50 €");
	}

	@Test
	@DisplayName("Critère 4 : unité de compte devenue inadaptée au profil → « Ce support ne correspond pas à votre "
			+ "profil » (PER-03, refus tracé par le contrôle d'adéquation)")
	void supportInadapte() {
		doThrow(new SupportInadapte()).when(adequation).controler(CLIENTE, Produit.PER, "PRUDENT", UC, "VERSEMENT");

		assertThat(refus(() -> repartir("1000.00", nouvelle(Saisie.POURCENTAGE, FE, "60", UC, "40"))))
				.isEqualTo("Ce support ne correspond pas à votre profil");
	}

	@Test
	@DisplayName("Critère 5 : dernière répartition validée 60 % fonds en euros / 40 % unité de compte → proposée "
			+ "(« Selon ma répartition actuelle »), avec le nom des supports")
	void repartitionActuelleProposee() {
		actuelle(FE, "60.00", UC, "40.00");

		RepartitionGestionLibre.Etat etat = service.etat(CONTRAT);

		assertThat(etat.active()).isTrue();
		assertThat(etat.profilValide()).isTrue();
		assertThat(etat.minimumParSupport()).isEqualByComparingTo("50");
		assertThat(etat.actuelleIndisponible()).isNull();
		assertThat(etat.actuelle()).extracting(RepartitionGestionLibre.LigneActuelle::nom,
				RepartitionGestionLibre.LigneActuelle::partPct)
				.containsExactly(tuple("Fonds en euros", new BigDecimal("60.00")),
						tuple("Crédit Euro ISR", new BigDecimal("40.00")));
	}

	@Test
	@DisplayName("Critère 6 : « Selon ma répartition actuelle » sur 500 € → 300 € et 200 €, dernière répartition "
			+ "validée inchangée")
	void selonLaRepartitionActuelle() {
		actuelle(FE, "60.00", UC, "40.00");

		Repartition r = repartir("500.00", new Demande(Choix.ACTUELLE, null, null));

		assertThat(r.choix()).isEqualTo(Choix.ACTUELLE);
		assertThat(r.lignes()).extracting(LigneVersementLibre::codeIsin, LigneVersementLibre::montant)
				.containsExactly(tuple(FE, new BigDecimal("300.00")), tuple(UC, new BigDecimal("200.00")));
		verify(repartitions, never()).supprimer(anyString());
		verify(repartitions, never()).save(any());
	}

	@Test
	@DisplayName("Critère 7 : « Nouvelle répartition » 100 % sur une autre unité de compte → 500 € ; à la signature, "
			+ "elle remplace la dernière répartition validée")
	void nouvelleRepartitionValidee() {
		actuelle(FE, "60.00", UC, "40.00");
		Repartition r = repartir("500.00", nouvelle(Saisie.POURCENTAGE, UC2, "100"));
		assertThat(r.lignes()).extracting(LigneVersementLibre::codeIsin, LigneVersementLibre::montant)
				.containsExactly(tuple(UC2, new BigDecimal("500.00")));

		when(repartitions.findByNumeroContratOrderByRang(CONTRAT)).thenAnswer(appel -> List.copyOf(enBase));
		org.mockito.Mockito.doAnswer(appel -> {
			enBase.clear();
			return null;
		}).when(repartitions).supprimer(CONTRAT);
		service.valider(CONTRAT, r.lignes());

		assertThat(service.etat(CONTRAT).actuelle()).extracting(RepartitionGestionLibre.LigneActuelle::codeSupport,
				RepartitionGestionLibre.LigneActuelle::partPct).containsExactly(tuple(UC2, new BigDecimal("100.00")));
	}

	@Test
	@DisplayName("Critère 8 : répartition actuelle avec un support retiré du catalogue → « Selon ma répartition "
			+ "actuelle » non proposée, message « Un support de votre répartition n'est plus disponible… », refusée")
	void supportRetire() {
		actuelle(FE, "50.00", RETIRE, "50.00");

		assertThat(service.etat(CONTRAT).actuelleIndisponible()).isEqualTo(
				"Un support de votre répartition n'est plus disponible. Choisissez une nouvelle répartition.");
		assertThatThrownBy(() -> repartir("500.00", new Demande(Choix.ACTUELLE, null, null)))
				.isInstanceOf(RepartitionRefusee.class)
				.hasMessage("Un support de votre répartition n'est plus disponible. Choisissez une nouvelle répartition.")
				.satisfies(e -> assertThat(((RepartitionRefusee) e).isSupportIndisponible()).isTrue());
		assertThat(refus(() -> repartir("500.00", nouvelle(Saisie.POURCENTAGE, RETIRE, "100"))))
				.isEqualTo("Un support de votre répartition n'est plus disponible. Choisissez une nouvelle répartition.");
	}

	@Test
	@DisplayName("Critère 8 bis : répartition actuelle avec un support devenu inadapté au profil → non proposée, "
			+ "« Ce support ne correspond pas à votre profil »")
	void actuelleInadaptee() {
		actuelle(FE, "50.00", UC3, "50.00");
		when(supports.lister(Produit.PER, "PRUDENT")).thenReturn(List.of(eligible(UC, true)));

		assertThat(service.etat(CONTRAT).actuelleIndisponible()).isEqualTo("Ce support ne correspond pas à votre profil");
	}

	@Test
	@DisplayName("Critère 9 et cas PER-1E093D88 : contrat en gestion libre sans aucune répartition validée, 500 € → "
			+ "100 % fonds en euros ; « Selon ma répartition actuelle » impossible")
	void sansRepartitionValidee() {
		RepartitionGestionLibre.Etat etat = service.etat(CONTRAT);
		assertThat(etat.actuelle()).isEmpty();
		assertThat(etat.actuelleIndisponible()).isNull();

		Repartition r = repartir("500.00", null);

		assertThat(r.choix()).isEqualTo(Choix.FONDS_EUROS);
		assertThat(r.lignes()).containsExactly(new LigneVersementLibre(FE, new BigDecimal("500.00"), false,
				new BigDecimal("100.00")));
		assertThat(repartir("500.00", new Demande(Choix.FONDS_EUROS, null, null)).lignes()).hasSize(1);
		assertThat(refus(() -> repartir("500.00", new Demande(Choix.ACTUELLE, null, null))))
				.isEqualTo("Vous n'avez pas encore de répartition : choisissez une nouvelle répartition.");
	}

	@Test
	@DisplayName("Critère 10 : profil « à revalider » → fonds en euros seulement, même si une nouvelle répartition est "
			+ "envoyée ; interrupteur fermé : fonds en euros aussi (V5)")
	void profilNonValide() {
		when(profils.profilValide(CLIENTE)).thenReturn(Optional.empty());
		assertThat(service.etat(CONTRAT).profilValide()).isFalse();
		assertThat(repartir("500.00", nouvelle(Saisie.POURCENTAGE, UC, "100")).lignes())
				.extracting(LigneVersementLibre::codeIsin).containsExactly(FE);

		when(profils.profilValide(CLIENTE)).thenReturn(Optional.of(kyc));
		interrupteurs.put(RepartitionGestionLibre.INTERRUPTEUR, false);
		assertThat(repartir("500.00", nouvelle(Saisie.POURCENTAGE, UC, "100")).lignes())
				.extracting(LigneVersementLibre::codeIsin).containsExactly(FE);
		verify(adequation, never()).controler(any(), any(), any(), anyString(), anyString());
	}

	@Test
	@DisplayName("Critère 11 : minimum par support modifié dans les paramètres (70 €) → appliqué aux nouvelles "
			+ "répartitions sans changer le code")
	void minimumModifie() {
		minimum.modifier(new BigDecimal("70.00"), MAINTENANT.toOffsetDateTime());

		assertThat(refus(() -> repartir("500.00", nouvelle(Saisie.MONTANT, FE, "440", UC, "60"))))
				.isEqualTo("Le montant minimum par support est de 70 €");
		assertThat(repartir("500.00", nouvelle(Saisie.MONTANT, FE, "430", UC, "70")).lignes()).hasSize(2);
	}

	@Test
	@DisplayName("PO 03/12 : « Selon ma répartition actuelle » qui placerait moins de 50 € sur un support → refusée "
			+ "avec le message du PO")
	void actuelleSousLeMinimum() {
		actuelle(FE, "60.00", UC, "40.00");

		assertThat(refus(() -> repartir("100.00", new Demande(Choix.ACTUELLE, null, null))))
				.isEqualTo("Avec ce montant, votre répartition actuelle placerait moins de 50 € sur un support. "
						+ "Choisissez une nouvelle répartition ou augmentez le montant.");
	}

	@Test
	@DisplayName("PO 03/12 (centimes) : 33,33 % / 33,33 % / 33,34 % sur 100 € avec et sans fonds en euros → 33,33 / "
			+ "33,33 / 33,34 € ; sur 100,01 € le centime restant va au fonds en euros, sinon à la plus grosse ligne")
	void centimes() {
		minimum.modifier(BigDecimal.ZERO, MAINTENANT.toOffsetDateTime());
		assertThat(montants(repartir("100.00", nouvelle(Saisie.POURCENTAGE, UC, "33.33", FE, "33.33", UC2, "33.34"))))
				.containsExactly("33.33", "33.33", "33.34");
		assertThat(montants(repartir("100.00", nouvelle(Saisie.POURCENTAGE, UC, "33.33", UC3, "33.33", UC2, "33.34"))))
				.containsExactly("33.33", "33.33", "33.34");

		assertThat(montants(repartir("100.01", nouvelle(Saisie.POURCENTAGE, UC, "33.33", FE, "33.33", UC2, "33.34"))))
				.containsExactly("33.33", "33.34", "33.34");
		assertThat(montants(repartir("100.01", nouvelle(Saisie.POURCENTAGE, UC, "33.33", UC3, "33.33", UC2, "33.34"))))
				.containsExactly("33.33", "33.33", "33.35");
	}

	@Test
	@DisplayName("PO 03/12 (bascule % ↔ €) : saisie en euros → parts en % calculées (600/400 → 60/40 ; 333,33 / 333,33 "
			+ "/ 333,34 → 33,33 / 33,33 / 33,34) ; le total en euros doit être exactement le montant versé")
	void saisieEnEuros() {
		assertThat(repartir("1000.00", nouvelle(Saisie.MONTANT, FE, "600", UC, "400")).lignes())
				.extracting(LigneVersementLibre::montant, LigneVersementLibre::partPct)
				.containsExactly(tuple(new BigDecimal("600.00"), new BigDecimal("60.00")),
						tuple(new BigDecimal("400.00"), new BigDecimal("40.00")));
		assertThat(repartir("1000.00", nouvelle(Saisie.MONTANT, UC, "333.33", UC3, "333.33", UC2, "333.34")).lignes())
				.extracting(LigneVersementLibre::partPct).containsExactly(new BigDecimal("33.33"),
						new BigDecimal("33.33"), new BigDecimal("33.34"));
	}

	@Test
	@DisplayName("PO 03/12 (point 7) : support non coté éligible au profil → autorisé sans quota, signalé « non coté »")
	void nonCoteAutorise() {
		Repartition r = repartir("1000.00", nouvelle(Saisie.POURCENTAGE, FE, "50", NON_COTE, "50"));

		assertThat(r.lignes()).extracting(LigneVersementLibre::codeIsin, LigneVersementLibre::nonCote)
				.containsExactly(tuple(FE, false), tuple(NON_COTE, true));
		actuelle(NON_COTE, "100.00");
		assertThat(service.etat(CONTRAT).actuelle()).singleElement()
				.satisfies(l -> assertThat(l.nonCote()).isTrue());
	}

	@Test
	@DisplayName("Saisies invalides : support en double, part nulle ou négative, plus de deux décimales")
	void saisiesInvalides() {
		assertThat(refus(() -> repartir("1000.00", nouvelle(Saisie.POURCENTAGE, UC, "50", UC, "50"))))
				.isEqualTo("Chaque support ne peut figurer qu'une fois dans la répartition.");
		assertThat(refus(() -> repartir("1000.00", nouvelle(Saisie.POURCENTAGE, FE, "100", UC, "0"))))
				.isEqualTo("Indiquez pour chaque support une part positive, avec deux décimales au plus.");
		assertThat(refus(() -> repartir("1000.00", nouvelle(Saisie.POURCENTAGE, FE, "99.995", UC, "0.005"))))
				.isEqualTo("Indiquez pour chaque support une part positive, avec deux décimales au plus.");
		verify(adequation, never()).controler(eq(CLIENTE), any(), any(), anyString(), anyString());
	}

	@Test
	@DisplayName("Contrat inconnu : refus ; paramètre absent : erreur explicite")
	void casLimites() {
		assertThatThrownBy(() -> service.repartir("PER-INCONNU", BigDecimal.TEN, null))
				.isInstanceOf(ModeDeGestion.ContratIntrouvable.class);
		when(parametres.findById(ParametreGestionLibre.UNIQUE)).thenReturn(Optional.empty());
		assertThatThrownBy(service::minimum).isInstanceOf(IllegalStateException.class);
		assertThat(minimum.getDefautMinimumParSupport()).isEqualByComparingTo("50");
		assertThat(minimum.getModifieLe()).isEqualTo(OffsetDateTime.from(MAINTENANT));
		assertThat(enBase).isEmpty();
	}

	private static List<String> montants(Repartition r) {
		return r.lignes().stream().map(l -> l.montant().toPlainString()).toList();
	}

}
