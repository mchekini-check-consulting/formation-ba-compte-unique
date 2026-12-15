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
import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.ClienteNonConnecteeException;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.credit.BudgetCliente.Budget;
import com.example.compteunique.credit.SituationFinanciereCliente.SaisieRefusee;
import com.example.compteunique.credit.SituationFinanciereCliente.Saisie;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fonctionnalites.Fonctionnalites;

// CU-363 : critères d'acceptation de la déclaration des revenus et charges.
class SituationFinanciereClienteTest {

	private static final String JETON = "jeton";
	private static final UUID CLIENTE = UUID.randomUUID();
	private static final ZonedDateTime MAINTENANT = ZonedDateTime.of(2026, 12, 15, 10, 0, 0, 0, DateMetier.PARIS);
	private static final Budget BUDGET = new Budget(new BigDecimal("2500.00"), new BigDecimal("700.00"),
			new BigDecimal("150.00"));

	private final CompteService comptes = mock(CompteService.class);
	private final SituationFinanciereRepository situations = mock(SituationFinanciereRepository.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
	private final SituationFinanciereCliente service = new SituationFinanciereCliente(comptes, situations, dateMetier,
			fonctionnalites);

	@BeforeEach
	void contexte() {
		Compte compte = mock(Compte.class);
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(comptes.compteCourant(JETON)).thenReturn(compte);
		when(dateMetier.maintenant()).thenReturn(MAINTENANT);
		when(fonctionnalites.etats()).thenReturn(Map.of(SimulateurCredit.INTERRUPTEUR, true));
		when(situations.findFirstByCustomerIdOrderByIdDesc(CLIENTE)).thenReturn(Optional.empty());
		when(situations.save(any())).thenAnswer(appel -> appel.getArgument(0));
	}

	private void declareeIlYa(ZonedDateTime le) {
		when(situations.findFirstByCustomerIdOrderByIdDesc(CLIENTE))
				.thenReturn(Optional.of(new SituationFinanciere(CLIENTE, BUDGET, le.toOffsetDateTime())));
	}

	@Test
	@DisplayName("Première fois : formulaire vide, aucun budget pour le simulateur")
	void rienDeclare() {
		var etat = service.consulter(JETON);

		assertThat(etat.revenusNets()).isNull();
		assertThat(etat.declareeLe()).isNull();
		assertThat(etat.aJour()).isFalse();
		assertThat(etat.message()).isNull();
		assertThat(service.budget(CLIENTE)).isEmpty();
	}

	@Test
	@DisplayName("Critère 1 : montants de moins de 12 mois pré-remplis avec leur date et repris par le simulateur")
	void critere1MoinsDe12Mois() {
		declareeIlYa(MAINTENANT.minusMonths(12).plusDays(1));

		var etat = service.consulter(JETON);

		assertThat(etat.revenusNets()).isEqualByComparingTo("2500");
		assertThat(etat.loyerOuCreditImmobilier()).isEqualByComparingTo("700");
		assertThat(etat.creditsEnCours()).isEqualByComparingTo("150");
		assertThat(etat.declareeLe()).isEqualTo(MAINTENANT.minusMonths(12).plusDays(1).toOffsetDateTime());
		assertThat(etat.aJour()).isTrue();
		assertThat(etat.message()).isNull();
		assertThat(service.budget(CLIENTE)).contains(BUDGET);
	}

	@Test
	@DisplayName("Plus de 12 mois (BA) : pré-remplis avec un message, non repris par le simulateur")
	void plusDe12Mois() {
		declareeIlYa(MAINTENANT.minusMonths(12));

		var etat = service.consulter(JETON);

		assertThat(etat.revenusNets()).isEqualByComparingTo("2500");
		assertThat(etat.aJour()).isFalse();
		assertThat(etat.message()).isEqualTo("Ces montants datent de plus de 12 mois : vérifiez-les et validez.");
		assertThat(service.budget(CLIENTE)).isEmpty();
	}

	@Test
	@DisplayName("Critère 2 : les nouveaux montants sont enregistrés avec la date de saisie et remplacent les anciens")
	void critere2() {
		var etat = service.declarer(JETON,
				new Saisie(new BigDecimal("3000"), BigDecimal.ZERO, new BigDecimal("89.90")));

		assertThat(etat.revenusNets()).isEqualByComparingTo("3000");
		assertThat(etat.loyerOuCreditImmobilier()).isEqualByComparingTo("0");
		assertThat(etat.creditsEnCours()).isEqualByComparingTo("89.90");
		assertThat(etat.declareeLe()).isEqualTo(MAINTENANT.toOffsetDateTime());
		assertThat(etat.aJour()).isTrue();
		verify(situations).save(any(SituationFinanciere.class));
	}

	@Test
	@DisplayName("Critère 3 : un revenu à 0 € affiche « Indiquez vos revenus mensuels »")
	void critere3() {
		assertThatThrownBy(() -> service.declarer(JETON, new Saisie(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO)))
				.isInstanceOfSatisfying(SaisieRefusee.class, e -> assertThat(e.getChamps())
						.containsExactly(Map.entry("revenusNets", "Indiquez vos revenus mensuels")));
		verify(situations, never()).save(any());
	}

	@Test
	@DisplayName("Revenus et charges absents, négatifs, trop grands ou avec plus de deux décimales : refusés")
	void montantsInvalides() {
		assertThatThrownBy(() -> service.declarer(JETON, null)).isInstanceOfSatisfying(SaisieRefusee.class,
				e -> assertThat(e.getChamps()).containsOnlyKeys("revenusNets", "loyerOuCreditImmobilier",
						"creditsEnCours"));
		assertThatThrownBy(() -> service.declarer(JETON,
				new Saisie(new BigDecimal("2000.001"), new BigDecimal("-1"), new BigDecimal("1000000.01"))))
				.isInstanceOfSatisfying(SaisieRefusee.class, e -> assertThat(e.getChamps()).containsExactly(
						Map.entry("revenusNets", SituationFinanciereCliente.MONTANT),
						Map.entry("loyerOuCreditImmobilier", SituationFinanciereCliente.MONTANT),
						Map.entry("creditsEnCours", SituationFinanciereCliente.MONTANT)));
		var etat = service.declarer(JETON,
				new Saisie(new BigDecimal("1000000"), new BigDecimal("1000000.00"), BigDecimal.ZERO));
		assertThat(etat.revenusNets()).isEqualByComparingTo("1000000");
	}

	@Test
	@DisplayName("Fonctionnalité désactivée : 409 ; sans session : refus")
	void accesRefuse() {
		when(comptes.compteCourant(null)).thenThrow(new ClienteNonConnecteeException());
		assertThatThrownBy(() -> service.consulter(null)).isInstanceOf(ClienteNonConnecteeException.class);

		when(fonctionnalites.etats()).thenReturn(Map.of(SimulateurCredit.INTERRUPTEUR, false));
		assertThatThrownBy(() -> service.consulter(JETON)).isInstanceOfSatisfying(DemandeRefusee.class,
				e -> assertThat(e.getStatut()).isEqualTo(HttpStatus.CONFLICT));
		assertThatThrownBy(() -> service.declarer(JETON, null)).isInstanceOf(DemandeRefusee.class);
	}

}
