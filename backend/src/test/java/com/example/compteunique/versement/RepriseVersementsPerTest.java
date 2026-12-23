package com.example.compteunique.versement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.fiscalite.Fiscalite;
import com.example.compteunique.fiscalite.Fiscalite.Origine;
import com.example.compteunique.fiscalite.Fiscalite.VersementSigne;
import com.example.compteunique.souscription.ContratsSouscrits;

// CU-564 : ordre des dates, versements déjà enregistrés ignorés, cliente en erreur isolée, logs sans donnée personnelle.
class RepriseVersementsPerTest {

	private static final LocalDate NAISSANCE = LocalDate.of(1980, 5, 12);
	private static final UUID LEA = UUID.randomUUID();
	private static final UUID ZOE = UUID.randomUUID();

	private final Fiscalite fiscalite = mock(Fiscalite.class);
	private final ContratsSouscrits souscrits = mock(ContratsSouscrits.class);
	private final VersementLibreRepository versements = mock(VersementLibreRepository.class);
	private final RemboursementRepository remboursements = mock(RemboursementRepository.class);
	private final CompteRepository comptes = mock(CompteRepository.class);
	private final DossierRepository dossiers = mock(DossierRepository.class);
	private final RepriseVersementsPer reprise = new RepriseVersementsPer(fiscalite, souscrits, versements,
			remboursements, comptes, dossiers);

	@BeforeEach
	void clientes() {
		Compte compte = mock(Compte.class);
		Dossier dossier = mock(Dossier.class);
		when(compte.getDossierId()).thenReturn(7L);
		when(comptes.findByCustomerId(any())).thenReturn(List.of(compte));
		when(dossiers.findById(7L)).thenReturn(Optional.of(dossier));
		when(dossier.getDateNaissance()).thenReturn(NAISSANCE);
		when(fiscalite.active()).thenReturn(true);
	}

	private static VersementSigne versement(UUID cliente, Origine origine, String reference, int jour) {
		LocalDate le = LocalDate.of(2026, 11, jour);
		return new VersementSigne(cliente, origine, reference, "PER-SECRET", new BigDecimal("150"), le,
				le.atTime(10, 0).atOffset(ZoneOffset.UTC));
	}

	@Test
	void parOrdreDeDateSansLesVersementsDejaEnregistres() {
		VersementSigne souscription = versement(LEA, Origine.SOUSCRIPTION, "1", 20);
		VersementSigne libre = versement(LEA, Origine.VERSEMENT_LIBRE, "a", 10);
		VersementSigne deja = versement(LEA, Origine.VERSEMENT_LIBRE, "b", 5);
		when(souscrits.premiersVersementsPer()).thenReturn(List.of(souscription));
		when(versements.versementsPerSignes()).thenReturn(List.of(deja, libre));
		when(fiscalite.referencesSignees(Origine.VERSEMENT_LIBRE)).thenReturn(Set.of("b"));
		when(fiscalite.reprendre(any(), any())).thenReturn(true);

		assertThat(reprise.executer()).isEqualTo(2);

		var ordre = inOrder(fiscalite);
		ordre.verify(fiscalite).reprendre(libre, NAISSANCE);
		ordre.verify(fiscalite).reprendre(souscription, NAISSANCE);
		verify(fiscalite, never()).reprendre(deja, NAISSANCE);
	}

	@Test
	void clienteEnErreurSansBloquerLesAutresNiDonneePersonnelleDansLesLogs() {
		VersementSigne enErreur = versement(LEA, Origine.SOUSCRIPTION, "1", 1);
		VersementSigne suivant = versement(LEA, Origine.VERSEMENT_LIBRE, "a", 2);
		VersementSigne autre = versement(ZOE, Origine.SOUSCRIPTION, "2", 3);
		when(souscrits.premiersVersementsPer()).thenReturn(List.of(enErreur, autre));
		when(versements.versementsPerSignes()).thenReturn(List.of(suivant));
		when(fiscalite.reprendre(enErreur, NAISSANCE)).thenThrow(new IllegalStateException("PER-SECRET " + LEA));
		when(fiscalite.reprendre(autre, NAISSANCE)).thenReturn(true);
		Logger logger = (Logger) LoggerFactory.getLogger(RepriseVersementsPer.class);
		ListAppender<ILoggingEvent> lignes = new ListAppender<>();
		lignes.start();
		logger.addAppender(lignes);
		try {
			assertThat(reprise.executer()).isEqualTo(1);
		} finally {
			logger.detachAppender(lignes);
		}

		verify(fiscalite, never()).reprendre(suivant, NAISSANCE);
		assertThat(lignes.list).extracting(ILoggingEvent::getFormattedMessage).containsExactly(
				"reprise des versements PER : une cliente en erreur, les autres continuent",
				"reprise des versements PER : 1 versements repris");
		assertThat(lignes.list).allSatisfy(l -> {
			assertThat(l.getThrowableProxy()).isNull();
			assertThat(l.getMDCPropertyMap().toString()).doesNotContain("SECRET", LEA.toString());
		});
		assertThat(lignes.list.get(0).getMDCPropertyMap()).containsEntry("err", "IllegalStateException");
	}

	@Test
	void lectureImpossibleApresUnRemboursementSansErreurPourLeRemboursement() {
		when(souscrits.premiersVersementsPer()).thenThrow(new IllegalStateException("base indisponible"));

		assertThatCode(reprise::apresRemboursement).doesNotThrowAnyException();
	}

	@Test
	void interrupteurDesactiveRienNEstLu() {
		when(fiscalite.active()).thenReturn(false);

		assertThat(reprise.executer()).isZero();

		verifyNoInteractions(souscrits, versements);
	}

}
