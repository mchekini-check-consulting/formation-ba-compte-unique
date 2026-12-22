package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.credit.CreditsCliente.Credit;
import com.example.compteunique.credit.CreditsCliente.StatutCredit;

// CU-354 : crédits de la cliente lus dans ses offres de prêt (crédit signé = offre ACCEPTEE, CU-369).
class CreditsOffresPretTest {

	private static final UUID CLIENTE = UUID.fromString("00000000-0000-0000-0000-000000000001");

	private final OffrePretRepository offres = mock(OffrePretRepository.class);
	private final CreditsOffresPret credits = new CreditsOffresPret(offres, 14);

	private static OffrePret offre(long id, String statut) {
		OffrePret o = new OffrePret();
		ReflectionTestUtils.setField(o, "id", id);
		ReflectionTestUtils.setField(o, "statut", statut);
		ReflectionTestUtils.setField(o, "montant", new BigDecimal("3000.00"));
		ReflectionTestUtils.setField(o, "mensualite", new BigDecimal("90.00"));
		return o;
	}

	@Test
	@DisplayName("Offres envoyées, bloquées : pas de crédit (rubrique « Aucun produit »)")
	void offresNonSignees() {
		when(offres.findByCustomerIdOrderByIdAsc(CLIENTE))
				.thenReturn(List.of(offre(1, OffrePret.ENVOYEE), offre(2, OffrePret.BLOQUEE)));

		assertThat(credits.credits(CLIENTE)).isEmpty();
	}

	@Test
	@DisplayName("Offre acceptée sans date de signature : erreur, donc rubrique indisponible, jamais de date fausse")
	void offreAccepteeSansDate() {
		when(offres.findByCustomerIdOrderByIdAsc(CLIENTE)).thenReturn(List.of(offre(3, CreditsOffresPret.ACCEPTEE)));

		assertThatThrownBy(() -> credits.credits(CLIENTE)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("CU-369 : offre signée le 10/12/2026 à 23 h 30 UTC (le 11 à Paris) → crédit en attente des fonds, signé le 11")
	void offreSignee() {
		OffrePret signee = offre(4, OffrePret.ACCEPTEE);
		ReflectionTestUtils.setField(signee, "accepteeLe",
				java.time.OffsetDateTime.of(2026, 12, 10, 23, 30, 0, 0, java.time.ZoneOffset.UTC));
		when(offres.findByCustomerIdOrderByIdAsc(CLIENTE)).thenReturn(List.of(signee));

		List<Credit> liste = credits.credits(CLIENTE);

		assertThat(liste).hasSize(1);
		assertThat(liste.get(0).statut()).isEqualTo(StatutCredit.EN_ATTENTE_DES_FONDS);
		assertThat(liste.get(0).finRetractation()).isEqualTo(LocalDate.of(2026, 12, 25));
	}

	@Test
	@DisplayName("Crédit signé le 10/12/2026, délai de 14 jours : en attente des fonds, rétractation jusqu'au 24/12/2026")
	void creditSigne() {
		Credit c = Credit.enAttenteDesFonds("3", new BigDecimal("3000.00"), new BigDecimal("90.00"),
				LocalDate.of(2026, 12, 10), 14);

		assertThat(c.statut()).isEqualTo(StatutCredit.EN_ATTENTE_DES_FONDS);
		assertThat(c.finRetractation()).isEqualTo(LocalDate.of(2026, 12, 24));
		assertThat(c.capitalRestantDu()).isNull();
		assertThat(c.prochaineEcheance()).isNull();
	}

}
