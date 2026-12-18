package com.example.compteunique.credit;

import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.connexion.ConnexionController;
import com.example.compteunique.connexion.ConnexionService;
import com.jayway.jsonpath.JsonPath;

import jakarta.servlet.http.Cookie;

// CU-366 contre un vrai PostgreSQL : la migration V60 crée credit.demande_credit et l'entité lui correspond
// (ddl-auto: validate). Une cliente simule, lit la fiche, doit déclarer sa situation financière, puis fait sa demande
// (statut « Demandée ») ; la redemander renvoie la même ; une autre cliente ne voit pas cette simulation.
@SpringBootTest(properties = { "spring.flyway.locations=classpath:db/migration,classpath:db/demo",
		"app.fonctionnalites.simulateur-credit=true" })
@AutoConfigureMockMvc
@Testcontainers
class DemandeCreditIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private MockMvc mvc;

	@Autowired
	private ConnexionService connexion;

	@Autowired
	private JdbcTemplate base;

	@MockitoBean
	private BanqueDeFrance banqueDeFrance;

	@Autowired
	private com.example.compteunique.messagerie.Messagerie messagerie;

	private Cookie session(String identifiant) {
		return new Cookie(ConnexionController.COOKIE_SESSION,
				connexion.connecter(identifiant, "Demo-Connexion1!", null).jetonSession());
	}

	@Test
	void faireSaDemande() throws Exception {
		Cookie session = session("TEST-CLIENTE-A");
		String reponse = mvc.perform(post("/simulateur-credit/simulations").cookie(session)
				.contentType(MediaType.APPLICATION_JSON).content("{\"montant\": 10000, \"dureeMois\": 60}"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		long simulation = ((Number) JsonPath.read(reponse, "$.id")).longValue();
		String demande = "/simulateur-credit/simulations/" + simulation + "/demande";

		mvc.perform(get(demande).cookie(session)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.message", is(DemandeCreditCliente.FICHE_NON_LUE)));
		mvc.perform(post("/simulateur-credit/simulations/" + simulation + "/fiche").cookie(session))
				.andExpect(status().isOk());
		mvc.perform(post("/simulateur-credit/simulations/" + simulation + "/fiche/lue").cookie(session))
				.andExpect(status().isOk());

		mvc.perform(post(demande).cookie(session)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.message", is(DemandeCreditCliente.SITUATION_A_DECLARER)))
				.andExpect(jsonPath("$.lien", is("situation-financiere")));
		mvc.perform(put("/situation-financiere").cookie(session).contentType(MediaType.APPLICATION_JSON)
				.content("{\"revenusNets\": 3200, \"loyerOuCreditImmobilier\": 700, \"creditsEnCours\": 0}"))
				.andExpect(status().isOk());

		mvc.perform(get(demande).cookie(session)).andExpect(status().isNoContent());
		// CU-367 : Banque de France indisponible, la demande reste « Demandée ».
		when(banqueDeFrance.consulter(any(), any(), eq("INDISPONIBLE"))).thenReturn(BanqueDeFrance.Resultat.INDISPONIBLE);
		mvc.perform(post(demande).cookie(session).contentType(MediaType.APPLICATION_JSON)
				.content("{\"casDeTest\": \"INDISPONIBLE\"}")).andExpect(status().isOk())
				.andExpect(jsonPath("$.statut", is("Demandée"))).andExpect(jsonPath("$.motif", nullValue()))
				.andExpect(jsonPath("$.message", is(DemandeCreditCliente.VERIFICATION_IMPOSSIBLE)))
				.andExpect(jsonPath("$.montant", is(10000.0))).andExpect(jsonPath("$.dureeMois", is(60)));
		mvc.perform(get(demande).cookie(session)).andExpect(status().isOk())
				.andExpect(jsonPath("$.statut", is("Demandée")));
		// « Obtenir la décision » : (700 + 193,51) / 3 200 = 27,92 % <= 35 %, acceptée.
		when(banqueDeFrance.consulter(any(), any(), eq("SANS_INCIDENT")))
				.thenReturn(BanqueDeFrance.Resultat.AUCUN_INCIDENT);
		mvc.perform(post(demande).cookie(session).contentType(MediaType.APPLICATION_JSON)
				.content("{\"casDeTest\": \"SANS_INCIDENT\"}")).andExpect(status().isOk())
				.andExpect(jsonPath("$.simulationId", is((int) simulation)))
				.andExpect(jsonPath("$.statut", is("Acceptée"))).andExpect(jsonPath("$.tauxEndettementPct", is(27.92)))
				.andExpect(jsonPath("$.seuilEndettementPct", is(35)))
				// CU-368 : offre envoyée avec les conditions de la simulation, copiée dans « Mes documents ».
				.andExpect(jsonPath("$.offre.statut", is("Envoyée"))).andExpect(jsonPath("$.offre.mensualite", is(193.51)))
				.andExpect(jsonPath("$.offre.taegPct", is(6.21))).andExpect(jsonPath("$.offre.dureeMois", is(60)));
		org.assertj.core.api.Assertions.assertThat(base.queryForObject(
				"select count(*) from document_signe where type = 'OFFRE_PRET'", Integer.class)).isEqualTo(1);
		mvc.perform(get(demande).cookie(session)).andExpect(status().isOk())
				.andExpect(jsonPath("$.offre.statut", is("Envoyée")));
		// CU-369 : code SMS, code faux refusé, bon code : offre acceptée et copie signée dans « Mes documents ».
		mvc.perform(post(demande + "/offre/code").cookie(session)).andExpect(status().isOk())
				.andExpect(jsonPath("$.codeEnvoyeLe").isNotEmpty());
		java.util.regex.Matcher sms = java.util.regex.Pattern.compile("(\\d{6})")
				.matcher(messagerie.dernier(com.example.compteunique.messagerie.Canal.SMS).orElseThrow().getTexte());
		org.assertj.core.api.Assertions.assertThat(sms.find()).isTrue();
		String code = sms.group(1);
		String faux = code.equals("000000") ? "111111" : "000000";
		mvc.perform(post(demande + "/offre/signature").cookie(session).contentType(MediaType.APPLICATION_JSON)
				.content("{\"code\": \"" + faux + "\"}")).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message", is(SignatureOffrePret.CODE_INCORRECT)));
		mvc.perform(post(demande + "/offre/signature").cookie(session).contentType(MediaType.APPLICATION_JSON)
				.content("{\"code\": \"" + code + "\"}")).andExpect(status().isOk())
				.andExpect(jsonPath("$.statut", is("Acceptée"))).andExpect(jsonPath("$.accepteeLe").isNotEmpty());
		org.assertj.core.api.Assertions.assertThat(base.queryForObject(
				"select count(*) from document_signe where type = 'OFFRE_PRET_ACCEPTEE'", Integer.class)).isEqualTo(1);
		mvc.perform(get(demande).cookie(session)).andExpect(jsonPath("$.offre.statut", is("Acceptée")));
		mvc.perform(post(demande + "/explication").cookie(session)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.message", is(DemandeCreditCliente.EXPLICATION_IMPOSSIBLE)));

		mvc.perform(post(demande).cookie(session("TEST-CLIENTE-B"))).andExpect(status().isNotFound());
	}

	@Test
	void refusEtExplicationEcrite() throws Exception {
		Cookie session = session("TEST-CLIENTE-B");
		mvc.perform(put("/situation-financiere").cookie(session).contentType(MediaType.APPLICATION_JSON)
				.content("{\"revenusNets\": 2400, \"loyerOuCreditImmobilier\": 900, \"creditsEnCours\": 180}"))
				.andExpect(status().isOk());
		String reponse = mvc.perform(post("/simulateur-credit/simulations").cookie(session)
				.contentType(MediaType.APPLICATION_JSON).content("{\"montant\": 10000, \"dureeMois\": 60}"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		long simulation = ((Number) JsonPath.read(reponse, "$.id")).longValue();
		String demande = "/simulateur-credit/simulations/" + simulation + "/demande";
		mvc.perform(post("/simulateur-credit/simulations/" + simulation + "/fiche").cookie(session));
		mvc.perform(post("/simulateur-credit/simulations/" + simulation + "/fiche/lue").cookie(session));
		when(banqueDeFrance.consulter(any(), any(), any())).thenReturn(BanqueDeFrance.Resultat.AUCUN_INCIDENT);

		mvc.perform(post(demande).cookie(session)).andExpect(status().isOk())
				.andExpect(jsonPath("$.statut", is("Refusée")))
				.andExpect(jsonPath("$.motif", is(DecisionCredit.CAPACITE_INSUFFISANTE)))
				.andExpect(jsonPath("$.explicationDemandee", is(false)));
		mvc.perform(post(demande + "/explication").cookie(session)).andExpect(status().isOk())
				.andExpect(jsonPath("$.explicationDemandee", is(true)));
		mvc.perform(post(demande + "/explication").cookie(session)).andExpect(status().isOk());
		org.assertj.core.api.Assertions.assertThat(base.queryForObject(
				"select count(*) from document_signe where type = 'EXPLICATION_REFUS_CREDIT'", Integer.class))
				.isEqualTo(1);
		org.assertj.core.api.Assertions.assertThat(base.queryForObject(
				"select contenu from document_signe where type = 'EXPLICATION_REFUS_CREDIT'", String.class))
				.contains("Motif : Capacité de remboursement insuffisante.");
	}

	@Test
	void exigeUneSession() throws Exception {
		mvc.perform(get("/simulateur-credit/simulations/1/demande")).andExpect(status().isUnauthorized());
		mvc.perform(post("/simulateur-credit/simulations/1/demande")).andExpect(status().isUnauthorized());
	}

}
