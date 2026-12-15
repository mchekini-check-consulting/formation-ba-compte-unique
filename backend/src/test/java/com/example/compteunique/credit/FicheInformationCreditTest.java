package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.credit.FicheInformationCredit.SimulationIntrouvable;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fonctionnalites.Fonctionnalites;

// CU-357 : critères d'acceptation de la fiche d'information du crédit.
class FicheInformationCreditTest {

	private static final String JETON = "jeton";
	private static final UUID CLIENTE = UUID.randomUUID();
	private static final long SIMULATION = 41L;
	private static final ZonedDateTime MAINTENANT = ZonedDateTime.of(2026, 12, 15, 10, 30, 0, 0, DateMetier.PARIS);

	private final CompteService comptes = mock(CompteService.class);
	private final SimulationCreditRepository simulations = mock(SimulationCreditRepository.class);
	private final ConsultationFicheRepository consultations = mock(ConsultationFicheRepository.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
	private final FicheInformationCredit fiches = new FicheInformationCredit(comptes, simulations, consultations,
			dateMetier, fonctionnalites);

	private static SimulationCredit simulation(UUID cliente) {
		SimulationCredit s = new SimulationCredit(cliente, new BigDecimal("10000.00"), 60,
				new TauxCredit.Taux(new BigDecimal("5.50"), new BigDecimal("0.30")), new BigDecimal("193.51"),
				new BigDecimal("6.21"), new BigDecimal("1610.60"), null, MAINTENANT.toOffsetDateTime());
		ReflectionTestUtils.setField(s, "id", SIMULATION);
		return s;
	}

	@BeforeEach
	void contexte() {
		Compte compte = mock(Compte.class);
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(comptes.compteCourant(JETON)).thenReturn(compte);
		when(dateMetier.maintenant()).thenReturn(MAINTENANT);
		when(fonctionnalites.etats()).thenReturn(Map.of(SimulateurCredit.INTERRUPTEUR, true));
		when(simulations.findById(SIMULATION)).thenReturn(Optional.of(simulation(CLIENTE)));
		when(consultations.save(any())).thenAnswer(appel -> appel.getArgument(0));
	}

	@Test
	@DisplayName("Critère 1 : l'ouverture est enregistrée avec sa date, son heure et la version de la fiche")
	void critere1() {
		var fiche = fiches.ouvrir(JETON, SIMULATION);

		ArgumentCaptor<ConsultationFiche> enregistree = ArgumentCaptor.forClass(ConsultationFiche.class);
		verify(consultations).save(enregistree.capture());
		assertThat(enregistree.getValue().getVersionFiche()).isEqualTo("2026-12-provisoire");
		assertThat(enregistree.getValue().getOuverteLe()).isEqualTo(MAINTENANT.toOffsetDateTime());
		assertThat(fiche.ouverteLe()).isEqualTo(MAINTENANT.toOffsetDateTime());
		assertThat(fiche.lue()).isFalse();
	}

	@Test
	@DisplayName("La fiche reprend la simulation : montant, durée, taux, TAEG, mensualité, assurance, coûts, mentions")
	void contenu() {
		var fiche = fiches.ouvrir(JETON, SIMULATION);

		assertThat(fiche.simulationId()).isEqualTo(SIMULATION);
		assertThat(fiche.version()).isEqualTo("2026-12-provisoire");
		assertThat(fiche.preteur()).isEqualTo("Banque Compte unique");
		assertThat(fiche.montant()).isEqualByComparingTo("10000");
		assertThat(fiche.dureeMois()).isEqualTo(60);
		assertThat(fiche.tauxNominalPct()).isEqualByComparingTo("5.50");
		assertThat(fiche.taegPct()).isEqualByComparingTo("6.21");
		assertThat(fiche.mensualite()).isEqualByComparingTo("193.51");
		assertThat(fiche.assuranceMensuelle()).isEqualByComparingTo("2.50");
		assertThat(fiche.tauxAssurancePct()).isEqualByComparingTo("0.30");
		assertThat(fiche.coutTotal()).isEqualByComparingTo("1610.60");
		assertThat(fiche.montantTotalDu()).isEqualByComparingTo("11610.60");
		assertThat(fiche.mentions()).anyMatch(m -> m.startsWith("Droit de rétractation : vous disposez de 14 jours"))
				.anyMatch(m -> m.startsWith("Un crédit vous engage et doit être remboursé"));
	}

	@Test
	@DisplayName("Critère 2 : la case ne peut être cochée qu'après l'ouverture ; cochée, la fiche est lue")
	void critere2() {
		when(consultations.findFirstByCustomerIdAndSimulationIdAndVersionFicheOrderByIdDesc(CLIENTE, SIMULATION,
				FicheInformationCredit.VERSION)).thenReturn(Optional.empty());
		assertThatThrownBy(() -> fiches.cocher(JETON, SIMULATION)).isInstanceOfSatisfying(DemandeRefusee.class, e -> {
			assertThat(e.getStatut()).isEqualTo(HttpStatus.CONFLICT);
			assertThat(e.getMessage()).isEqualTo("Ouvrez la fiche d'information avant de cocher la case.");
		});

		ConsultationFiche ouverte = new ConsultationFiche(CLIENTE, SIMULATION, FicheInformationCredit.VERSION,
				MAINTENANT.minusMinutes(2).toOffsetDateTime());
		when(consultations.findFirstByCustomerIdAndSimulationIdAndVersionFicheOrderByIdDesc(CLIENTE, SIMULATION,
				FicheInformationCredit.VERSION)).thenReturn(Optional.of(ouverte));
		var fiche = fiches.cocher(JETON, SIMULATION);
		assertThat(fiche.lue()).isTrue();
		assertThat(ouverte.getCocheeLe()).isEqualTo(MAINTENANT.toOffsetDateTime());

		when(dateMetier.maintenant()).thenReturn(MAINTENANT.plusHours(1));
		fiches.cocher(JETON, SIMULATION);
		assertThat(ouverte.getCocheeLe()).as("déjà cochée : date inchangée").isEqualTo(MAINTENANT.toOffsetDateTime());
	}

	@Test
	@DisplayName("Critère 3 et CU-366 : la lecture vaut pour une simulation et pour cette version de la fiche")
	void critere3() {
		when(consultations.existsByCustomerIdAndSimulationIdAndVersionFicheAndCocheeLeIsNotNull(CLIENTE, SIMULATION,
				FicheInformationCredit.VERSION)).thenReturn(true);

		assertThat(fiches.estLue(CLIENTE, SIMULATION)).isTrue();
		assertThat(fiches.estLue(CLIENTE, SIMULATION + 1)).isFalse();
	}

	@Test
	@DisplayName("Simulation d'une autre cliente ou inconnue : introuvable, rien n'est enregistré")
	void autreCliente() {
		when(simulations.findById(7L)).thenReturn(Optional.of(simulation(UUID.randomUUID())));

		assertThatThrownBy(() -> fiches.ouvrir(JETON, 7L)).isInstanceOf(SimulationIntrouvable.class)
				.hasMessage("Simulation introuvable");
		assertThatThrownBy(() -> fiches.cocher(JETON, 8L)).isInstanceOf(SimulationIntrouvable.class);
		verify(consultations, never()).save(any());
	}

	@Test
	@DisplayName("Fonctionnalité désactivée : 409")
	void desactivee() {
		when(fonctionnalites.etats()).thenReturn(Map.of(SimulateurCredit.INTERRUPTEUR, false));

		assertThatThrownBy(() -> fiches.ouvrir(JETON, SIMULATION)).isInstanceOf(DemandeRefusee.class);
		assertThatThrownBy(() -> fiches.cocher(JETON, SIMULATION)).isInstanceOf(DemandeRefusee.class);
	}

}
