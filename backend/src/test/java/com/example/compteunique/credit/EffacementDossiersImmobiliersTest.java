package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.example.compteunique.datemetier.DateMetier;

class EffacementDossiersImmobiliersTest {

	private static final LocalDate JOUR = LocalDate.of(2026, 12, 24);

	private final DossierImmobilierRepository dossiers = mock(DossierImmobilierRepository.class);
	private final SituationDeclareeRepository situations = mock(SituationDeclareeRepository.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final EffacementDossiersImmobiliers tache = new EffacementDossiersImmobiliers(dossiers, situations, dateMetier,
			new TransactionTemplate(mock(PlatformTransactionManager.class)));

	@BeforeEach
	void contexte() {
		when(dateMetier.maintenant()).thenReturn(JOUR.atTime(10, 0).atZone(DateMetier.PARIS));
	}

	@Test
	@DisplayName("Une fois par jour métier : les dossiers d'abord, puis les situations restées sans dossier")
	void uneFoisParJour() {
		when(dateMetier.aujourdhui()).thenReturn(JOUR);
		tache.verifier();
		tache.verifier();
		var ordre = inOrder(dossiers, situations);
		ordre.verify(dossiers).tracerEffacement(eq(JOUR), any());
		ordre.verify(dossiers).effacerAu(JOUR);
		ordre.verify(situations).effacerSansDossierAu(JOUR);
		when(dateMetier.aujourdhui()).thenReturn(JOUR.plusDays(1));
		tache.verifier();
		verify(situations).effacerSansDossierAu(JOUR.plusDays(1));
	}

	@Test
	@DisplayName("Panne : la tâche ne s'arrête pas et réessaie au passage suivant")
	void panne() {
		when(dateMetier.aujourdhui()).thenReturn(JOUR);
		when(dossiers.effacerAu(any())).thenThrow(new IllegalStateException()).thenReturn(0);
		assertThatCode(tache::verifier).doesNotThrowAnyException();
		tache.verifier();
		verify(dossiers, times(2)).effacerAu(JOUR);
	}

}
