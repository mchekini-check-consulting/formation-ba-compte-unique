package com.example.compteunique.ordres;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;

import com.example.compteunique.ordres.OrdresService.VersementRejete;

// AV-03 (CU-332) / PER-05 (CU-350) : date d'investissement prévue du récapitulatif et versements rejetés (V9).
class VersementsRejetesTest {

	private static final LocalDate MARDI = LocalDate.of(2026, 12, 1);
	private static final String CONTRAT = "AV-0001";
	private static final String UC = "QZ0000000017";

	private final OrdresEnMemoire ordres = new OrdresEnMemoire();

	@Test
	@DisplayName("Date d'investissement prévue : le jour même avant 12 h un jour ouvré, sinon le jour ouvré suivant")
	void dateInvestissementPrevue() {
		ordres.heure(MARDI, 11);
		assertThat(ordres.service.dateExecutionPrevue()).isEqualTo(MARDI);

		ordres.heure(MARDI, 12);
		assertThat(ordres.service.dateExecutionPrevue()).isEqualTo(MARDI.plusDays(1));

		ordres.heure(LocalDate.of(2026, 12, 5), 9);
		assertThat(ordres.service.dateExecutionPrevue()).isEqualTo(LocalDate.of(2026, 12, 7));
	}

	@Test
	@DisplayName("V9 : seuls les versements rejetés du contrat, du plus ancien au plus récent, avec leur motif")
	void versementsRejetes() {
		ordres.heure(MARDI, 10);
		Ordre premier = ordres.passer(CONTRAT, TypeOrdre.VERSEMENT, null, UC, "100");
		ordres.passer(CONTRAT, TypeOrdre.VERSEMENT, null, UC, "50");
		ordres.heure(MARDI, 11);
		Ordre second = ordres.passer(CONTRAT, TypeOrdre.VERSEMENT, null, UC, "70");
		Ordre autreContrat = ordres.passer("AV-0002", TypeOrdre.VERSEMENT, null, UC, "80");
		premier.rejeter("Support suspendu");
		second.rejeter("Support retiré du catalogue");
		autreContrat.rejeter("Support suspendu");

		assertThat(ordres.service.versementsRejetes(CONTRAT)).extracting(VersementRejete::id, VersementRejete::motif)
				.containsExactly(org.assertj.core.groups.Tuple.tuple(premier.getId(), "Support suspendu"),
						org.assertj.core.groups.Tuple.tuple(second.getId(), "Support retiré du catalogue"));
		VersementRejete rejete = ordres.service.versementsRejetes(CONTRAT).getFirst();
		assertThat(rejete.codeSupport()).isEqualTo(UC);
		assertThat(rejete.montant()).isEqualByComparingTo("100");
		assertThat(rejete.dateExecutionPrevue()).isEqualTo(MARDI);
		assertThat(ordres.service.versementsRejetes("AV-INCONNU")).isEmpty();
	}

}
