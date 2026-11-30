package com.example.compteunique.ordres;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.ordres.OrdresService.DemandeOrdre;
import com.example.compteunique.ordres.RetraitNonDebites.RetraitRefuse;
import com.example.compteunique.souscription.ContratsSouscrits;
import com.example.compteunique.souscription.ContratsSouscrits.PremierVersement;

// Décision PO du 30/11/2026 : retrait des versements qui n'ont pas débité le compte courant.
class RetraitNonDebitesTest {

	private static final ZonedDateTime LE = ZonedDateTime.of(2026, 11, 30, 11, 0, 0, 0, DateMetier.PARIS);
	private static final UUID SOUSCRIPTION = UUID.randomUUID();
	private static final String CONTRAT = "AV-20288744";

	private final OrdreRepository ordres = mock(OrdreRepository.class);
	private final JournalRetraitRepository journal = mock(JournalRetraitRepository.class);
	private final ContratsSouscrits contrats = mock(ContratsSouscrits.class);
	private final PositionsContrat positions = mock(PositionsContrat.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final RetraitNonDebites retrait = new RetraitNonDebites(ordres, journal, contrats, positions, dateMetier);
	private final List<Ordre> base = new ArrayList<>();

	@BeforeEach
	void contratSouscrit() {
		when(dateMetier.maintenant()).thenReturn(LE);
		when(contrats.premierVersement(anyString())).thenReturn(Optional.empty());
		when(contrats.premierVersement(CONTRAT))
				.thenReturn(Optional.of(new PremierVersement(SOUSCRIPTION, new BigDecimal("500.00"))));
		when(ordres.findByNumeroContrat(CONTRAT)).thenReturn(base);
		base.add(ordre(OrdresService.idOrdre(SOUSCRIPTION, 0), TypeOrdre.VERSEMENT, "300"));
		base.add(ordre(OrdresService.idOrdre(SOUSCRIPTION, 1), TypeOrdre.VERSEMENT, "200"));
		base.add(ordre(UUID.randomUUID(), TypeOrdre.VERSEMENT, "250"));
		base.add(ordre(UUID.randomUUID(), TypeOrdre.VERSEMENT, "50"));
		base.add(ordre(UUID.randomUUID(), TypeOrdre.RACHAT, "10"));
		Ordre execute = ordre(UUID.randomUUID(), TypeOrdre.VERSEMENT, "40");
		ReflectionTestUtils.setField(execute, "statut", StatutOrdre.EXECUTE);
		base.add(execute);
	}

	private static Ordre ordre(UUID id, TypeOrdre type, String montant) {
		boolean vente = type == TypeOrdre.RACHAT;
		return new Ordre(new DemandeOrdre(id, CONTRAT, type, vente ? "UC" : null, vente ? null : "UC",
				new BigDecimal(montant)), LE.toOffsetDateTime(), LocalDate.of(2026, 11, 30));
	}

	@Test
	@DisplayName("Les ordres de la signature (500 € débités) sont gardés ; les versements « demandé » non débités (300 €) "
			+ "sont retirés ; un rachat et un ordre exécuté ne sont pas touchés ; le retrait est journalisé")
	void retire() {
		var apercu = retrait.apercu(" " + CONTRAT + " ");
		assertThat(apercu.gardes()).isEqualTo(2);
		assertThat(apercu.montantGarde()).isEqualByComparingTo("500");
		assertThat(apercu.retires()).isEqualTo(2);
		assertThat(apercu.montantRetire()).isEqualByComparingTo("300");
		assertThat(apercu.autres()).isEqualTo(2);
		assertThat(apercu.coherent()).isTrue();
		verify(ordres, never()).deleteAllInBatch(any());

		assertThat(retrait.retirer(CONTRAT)).isEqualTo(apercu);

		ArgumentCaptor<List<Ordre>> supprimes = ArgumentCaptor.captor();
		verify(ordres).deleteAllInBatch(supprimes.capture());
		assertThat(supprimes.getValue()).containsExactly(base.get(2), base.get(3));
		ArgumentCaptor<JournalRetrait> trace = ArgumentCaptor.captor();
		verify(journal).save(trace.capture());
		assertThat(trace.getValue().getRetires()).isEqualTo(2);
		assertThat(trace.getValue().getMontantRetire()).isEqualByComparingTo("300");
		assertThat(trace.getValue().getRetireLe()).isEqualTo(LE.toOffsetDateTime());
		when(journal.findTop10ByOrderByIdDesc()).thenReturn(List.of(trace.getValue()));
		assertThat(retrait.journal()).hasSize(1);
	}

	@Test
	@DisplayName("Refusé si les ordres gardés ne font pas exactement le montant débité, ou si le contrat n'est pas souscrit")
	void refus() {
		base.remove(1);
		assertThat(retrait.apercu(CONTRAT).coherent()).isFalse();
		assertThatThrownBy(() -> retrait.retirer(CONTRAT)).isInstanceOf(RetraitRefuse.class)
				.hasMessageContaining("rien n'est retiré");
		assertThatThrownBy(() -> retrait.retirer("AV-TEST-0001")).isInstanceOf(RetraitRefuse.class);
		assertThatThrownBy(() -> retrait.apercu(null)).isInstanceOf(RetraitRefuse.class);
		verify(ordres, never()).deleteAllInBatch(any());
	}

	@Test
	@DisplayName("Rien à retirer : rien n'est supprimé ni journalisé ; refusé en preprod et en prod")
	void rienARetirer() {
		base.subList(2, 6).clear();
		assertThat(retrait.retirer(CONTRAT).retires()).isZero();
		verify(journal, never()).save(any());
		doThrow(new IllegalStateException("preprod")).when(positions).verifierAutorise();
		assertThatThrownBy(() -> retrait.retirer(CONTRAT)).hasMessage("preprod");
	}

}
