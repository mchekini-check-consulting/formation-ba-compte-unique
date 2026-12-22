package com.example.compteunique.arbitrage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.arbitrage.Arbitrages.Demande;
import com.example.compteunique.arbitrage.Arbitrages.Vue;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.conformite.Controle.Statut;
import com.example.compteunique.conformite.ControleConformite;
import com.example.compteunique.conformite.ControleConformite.Verdict;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.execution.ExecutionDesOrdres;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.ordres.OrdresService;
import com.example.compteunique.ordres.PositionsContrat;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilKyc;

// AV-08 (CU-339) / PER-12 (CU-319) contre un vrai PostgreSQL : migration V67 conforme à l'entité (ddl-auto validate),
// ordre et demande dans la même transaction, double envoi : un seul ordre et une seule demande ; exécution de nuit
// réelle puis « Mes arbitrages » ; un arbitrage de la cliente n'est pas un rééquilibrage. Session, profil et PPE simulés.
@SpringBootTest(properties = { "FONCTIONNALITE_ARBITRAGE=true", "app.test.ordres-simules=true",
		"app.test.date-metier-modifiable=true", "app.test.execution-simulee=true" })
@Testcontainers
class ArbitragesIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	private static final String JETON = "jeton-it";
	private static final String UC = "QZ0000000041";
	private static final String FE = FondsEuros.CODE;

	@Autowired
	private Arbitrages service;
	@Autowired
	private ModeDeGestion gestion;
	@Autowired
	private PositionsContrat positions;
	@Autowired
	private OrdresService ordres;
	@Autowired
	private ExecutionDesOrdres execution;
	@Autowired
	private DateMetier dateMetier;
	@Autowired
	private JdbcTemplate sql;

	@MockitoBean
	private CompteService comptes;
	@MockitoBean
	private ProfilClientService profils;
	@MockitoBean
	private ControleConformite conformite;

	private String contrat;

	/** Cliente au profil équilibré, assurance vie en gestion libre avec 5 000 € sur le fonds en euros. */
	@BeforeEach
	void cliente() {
		dateMetier.changer(LocalDateTime.of(2026, 12, 1, 10, 0), "Test CU-339");
		sql.update("insert into catalogue.support (code_isin, nom, type, categorie, produits_ouverts, niveau_risque, cote,"
				+ " frais_support_pct, statut, valeur_liquidative, date_vl, devise, periodicite_vl, label,"
				+ " societe_gestion, mis_a_jour_le) values (?, 'UC arbitrage', 'A', 'A', 'PER|AV', 4, true, 0.1, 'actif',"
				+ " 25, date '2026-12-01', 'EUR', 'quotidienne', 'aucun', 'SG', now()) on conflict do nothing", UC);
		sql.update("insert into catalogue.historique_vl (support_id, valeur_liquidative, date_vl, source)"
				+ " select id, 25, date '2026-12-01', 'test' from catalogue.support where code_isin = ?"
				+ " on conflict do nothing", UC);
		UUID cliente = UUID.randomUUID();
		Compte compte = mock(Compte.class);
		when(compte.getCustomerId()).thenReturn(cliente);
		when(comptes.compteCourant(JETON)).thenReturn(compte);
		ProfilKyc profil = mock(ProfilKyc.class);
		when(profil.getProfilInvestisseur()).thenReturn("EQUILIBRE");
		when(profils.profilValide(cliente)).thenReturn(Optional.of(profil));
		when(conformite.controlerProposition(any(), any())).thenReturn(new Verdict(Statut.VALIDE, null));
		contrat = "AV-TEST-" + cliente.toString().substring(0, 8).toUpperCase();
		gestion.initialiser(contrat, cliente, Produit.AV, null, "EQUILIBRE");
		sql.update("update gestion.contrat_gestion set mode = 'LIBRE' where numero_contrat = ?", contrat);
		positions.enregistrerPositionTest(contrat, FE, new BigDecimal("5000"), null);
	}

	@AfterEach
	void dateReelle() {
		dateMetier.revenirALaDateReelle("Test CU-339");
	}

	private long compter(String table) {
		return sql.queryForObject("select count(*) from " + table + " where numero_contrat = ?", Long.class, contrat);
	}

	@Test
	@DisplayName("Critères 1 et 9 : 2 000 € du fonds en euros vers une UC, envoyés deux fois : un ordre, une demande ; "
			+ "exécutés la nuit suivante, « exécuté » dans « Mes arbitrages » ; pas de « Rééquilibrage en cours »")
	void demandeEnBaseExecuteeEtSuivie() {
		Demande demande = new Demande(UUID.randomUUID(), contrat, FE, UC, new BigDecimal("2000"), false);

		Vue premiere = service.demander(JETON, demande);
		Vue seconde = service.demander(JETON, demande);

		assertThat(seconde.id()).isEqualTo(premiere.id());
		assertThat(compter("ordres.ordre")).isEqualTo(1);
		assertThat(compter("arbitrage.demande_arbitrage")).isEqualTo(1);
		assertThat(sql.queryForObject("select montant_demande from arbitrage.demande_arbitrage where ordre_id = ?",
				BigDecimal.class, premiere.id())).isEqualByComparingTo("2000");
		assertThat(ordres.montantDisponible(contrat, FE)).isEqualByComparingTo("3000");
		assertThat(ordres.arbitrageEnAttenteDepuis(contrat, service.idsDuContrat(contrat))).isEmpty();
		assertThat(ordres.arbitrageEnAttenteDepuis(contrat, Set.of())).isPresent();

		dateMetier.changer(LocalDateTime.of(2026, 12, 2, 2, 0), "Test CU-339");
		execution.executer(LocalDate.of(2026, 12, 2), UUID.randomUUID());

		assertThat(service.duContrat(contrat)).singleElement().satisfies(s -> {
			assertThat(s.statut()).isEqualTo("exécuté");
			assertThat(s.montant()).isEqualByComparingTo("2000");
			assertThat(s.dateValeur()).isEqualTo(LocalDate.of(2026, 12, 1));
			assertThat(s.nomArrivee()).isEqualTo("UC arbitrage");
		});
	}

	@Test
	@DisplayName("Récapitulatif : rien n'est enregistré ; un refus n'enregistre ni ordre ni demande")
	void recapitulatifEtRefusSansTrace() {
		service.recapituler(JETON, new Demande(UUID.randomUUID(), contrat, FE, UC, new BigDecimal("2000"), true));

		Demande resteTropPetit = new Demande(UUID.randomUUID(), contrat, FE, UC, new BigDecimal("4980"), false);
		assertThatThrownBy(() -> service.demander(JETON, resteTropPetit)).hasMessage("Il vous resterait moins de 50 € sur ce support : arbitrez la totalité.");

		assertThat(compter("ordres.ordre")).isZero();
		assertThat(compter("arbitrage.demande_arbitrage")).isZero();
	}

	@Test
	@DisplayName("Recette 1 : récapitulatif sur le contrat d'une autre cliente, inconnu ou vide : refus 403 « Ce contrat n'est "
			+ "pas accessible. » (pas d'erreur 500) ; les autres refus du récapitulatif gardent leur statut")
	void recapitulatifContratInaccessible() {
		String autre = "AV-AUTRE-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
		gestion.initialiser(autre, UUID.randomUUID(), Produit.AV, null, "EQUILIBRE");

		for (String numero : new String[] { autre, "AV-INCONNU", "" }) {
			assertThatThrownBy(() -> service.recapituler(JETON,
					new Demande(UUID.randomUUID(), numero, FE, UC, new BigDecimal("1000"), false)))
					.isInstanceOfSatisfying(DemandeRefusee.class, refus -> {
						assertThat(refus.getStatut()).isEqualTo(HttpStatus.FORBIDDEN);
						assertThat(refus).hasMessage(Arbitrages.CONTRAT_INACCESSIBLE);
					});
		}
		assertThatThrownBy(() -> service.recapituler(JETON,
				new Demande(UUID.randomUUID(), contrat, FE, UC, new BigDecimal("40"), false)))
				.isInstanceOfSatisfying(DemandeRefusee.class,
						refus -> assertThat(refus.getStatut()).isEqualTo(HttpStatus.BAD_REQUEST));
		assertThatThrownBy(() -> service.recapituler(JETON,
				new Demande(UUID.randomUUID(), contrat, FE, UC, new BigDecimal("6000"), false)))
				.isInstanceOfSatisfying(DemandeRefusee.class,
						refus -> assertThat(refus.getStatut()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT));
	}

}
