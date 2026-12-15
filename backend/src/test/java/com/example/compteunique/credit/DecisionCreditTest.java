package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.compte.Compte;
import com.example.compteunique.credit.BanqueDeFrance.Personne;
import com.example.compteunique.credit.BanqueDeFrance.Resultat;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;

// CU-367 : critères d'acceptation de la décision sur la demande de crédit.
class DecisionCreditTest {

	private static final UUID CLIENTE = UUID.randomUUID();
	private static final ZonedDateTime MAINTENANT = ZonedDateTime.of(2026, 12, 15, 11, 0, 0, 0, DateMetier.PARIS);

	private final BanqueDeFrance banqueDeFrance = mock(BanqueDeFrance.class);
	private final BudgetCliente budgets = mock(BudgetCliente.class);
	private final DossierRepository dossiers = mock(DossierRepository.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final Compte compte = mock(Compte.class);
	private final DecisionCredit decision = new DecisionCredit(banqueDeFrance, budgets, dossiers, dateMetier,
			new BigDecimal("35"));

	@BeforeEach
	void cliente() {
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(compte.getDossierId()).thenReturn(3L);
		Dossier dossier = mock(Dossier.class);
		when(dossier.getNomNaissance()).thenReturn("MARTIN");
		when(dossier.getPrenoms()).thenReturn("Claire");
		when(dossier.getDateNaissance()).thenReturn(LocalDate.of(1990, 5, 4));
		when(dossiers.findById(3L)).thenReturn(Optional.of(dossier));
		when(dateMetier.maintenant()).thenReturn(MAINTENANT);
		when(banqueDeFrance.consulter(any(), any(), any())).thenReturn(Resultat.AUCUN_INCIDENT);
	}

	private void budget(String revenus, String loyer, String credits) {
		when(budgets.budget(CLIENTE)).thenReturn(Optional.of(
				new BudgetCliente.Budget(new BigDecimal(revenus), new BigDecimal(loyer), new BigDecimal(credits))));
	}

	private static DemandeCredit demande() {
		DemandeCredit d = new DemandeCredit(CLIENTE, 41L, new BigDecimal("10000"), 60, DemandeCredit.DEMANDEE, null,
				MAINTENANT.toOffsetDateTime());
		ReflectionTestUtils.setField(d, "id", 7L);
		return d;
	}

	private static SimulationCredit simulation(String mensualite) {
		return new SimulationCredit(CLIENTE, new BigDecimal("10000"), 60,
				new TauxCredit.Taux(new BigDecimal("5.50"), new BigDecimal("0.30")), new BigDecimal(mensualite),
				new BigDecimal("6.21"), new BigDecimal("1610.60"), null, MAINTENANT.toOffsetDateTime());
	}

	private DemandeCredit decider(String mensualite, String cas) {
		DemandeCredit d = demande();
		assertThat(decision.decider(d, simulation(mensualite), compte, cas)).isTrue();
		return d;
	}

	@Test
	@DisplayName("Critère 1 : 3 200 € de revenus, 700 € de loyer, 192,85 € : 27,9 %, « Acceptée »")
	void critere1() {
		budget("3200", "700", "0");
		DemandeCredit d = decider("192.85", "SANS_INCIDENT");
		assertThat(d.getStatut()).isEqualTo(DemandeCredit.ACCEPTEE);
		assertThat(d.getTauxEndettement()).isEqualByComparingTo("27.90");
		assertThat(d.getSeuilEndettement()).isEqualByComparingTo("35");
		assertThat(d.getMotif()).isNull();
		assertThat(d.getDecideeLe()).isEqualTo(MAINTENANT.toOffsetDateTime());
		assertThat(d.getRevenusNets()).isEqualByComparingTo("3200");
		assertThat(d.getMensualite()).isEqualByComparingTo("192.85");
		assertThat(d.getBanqueDeFrance()).isEqualTo("AUCUN_INCIDENT");
		verify(banqueDeFrance).consulter(eq("7"), eq(new Personne("MARTIN", "Claire", LocalDate.of(1990, 5, 4))),
				eq("SANS_INCIDENT"));
	}

	@Test
	@DisplayName("Critère 2 : 2 000 € de revenus, 500 € de loyer, 200 € : 35,0 %, acceptée (seuil inclus)")
	void critere2() {
		budget("2000", "500", "0");
		DemandeCredit d = decider("200", null);
		assertThat(d.getTauxEndettement()).isEqualByComparingTo("35.00");
		assertThat(d.getStatut()).isEqualTo(DemandeCredit.ACCEPTEE);
	}

	@Test
	@DisplayName("Critère 3 : 2 400 €, 900 € de loyer, 180 € de crédits, 192,85 € : 53,0 %, refusée")
	void critere3() {
		budget("2400", "900", "180");
		DemandeCredit d = decider("192.85", null);
		assertThat(ExplicationRefusCredit.pct(d.getTauxEndettement())).isEqualTo("53,0 %");
		assertThat(d.getStatut()).isEqualTo(DemandeCredit.REFUSEE);
		assertThat(d.getMotif()).isEqualTo("Capacité de remboursement insuffisante");
	}

	@Test
	@DisplayName("Critère 4 : incident de paiement à la Banque de France, refusée même sous le seuil")
	void critere4() {
		budget("3200", "700", "0");
		when(banqueDeFrance.consulter(any(), any(), eq("INCIDENT"))).thenReturn(Resultat.INCIDENT_DE_PAIEMENT);
		DemandeCredit d = decider("192.85", "INCIDENT");
		assertThat(d.getStatut()).isEqualTo(DemandeCredit.REFUSEE);
		assertThat(d.getMotif()).isEqualTo("Incident de paiement inscrit au fichier de la Banque de France");
		assertThat(d.getBanqueDeFrance()).isEqualTo("INCIDENT_DE_PAIEMENT");
	}

	@Test
	@DisplayName("Banque de France indisponible, dossier introuvable ou situation absente : rien n'est décidé")
	void pasDeDecision() {
		budget("3200", "700", "0");
		when(banqueDeFrance.consulter(any(), any(), any())).thenReturn(Resultat.INDISPONIBLE);
		DemandeCredit d = demande();
		assertThat(decision.decider(d, simulation("192.85"), compte, "INDISPONIBLE")).isFalse();
		assertThat(d.getStatut()).isEqualTo(DemandeCredit.DEMANDEE);
		assertThat(d.getDecideeLe()).isNull();

		when(dossiers.findById(3L)).thenReturn(Optional.empty());
		assertThat(decision.decider(d, simulation("192.85"), compte, null)).isFalse();

		when(budgets.budget(CLIENTE)).thenReturn(Optional.empty());
		DecisionCredit sansAppel = new DecisionCredit(mock(BanqueDeFrance.class), budgets, dossiers, dateMetier,
				new BigDecimal("35"));
		assertThat(sansAppel.decider(d, simulation("192.85"), compte, null)).isFalse();
	}

	@Test
	@DisplayName("Revenus nuls : taux incalculable, capacité de remboursement insuffisante")
	void revenusNuls() {
		budget("0", "700", "0");
		DemandeCredit d = decider("192.85", null);
		assertThat(d.getTauxEndettement()).isNull();
		assertThat(d.getMotif()).isEqualTo(DecisionCredit.CAPACITE_INSUFFISANTE);
	}

	@Test
	@DisplayName("Appel HTTP : sans adresse ou sans réponse, indisponible")
	void appelHttp() {
		Personne personne = new Personne("MARTIN", "Claire", LocalDate.of(1990, 5, 4));
		assertThat(new BanqueDeFranceHttp("").consulter("7", personne, null)).isEqualTo(Resultat.INDISPONIBLE);
		assertThat(new BanqueDeFranceHttp("http://127.0.0.1:9").consulter("7", personne, "INCIDENT"))
				.isEqualTo(Resultat.INDISPONIBLE);
		verifyNoInteractions(budgets);
	}

	@Test
	@DisplayName("Appel HTTP : réponse du bouchon lue, cas de test inconnu non transmis")
	void appelHttpReponse() throws Exception {
		java.util.List<String> corps = new java.util.ArrayList<>();
		com.sun.net.httpserver.HttpServer serveur = com.sun.net.httpserver.HttpServer
				.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
		serveur.createContext("/banque-de-france/consultations", echange -> {
			corps.add(new String(echange.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
			byte[] reponse = "{\"resultat\":\"INCIDENT_DE_PAIEMENT\",\"simulee\":true}".getBytes();
			echange.getResponseHeaders().add("Content-Type", "application/json");
			echange.sendResponseHeaders(200, reponse.length);
			echange.getResponseBody().write(reponse);
			echange.close();
		});
		serveur.start();
		try {
			BanqueDeFranceHttp http = new BanqueDeFranceHttp("http://127.0.0.1:" + serveur.getAddress().getPort());
			Personne personne = new Personne("MARTIN", "Claire", LocalDate.of(1990, 5, 4));
			assertThat(http.consulter("7", personne, "INCIDENT")).isEqualTo(Resultat.INCIDENT_DE_PAIEMENT);
			http.consulter("7", personne, "AUTRE");
		} finally {
			serveur.stop(0);
		}
		assertThat(corps.get(0)).contains("\"demandeId\":\"7\"").contains("\"casDeTest\":\"INCIDENT\"")
				.contains("\"dateNaissance\":\"1990-05-04\"");
		assertThat(corps.get(1)).contains("\"casDeTest\":null");
	}

}
