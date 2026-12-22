package com.example.compteunique.gestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.ParametresPublics;
import com.example.compteunique.catalogue.SupportsEligibles;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.ordres.PositionsContrat;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilKyc;
import com.example.compteunique.tarifs.ParametresTarifaires;
import com.example.compteunique.tarifs.TauxContrat;
import com.example.compteunique.tarifs.TauxDuContrat;
import com.example.compteunique.tarifs.TypeFrais;

// CU-529 (CTR-01) contre un vrai PostgreSQL : migration V45 conforme aux entités, taux copiés à la création du contrat,
// conservés après un changement de paramètre, reprise sans doublon qui ne touche ni ordres, ni mouvements, ni positions.
@SpringBootTest(properties = { "app.tarifs.reprise-demarrage-ms=86400000", "app.gestion.frais-mandat-ms=86400000" })
@AutoConfigureMockMvc
@Testcontainers
class TauxDuContratIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@Autowired
	private ModeDeGestion gestion;

	@Autowired
	private ParametresTarifaires produits;

	@Autowired
	private ParametresPublics publics;

	@Autowired
	private TauxDuContrat taux;

	@Autowired
	private RepriseTauxContrats reprise;

	@Autowired
	private FraisDuMandat frais;

	@Autowired
	private ContratGestionRepository contrats;

	@Autowired
	private JdbcTemplate sql;

	@MockitoSpyBean
	private DateMetier dateMetier;

	// Aucune tâche automatique : au démarrage, elles lisent la date pendant que le test la fixe (échec aléatoire).
	@MockitoBean(name = "taskScheduler")
	private TaskScheduler taches;

	@Autowired
	private MockMvc http;

	@Autowired
	private SupportsEligibles supports;

	@Autowired
	private AlertesEquipe alertes;

	@Autowired
	private TransactionTemplate transaction;

	@MockitoBean
	private ProfilClientService profils;

	@MockitoBean
	private PositionsContrat positions;

	private void le(int annee, int mois, int jour, int heure) {
		doReturn(ZonedDateTime.of(LocalDate.of(annee, mois, jour), LocalTime.of(heure, 0), DateMetier.PARIS))
				.when(dateMetier).maintenant();
	}

	private String taux(String numero) {
		return taux.lire(numero).stream().map(t -> t.getTypeFrais() + " " + t.getTauxPct()).toList().toString();
	}

	private long lignes(String table) {
		return sql.queryForObject("select count(*) from " + table, Long.class);
	}

	@Test
	void criteresDeCtr01() throws Exception {
		// Critère 1 : souscription le 28/11/2026.
		le(2026, 11, 28, 10);
		UUID cliente = UUID.randomUUID();
		gestion.initialiser("AV-IT000001", cliente, Produit.AV, null, "EQUILIBRE");
		gestion.initialiser("PER-IT000001", UUID.randomUUID(), Produit.PER, 2041, "EQUILIBRE");
		assertThat(taux("AV-IT000001"))
				.isEqualTo("[UNITES_DE_COMPTE 0.65, FONDS_EUROS null, GESTION_PILOTEE 0.20, MANDAT 1.50]");
		assertThat(taux("PER-IT000001"))
				.isEqualTo("[UNITES_DE_COMPTE 0.50, FONDS_EUROS 0.65, GESTION_PILOTEE 0.20, MANDAT 1.50]");
		assertThat(taux.lire("AV-IT000001")).allSatisfy(t -> {
			assertThat(t.getVersion()).isEqualTo("AV-2026-11-25");
			assertThat(t.getDateEffet()).isEqualTo(LocalDate.of(2026, 11, 28));
		});

		// Contrats créés avant CTR-01, sans taux.
		for (String numero : List.of("AV-IT000002", "PER-IT000002")) {
			contrats.save(new ContratGestion(numero, UUID.randomUUID(),
					numero.startsWith("AV") ? Produit.AV : Produit.PER, null, ProfilGestion.PRUDENT,
					dateMetier.maintenant().toOffsetDateTime()));
		}

		// Critères 2 et 3 : passage à 0,70 % (unités de compte) et 1,60 % (mandat) le 04/12.
		le(2026, 12, 4, 9);
		produits.modifier(Produit.AV, TypeFrais.UNITES_DE_COMPTE, new BigDecimal("0.70"));
		produits.modifier(Produit.AV, TypeFrais.MANDAT, new BigDecimal("1.60"));
		le(2026, 12, 4, 10);
		gestion.initialiser("AV-IT000003", UUID.randomUUID(), Produit.AV, null, "EQUILIBRE");
		assertThat(taux("AV-IT000003"))
				.isEqualTo("[UNITES_DE_COMPTE 0.70, FONDS_EUROS null, GESTION_PILOTEE 0.20, MANDAT 1.60]");
		assertThat(taux.lire("AV-IT000003").getFirst().getVersion()).isEqualTo("AV-2026-12-04-2");
		assertThat(taux.taux("AV-IT000001", TypeFrais.UNITES_DE_COMPTE)).get().satisfies(t -> assertThat(
				new BigDecimal("10000").multiply(t).movePointLeft(2)).isEqualByComparingTo("65"));
		assertThat(publics.lire().fraisUcPct().get(Produit.AV)).isEqualByComparingTo("0.70");
		assertThat(publics.lire().fondsEurosPer().fraisGestionPct()).isEqualByComparingTo("0.65");
		assertThat(publics.lire().fondsEurosAv().fraisGestionPct()).isNull();
		// Page publique et cartes de l'espace (même route), page des supports, /gestion : la nouvelle source.
		http.perform(get("/catalogue/parametres-publics")).andExpect(status().isOk())
				.andExpect(jsonPath("$.fraisUcPct.AV").value(0.70)).andExpect(jsonPath("$.fraisUcPct.PER").value(0.50))
				.andExpect(jsonPath("$.fondsEurosPer.fraisGestionPct").value(0.65));
		assertThat(supports.fraisContrat(Produit.AV)).isEqualByComparingTo("0.70");
		when(profils.profilValide(any())).thenReturn(Optional.of(mock(ProfilKyc.class)));
		assertThat(gestion.creerContratDeTest(cliente, Produit.AV).mandat().tauxToutComprisPct())
				.isEqualByComparingTo("1.50");

		// Critère 4 : reprise aux taux de la date de création, rejouée deux fois ; ordres, mouvements, positions intacts.
		long ordres = lignes("ordres.ordre");
		long mouvements = lignes("registre.mouvement");
		long historique = lignes("gestion.changement_gestion");
		assertThat(reprise.executer().repris()).containsExactly("AV-IT000002", "PER-IT000002");
		long apres = lignes("tarifs.taux_contrat");
		assertThat(reprise.executer().repris()).isEmpty();
		assertThat(lignes("tarifs.taux_contrat")).isEqualTo(apres).isEqualTo(20);
		assertThat(taux("AV-IT000002"))
				.isEqualTo("[UNITES_DE_COMPTE 0.65, FONDS_EUROS null, GESTION_PILOTEE 0.20, MANDAT 1.50]");
		assertThat(taux.lire("PER-IT000002")).extracting(TauxContrat::getOrigine)
				.containsOnly(TauxContrat.Origine.REPRISE);
		assertThat(alertes.dernieres()).noneMatch(a -> a.getOrigine().equals(RepriseTauxContrats.ORIGINE_ALERTE));
		assertThat(taux.reprises()).hasSize(2).first().satisfies(r -> assertThat(r.getDejaRenseignes()).isEqualTo(5));
		assertThat(List.of(lignes("ordres.ordre"), lignes("registre.mouvement"), lignes("gestion.changement_gestion")))
				.containsExactly(ordres, mouvements, historique);

		// Règle 2 : les frais annuels du mandat lisent le contrat (1,5 %), pas le produit (1,6 %).
		doReturn(java.util.Map.of("QZ0000000017", new BigDecimal("10000.00"))).when(positions)
				.encoursParSupport("AV-IT000001");
		assertThat(frais.calculerAnnuel(new FraisDuMandat.Echeance("AV-IT000001", 2026))).get().satisfies(f -> {
			assertThat(f.getTauxToutComprisPct()).isEqualByComparingTo("1.50");
			assertThat(f.getFraisCliente()).isEqualByComparingTo("150.00");
		});
		assertThat(gestion.mandat(Produit.AV).tauxToutComprisPct()).isEqualByComparingTo("1.60");

		memeTransaction();

		// PO 30/11 : contrat trouvé sans taux après la première reprise : repris, et l'équipe alertée.
		contrats.save(new ContratGestion("AV-IT000006", UUID.randomUUID(), Produit.AV, null, ProfilGestion.PRUDENT,
				dateMetier.maintenant().toOffsetDateTime()));
		assertThat(reprise.executer().repris()).containsExactly("AV-IT000006");
		assertThat(alertes.dernieres().getFirst()).satisfies(a -> {
			assertThat(a.getOrigine()).isEqualTo("Taux de frais du contrat");
			assertThat(a.getMessage()).endsWith("AV-IT000006");
			assertThat(a.isEmailEnvoye()).isTrue();
		});
	}

	/** PO 30/11 : les taux sont enregistrés dans la transaction de création du contrat ; l'un ne va jamais sans l'autre. */
	private void memeTransaction() {
		transaction.executeWithoutResult(t -> {
			gestion.initialiser("AV-IT000004", UUID.randomUUID(), Produit.AV, null, "EQUILIBRE");
			assertThat(taux.lire("AV-IT000004")).hasSize(4);
			assertThat(sql.queryForObject("select count(*) from tarifs.taux_contrat where numero_contrat = 'AV-IT000004'",
					Long.class)).isEqualTo(4);
			t.setRollbackOnly();
		});
		assertThat(contrats.findByNumeroContrat("AV-IT000004")).isEmpty();
		assertThatThrownBy(() -> taux.lire("AV-IT000004")).isInstanceOf(TauxDuContrat.TauxNonEnregistres.class);

		// Taux impossibles à enregistrer (déjà présents pour ce numéro) : le contrat n'est pas créé.
		taux.enregistrer("AV-IT000005", Produit.AV, dateMetier.maintenant().toOffsetDateTime());
		assertThatThrownBy(() -> gestion.initialiser("AV-IT000005", UUID.randomUUID(), Produit.AV, null, "EQUILIBRE"))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThat(contrats.findByNumeroContrat("AV-IT000005")).isEmpty();
	}

}
