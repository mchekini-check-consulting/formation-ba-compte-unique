package com.example.compteunique.tarifs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.recette.JournalRecette;
import com.example.compteunique.tarifs.ParametresTarifaires.TauxInvalide;
import com.example.compteunique.tarifs.TarifsTestController.NouveauTaux;
import com.example.compteunique.tarifs.TauxContrat.Origine;
import com.example.compteunique.tarifs.TauxDuContrat.TauxNonEnregistres;

// CU-529 (CTR-01) : un test par critère d'acceptation, avec ses valeurs, et les règles des versions tarifaires.
class TarifsTest {

	private static final List<TypeFrais> PILOTEE = List.of(TypeFrais.UNITES_DE_COMPTE, TypeFrais.FONDS_EUROS,
			TypeFrais.GESTION_PILOTEE);

	private static final String AV = "AV-20288744";
	private static final LocalDate LE_28 = LocalDate.of(2026, 11, 28);

	private final VersionTarifaireRepository versions = mock(VersionTarifaireRepository.class);
	private final TauxContratRepository lignes = mock(TauxContratRepository.class);
	private final JournalRepriseRepository reprises = mock(JournalRepriseRepository.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final JournalRecette journal = mock(JournalRecette.class);
	private final ParametresTarifaires produits = new ParametresTarifaires(versions, dateMetier, journal);
	private final TauxDuContrat contrats = new TauxDuContrat(lignes, produits, reprises, dateMetier);
	private final TarifsTestController routes = new TarifsTestController(produits, contrats);

	private final List<VersionTarifaire> baseVersions = new ArrayList<>();
	private final List<TauxContrat> baseTaux = new ArrayList<>();
	private final List<JournalReprise> baseReprises = new ArrayList<>();

	@BeforeEach
	void baseEnMemoire() {
		OffsetDateTime origine = LocalDate.of(2026, 11, 25).atStartOfDay(DateMetier.PARIS).toOffsetDateTime();
		baseVersions.add(new VersionTarifaire(Produit.PER, "PER-2026-11-25", LocalDate.of(2026, 11, 25), origine)
				.avec(TypeFrais.UNITES_DE_COMPTE, new BigDecimal("0.50"))
				.avec(TypeFrais.FONDS_EUROS, new BigDecimal("0.65"))
				.avec(TypeFrais.GESTION_PILOTEE, new BigDecimal("0.20"))
				.avec(TypeFrais.MANDAT, new BigDecimal("1.50")));
		baseVersions.add(new VersionTarifaire(Produit.AV, "AV-2026-11-25", LocalDate.of(2026, 11, 25), origine)
				.avec(TypeFrais.UNITES_DE_COMPTE, new BigDecimal("0.65")).avec(TypeFrais.FONDS_EUROS, null)
				.avec(TypeFrais.GESTION_PILOTEE, new BigDecimal("0.20"))
				.avec(TypeFrais.MANDAT, new BigDecimal("1.50")));
		when(versions.findByProduitOrderByEnVigueurDepuisDescIdDesc(any())).thenAnswer(appel -> baseVersions.reversed()
				.stream().filter(v -> v.getProduit() == appel.getArgument(0))
				.sorted(Comparator.comparing(VersionTarifaire::getEnVigueurDepuis).reversed()).toList());
		when(versions.saveAndFlush(any())).thenAnswer(appel -> {
			baseVersions.add(appel.getArgument(0));
			return appel.getArgument(0);
		});
		when(lignes.saveAllAndFlush(any())).thenAnswer(appel -> {
			baseTaux.addAll(appel.getArgument(0));
			return appel.getArgument(0);
		});
		when(lignes.existsByNumeroContrat(anyString())).thenAnswer(
				appel -> baseTaux.stream().anyMatch(t -> t.getNumeroContrat().equals(appel.getArgument(0))));
		when(lignes.findByNumeroContratOrderById(anyString())).thenAnswer(appel -> baseTaux.stream()
				.filter(t -> t.getNumeroContrat().equals(appel.getArgument(0))).toList());
		when(lignes.findByNumeroContratAndTypeFrais(anyString(), any())).thenAnswer(appel -> baseTaux.stream()
				.filter(t -> t.getNumeroContrat().equals(appel.getArgument(0))
						&& t.getTypeFrais() == appel.getArgument(1))
				.findFirst());
		when(lignes.contratsRenseignes()).thenAnswer(
				appel -> baseTaux.stream().map(TauxContrat::getNumeroContrat).collect(Collectors.toSet()));
		when(reprises.save(any())).thenAnswer(appel -> {
			baseReprises.add(appel.getArgument(0));
			return appel.getArgument(0);
		});
		when(reprises.findTop20ByOrderByIdDesc()).thenAnswer(appel -> baseReprises.reversed());
		dateMetier(LE_28, 10);
	}

	private void dateMetier(LocalDate date, int heure) {
		when(dateMetier.aujourdhui()).thenReturn(date);
		when(dateMetier.maintenant()).thenReturn(ZonedDateTime.of(date, LocalTime.of(heure, 0), DateMetier.PARIS));
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

	private BigDecimal taux(String contrat, TypeFrais type) {
		return contrats.taux(contrat, type).orElse(null);
	}

	/** Frais annuels d'un encours au taux du contrat (le calcul de PER-24 et AV-16 lira cette fonction publique). */
	private BigDecimal frais(String contrat, TypeFrais type, String encours) {
		return new BigDecimal(encours).multiply(taux(contrat, type)).divide(new BigDecimal("100"), 2,
				RoundingMode.HALF_UP);
	}

	@Test
	@DisplayName("Critère 1 : assurance vie souscrite le 28/11/2026 : 0,65 % unités de compte, 0,20 % gestion pilotée, "
			+ "1,5 % mandat enregistrés avec la version des conditions ; fonds en euros non renseigné, jamais 0")
	void souscriptionAssuranceVie() {
		contrats.enregistrer(AV, Produit.AV, maintenant());

		assertThat(taux(AV, TypeFrais.UNITES_DE_COMPTE)).isEqualByComparingTo("0.65");
		assertThat(taux(AV, TypeFrais.GESTION_PILOTEE)).isEqualByComparingTo("0.20");
		assertThat(taux(AV, TypeFrais.MANDAT)).isEqualByComparingTo("1.5");
		assertThat(contrats.taux(AV, TypeFrais.FONDS_EUROS)).isEmpty();
		assertThat(contrats.lire(AV)).hasSize(4).allSatisfy(t -> {
			assertThat(t.getVersion()).isEqualTo("AV-2026-11-25");
			assertThat(t.getDateEffet()).isEqualTo(LE_28);
			assertThat(t.getOrigine()).isEqualTo(Origine.SOUSCRIPTION);
			assertThat(t.getEnregistreLe()).isEqualTo(maintenant());
		});
	}

	@Test
	@DisplayName("PER : 0,50 % unités de compte, 0,65 % fonds en euros, 0,20 % gestion pilotée, 1,5 % mandat")
	void souscriptionPer() {
		contrats.enregistrer("PER-1E093D88", Produit.PER, maintenant());

		assertThat(contrats.lire(" PER-1E093D88 ")).extracting(t -> t.getTypeFrais() + " " + t.getTauxPct())
				.containsExactly("UNITES_DE_COMPTE 0.50", "FONDS_EUROS 0.65", "GESTION_PILOTEE 0.20", "MANDAT 1.50");
	}

	@Test
	@DisplayName("Critère 2 : contrat souscrit à 0,65 %, paramètre passé à 0,70 % : 10 000 € facturés 65 €, pas 70 €")
	void contratExistantGardeSonTaux() {
		contrats.enregistrer(AV, Produit.AV, maintenant());
		dateMetier(LocalDate.of(2026, 12, 4), 9);

		produits.modifier(Produit.AV, TypeFrais.UNITES_DE_COMPTE, new BigDecimal("0.7"));

		dateMetier(LocalDate.of(2026, 12, 31), 9);
		assertThat(produits.taux(Produit.AV, TypeFrais.UNITES_DE_COMPTE)).isEqualByComparingTo("0.70");
		assertThat(taux(AV, TypeFrais.UNITES_DE_COMPTE)).isEqualByComparingTo("0.65");
		assertThat(frais(AV, TypeFrais.UNITES_DE_COMPTE, "10000")).isEqualByComparingTo("65.00");
		verify(journal).enregistrer("/test/parametres", "Taux AV, UNITES_DE_COMPTE", "0.65 % (AV-2026-11-25)",
				"0.70 % (AV-2026-12-04)");
	}

	@Test
	@DisplayName("Critère 3 : nouvelle souscription après le passage à 0,70 % : 0,70 % enregistré avec sa version")
	void nouvelleSouscription() {
		dateMetier(LocalDate.of(2026, 12, 4), 9);
		produits.modifier(Produit.AV, TypeFrais.UNITES_DE_COMPTE, new BigDecimal("0.70"));
		dateMetier(LocalDate.of(2026, 12, 4), 10);

		contrats.enregistrer("AV-NOUVEAU", Produit.AV, maintenant());

		assertThat(taux("AV-NOUVEAU", TypeFrais.UNITES_DE_COMPTE)).isEqualByComparingTo("0.70");
		assertThat(taux("AV-NOUVEAU", TypeFrais.GESTION_PILOTEE)).isEqualByComparingTo("0.20");
		assertThat(contrats.lire("AV-NOUVEAU").getFirst().getVersion()).isEqualTo("AV-2026-12-04");
		assertThat(produits.taux(Produit.PER, TypeFrais.UNITES_DE_COMPTE)).isEqualByComparingTo("0.50");
	}

	@Test
	@DisplayName("Critère 4 : reprise d'un contrat sans taux : ceux en vigueur à sa création, même après 0,70 % ; avant le "
			+ "25/11 : la version initiale ; rejouée : sans doublon")
	void reprise() {
		OffsetDateTime cree = maintenant();
		dateMetier(LocalDate.of(2026, 12, 4), 9);
		produits.modifier(Produit.AV, TypeFrais.UNITES_DE_COMPTE, new BigDecimal("0.70"));

		assertThat(contrats.reprendre(AV, Produit.AV, cree)).isTrue();
		assertThat(contrats.reprendre(AV, Produit.AV, cree)).isFalse();
		assertThat(contrats.reprendre("PER-ANCIEN", Produit.PER, cree.minusDays(20))).isTrue();

		assertThat(baseTaux).hasSize(8);
		assertThat(taux(AV, TypeFrais.UNITES_DE_COMPTE)).isEqualByComparingTo("0.65");
		assertThat(contrats.lire(AV)).allSatisfy(t -> {
			assertThat(t.getOrigine()).isEqualTo(Origine.REPRISE);
			assertThat(t.getDateEffet()).isEqualTo(LE_28);
		});
		assertThat(contrats.lire("PER-ANCIEN").getFirst().getVersion()).isEqualTo("PER-2026-11-25");
		assertThat(contrats.contratsRenseignes()).containsExactlyInAnyOrder(AV, "PER-ANCIEN");
	}

	@Test
	@DisplayName("CU-539 : les taux affichés au récapitulatif avant signature sont exactement ceux enregistrés dans le "
			+ "contrat après la signature (AV après passage à 0,70 % : fonds en euros non renseigné, donc non affiché ; "
			+ "PER : fonds en euros affiché) ; le mandat n'est pas affiché")
	void cu539FraisAffichesEgauxAuContrat() {
		dateMetier(LocalDate.of(2026, 12, 4), 9);
		produits.modifier(Produit.AV, TypeFrais.UNITES_DE_COMPTE, new BigDecimal("0.70"));
		dateMetier(LocalDate.of(2026, 12, 4), 10);

		for (Produit produit : Produit.values()) {
			List<TauxDuContrat.FraisAffiche> affiches = contrats.fraisASouscrire(produit, PILOTEE);
			String numero = produit + "-SIGNE";
			contrats.enregistrer(numero, produit, maintenant());

			assertThat(affiches).extracting(TauxDuContrat.FraisAffiche::type).doesNotContain(TypeFrais.MANDAT);
			assertThat(affiches).allSatisfy(f -> assertThat(f.tauxPct()).isEqualByComparingTo(taux(numero, f.type())));
			assertThat(contrats.lire(numero)).filteredOn(t -> t.getTypeFrais() != TypeFrais.MANDAT
					&& t.getTauxPct() != null).extracting(TauxContrat::getTypeFrais)
					.containsExactlyInAnyOrderElementsOf(affiches.stream().map(TauxDuContrat.FraisAffiche::type).toList());
		}
		assertThat(contrats.fraisASouscrire(Produit.AV, PILOTEE)).extracting(TauxDuContrat.FraisAffiche::type, f -> f.tauxPct()
				.toPlainString()).containsExactly(tuple(TypeFrais.UNITES_DE_COMPTE, "0.70"),
						tuple(TypeFrais.GESTION_PILOTEE, "0.20"));
		assertThat(contrats.fraisASouscrire(Produit.PER, PILOTEE)).extracting(TauxDuContrat.FraisAffiche::type)
				.containsExactly(TypeFrais.UNITES_DE_COMPTE, TypeFrais.FONDS_EUROS, TypeFrais.GESTION_PILOTEE);
	}

	@Test
	@DisplayName("PO 03/12/2026 (recette dev CTR-01) : tarif passé à 0,70 %, revenu à 0,65 %, puis souscription : "
			+ "0,65 % enregistré avec la dernière version des conditions")
	void retourAuTarifPuisSouscription() {
		dateMetier(LocalDate.of(2026, 12, 3), 16);
		produits.modifier(Produit.AV, TypeFrais.UNITES_DE_COMPTE, new BigDecimal("0.70"));
		contrats.enregistrer("AV-A-070", Produit.AV, maintenant());
		dateMetier(LocalDate.of(2026, 12, 3), 17);
		produits.modifier(Produit.AV, TypeFrais.UNITES_DE_COMPTE, new BigDecimal("0.65"));
		dateMetier(LocalDate.of(2026, 12, 3), 18);

		contrats.enregistrer("AV-APRES-RETOUR", Produit.AV, maintenant());

		assertThat(produits.enVigueur(Produit.AV).getVersion()).isEqualTo("AV-2026-12-03-2");
		assertThat(taux("AV-APRES-RETOUR", TypeFrais.UNITES_DE_COMPTE)).isEqualByComparingTo("0.65");
		assertThat(contrats.lire("AV-APRES-RETOUR")).allSatisfy(t -> assertThat(t.getVersion())
				.isEqualTo("AV-2026-12-03-2"));
		assertThat(taux("AV-A-070", TypeFrais.UNITES_DE_COMPTE)).isEqualByComparingTo("0.70");
	}

	@Test
	@DisplayName("Versions : deux changements le même jour, retour aux taux initiaux (fonds en euros AV à nouveau non "
			+ "renseigné), aucun changement sans taux différent")
	void versions() {
		dateMetier(LocalDate.of(2026, 12, 4), 9);
		produits.modifier(Produit.AV, TypeFrais.UNITES_DE_COMPTE, new BigDecimal("0.70"));
		dateMetier(LocalDate.of(2026, 12, 4), 10);
		produits.modifier(Produit.AV, TypeFrais.FONDS_EUROS, new BigDecimal("0.65"));
		assertThat(produits.enVigueur(Produit.AV).getVersion()).isEqualTo("AV-2026-12-04-2");
		verify(journal).enregistrer("/test/parametres", "Taux AV, FONDS_EUROS", "non renseigné (AV-2026-12-04)",
				"0.65 % (AV-2026-12-04-2)");
		dateMetier(LocalDate.of(2026, 12, 4), 11);

		assertThat(routes.valeursInitiales()).extracting(TarifsTestController.Conditions::version)
				.containsExactlyInAnyOrder("PER-2026-11-25", "AV-2026-12-04-3");
		assertThat(produits.taux(Produit.AV, TypeFrais.UNITES_DE_COMPTE)).isEqualByComparingTo("0.65");
		assertThat(produits.taux(Produit.AV, TypeFrais.FONDS_EUROS)).isNull();
		int avant = baseVersions.size();
		produits.modifier(Produit.AV, TypeFrais.UNITES_DE_COMPTE, new BigDecimal("0.65"));
		routes.valeursInitiales();
		assertThat(baseVersions).hasSize(avant);
	}

	@Test
	@DisplayName("Taux refusé : vide, négatif, au-delà de 100 ou à trois décimales ; aucune version créée")
	void tauxInvalides() {
		for (String taux : new String[] { null, "-0.01", "100.01", "0.655" }) {
			BigDecimal valeur = taux == null ? null : new BigDecimal(taux);
			assertThatThrownBy(() -> produits.modifier(Produit.AV, TypeFrais.MANDAT, valeur))
					.isInstanceOf(TauxInvalide.class).hasMessageContaining("entre 0 et 100");
		}
		verify(versions, never()).saveAndFlush(any());
		assertThat(routes.invalide(new TauxInvalide()).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
	}

	@Test
	@DisplayName("Contrat sans taux : erreur, jamais le taux du produit ; produit sans conditions : erreur")
	void sansTaux() {
		assertThatThrownBy(() -> contrats.taux("AV-INCONNU", TypeFrais.MANDAT)).isInstanceOf(TauxNonEnregistres.class);
		assertThatThrownBy(() -> contrats.lire(null)).isInstanceOf(TauxNonEnregistres.class);
		assertThat(routes.absent(new TauxNonEnregistres()).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		baseVersions.clear();
		assertThatThrownBy(() -> produits.enVigueur(Produit.AV)).isInstanceOf(IllegalStateException.class);
		VersionTarifaire vide = new VersionTarifaire(Produit.AV, "AV-VIDE", LE_28, maintenant());
		assertThatThrownBy(() -> vide.taux(TypeFrais.MANDAT)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("/test/tarifs : taux des produits, taux d'un contrat, modification, reprises")
	void routesDeTest() {
		contrats.enregistrer(AV, Produit.AV, maintenant());
		contrats.journaliserReprise(List.of(AV, "PER-1"), 3);

		assertThat(routes.conditions()).hasSize(2);
		assertThat(routes.modifier(Produit.PER, TypeFrais.MANDAT, new NouveauTaux(new BigDecimal("1.60"))))
				.satisfies(c -> {
					assertThat(c.version()).isEqualTo("PER-2026-11-28");
					assertThat(c.dateEffet()).isEqualTo(LE_28);
					assertThat(c.taux().getLast().tauxPct()).isEqualByComparingTo("1.60");
				});
		assertThat(routes.contrat(AV)).hasSize(4).first().satisfies(t -> {
			assertThat(t.type()).isEqualTo(TypeFrais.UNITES_DE_COMPTE);
			assertThat(t.version()).isEqualTo("AV-2026-11-25");
			assertThat(t.origine()).isEqualTo(Origine.SOUSCRIPTION);
		});
		assertThat(routes.reprises()).singleElement().satisfies(r -> {
			assertThat(r.repris()).isEqualTo(2);
			assertThat(r.dejaRenseignes()).isEqualTo(3);
			assertThat(r.contrats()).isEqualTo(AV + ", PER-1");
		});
	}

}
