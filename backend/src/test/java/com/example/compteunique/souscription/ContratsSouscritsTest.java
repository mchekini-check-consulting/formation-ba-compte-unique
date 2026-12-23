package com.example.compteunique.souscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.compteunique.ordres.OrdresService;

// V9 (décision PO du 02/12/2026) : les ordres du premier versement d'un contrat souscrit sont reconnus pour être remboursés.
class ContratsSouscritsTest {

	private static final String CONTRAT = "AV-0001";

	private final SouscriptionRepository souscriptions = mock(SouscriptionRepository.class);
	private final ContratsSouscrits contrats = new ContratsSouscrits(souscriptions,
			mock(BeneficiaireClauseRepository.class));

	@Test
	@DisplayName("Ordres du premier versement (calculés à partir du contrat) reconnus ; autre ordre ou contrat non souscrit : non")
	void ordresDuPremierVersement() {
		Souscription souscription = mock(Souscription.class);
		when(souscription.getMontant()).thenReturn(new BigDecimal("500"));
		when(souscriptions.findByNumeroContrat(CONTRAT)).thenReturn(Optional.of(souscription));
		UUID premier = ContratsSouscrits.idPremierVersement(CONTRAT);

		assertThat(contrats.estDuPremierVersement(CONTRAT, OrdresService.idOrdre(premier, 0))).isTrue();
		assertThat(contrats.estDuPremierVersement(CONTRAT, OrdresService.idOrdre(premier, 4))).isTrue();
		assertThat(contrats.estDuPremierVersement(CONTRAT, UUID.randomUUID())).isFalse();
		assertThat(contrats.estDuPremierVersement("AV-TEST-0001", OrdresService.idOrdre(premier, 0))).isFalse();
		assertThat(contrats.premierVersement(CONTRAT).orElseThrow().montant()).isEqualByComparingTo("500");
	}

	@Test
	@DisplayName("Suivi (PO 03/12/2026) : date d'encaissement du premier versement = date de signature à Paris (signé le "
			+ "30/11 à 23 h 30 UTC → 01/12) ; autre ordre : vide")
	void encaissementDuPremierVersement() {
		Souscription souscription = mock(Souscription.class);
		when(souscription.getSigneeLe()).thenReturn(OffsetDateTime.parse("2026-11-30T23:30:00Z"));
		when(souscriptions.findByNumeroContrat(CONTRAT)).thenReturn(Optional.of(souscription));
		UUID premier = ContratsSouscrits.idPremierVersement(CONTRAT);

		assertThat(contrats.encaissementDuPremierVersement(CONTRAT, OrdresService.idOrdre(premier, 2)))
				.contains(LocalDate.of(2026, 12, 1));
		assertThat(contrats.encaissementDuPremierVersement(CONTRAT, UUID.randomUUID())).isEmpty();
		assertThat(contrats.encaissementDuPremierVersement("AV-AUTRE", OrdresService.idOrdre(premier, 2))).isEmpty();
	}

}
