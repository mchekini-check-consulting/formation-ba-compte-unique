package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.documents.MesDocuments;
import com.example.compteunique.documents.NouveauDocument;
import com.example.compteunique.documents.TypeDocument;

// CU-368 : critères d'acceptation de l'offre de prêt.
class OffresPretTest {

	private static final UUID CLIENTE = UUID.randomUUID();
	/** 15 décembre 2026, 11 h à Paris. */
	private static final ZonedDateTime MAINTENANT = ZonedDateTime.of(2026, 12, 15, 11, 0, 0, 0, DateMetier.PARIS);

	private final OffrePretRepository depot = mock(OffrePretRepository.class);
	private final TauxUsure tauxUsure = mock(TauxUsure.class);
	private final MesDocuments documents = mock(MesDocuments.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final OffresPret offres = new OffresPret(depot, tauxUsure, documents, dateMetier);

	private final DemandeCredit demande = new DemandeCredit(CLIENTE, 41L, new BigDecimal("10000.00"), 60,
			DemandeCredit.ACCEPTEE, null, MAINTENANT.toOffsetDateTime());
	private final SimulationCredit simulation = new SimulationCredit(CLIENTE, new BigDecimal("10000.00"), 60,
			new TauxCredit.Taux(new BigDecimal("5.50"), new BigDecimal("0.30")), new BigDecimal("193.51"),
			new BigDecimal("6.21"), new BigDecimal("1610.60"), null, MAINTENANT.toOffsetDateTime());

	@BeforeEach
	void contexte() {
		ReflectionTestUtils.setField(demande, "id", 7L);
		when(dateMetier.maintenant()).thenReturn(MAINTENANT);
		when(tauxUsure.enVigueur()).thenReturn(new BigDecimal("8.00"));
		when(depot.findByDemandeId(7L)).thenReturn(Optional.empty());
		when(depot.save(any())).thenAnswer(appel -> appel.getArgument(0));
	}

	private OffrePret preparee() {
		OffrePret offre = offres.preparer(demande, simulation);
		when(depot.findByDemandeId(7L)).thenReturn(Optional.of(offre));
		return offre;
	}

	@Test
	@DisplayName("Critère 1 : offre envoyée avec montant, TAEG, mensualités, coût total et rétractation de 14 jours")
	void critere1() {
		OffrePret offre = preparee();

		assertThat(offre.getStatut()).isEqualTo(OffrePret.ENVOYEE);
		assertThat(offre.getEnvoyeeLe()).isEqualTo(MAINTENANT.toOffsetDateTime());
		assertThat(offre.getExpireLe()).isEqualTo(MAINTENANT.plusDays(15).toOffsetDateTime());
		assertThat(offre.getTauxUsure()).isEqualByComparingTo("8.00");
		var vue = offres.vue(demande).orElseThrow();
		assertThat(vue.statut()).isEqualTo("Envoyée");
		assertThat(vue.montant()).isEqualByComparingTo("10000");
		assertThat(vue.dureeMois()).isEqualTo(60);
		assertThat(vue.mensualite()).isEqualByComparingTo("193.51");
		assertThat(vue.taegPct()).isEqualByComparingTo("6.21");
		assertThat(vue.coutTotal()).isEqualByComparingTo("1610.60");
		assertThat(vue.montantTotalDu()).isEqualByComparingTo("11610.60");
		assertThat(vue.retractation()).contains("14 jours calendaires");
		assertThat(vue.version()).isEqualTo("2026-12-provisoire");
		assertThat(vue.message()).isNull();

		ArgumentCaptor<NouveauDocument> document = ArgumentCaptor.forClass(NouveauDocument.class);
		verify(documents).conserver(eq(CLIENTE), document.capture());
		assertThat(document.getValue().type()).isEqualTo(TypeDocument.OFFRE_PRET);
		assertThat(document.getValue().titre()).isEqualTo("Offre de prêt personnel");
		assertThat(document.getValue().contenu())
				.contains("Montant du crédit : 10 000,00 €")
				.contains("Durée : 60 mois, soit 60 mensualités de 193,51 €")
				.contains("TAEG : 6,21 %")
				.contains("Coût total du crédit : 1 610,60 €")
				.contains("Montant total dû : 11 610,60 €")
				.contains("Offre envoyée le 15/12/2026, valable jusqu'au 30/12/2026 (15 jours).")
				.contains("Droit de rétractation : Vous disposez d'un délai de 14 jours calendaires")
				.contains("Document provisoire");
		offres.exigerValide(offre);
	}

	@Test
	@DisplayName("Critère 2 : TAEG au-dessus du taux d'usure, offre bloquée, rien n'est envoyé")
	void critere2() {
		when(tauxUsure.enVigueur()).thenReturn(new BigDecimal("6.20"));
		OffrePret offre = preparee();

		assertThat(offre.getStatut()).isEqualTo(OffrePret.BLOQUEE);
		assertThat(offre.getEnvoyeeLe()).isNull();
		assertThat(offre.getTauxUsure()).isEqualByComparingTo("6.20");
		verify(depot).save(offre);
		verify(documents, never()).conserver(any(), any());
		var vue = offres.vue(demande).orElseThrow();
		assertThat(vue.statut()).isEqualTo("Bloquée");
		assertThat(vue.montant()).isNull();
		assertThat(vue.message()).isEqualTo("Votre offre est en cours de vérification par nos services.");
		assertThatThrownBy(() -> offres.exigerValide(offre)).isInstanceOf(com.example.compteunique.beneficiaire.DemandeRefusee.class);
	}

	@Test
	@DisplayName("TAEG égal au taux d'usure : offre envoyée")
	void egalAuTauxUsure() {
		when(tauxUsure.enVigueur()).thenReturn(new BigDecimal("6.21"));
		assertThat(preparee().getStatut()).isEqualTo(OffrePret.ENVOYEE);
	}

	@Test
	@DisplayName("Critère 3 : plus de 15 jours après l'envoi, l'offre est expirée et ne peut plus être acceptée")
	void critere3() {
		OffrePret offre = preparee();

		when(dateMetier.maintenant()).thenReturn(MAINTENANT.plusDays(15));
		assertThat(offres.vue(demande).orElseThrow().statut()).isEqualTo("Envoyée");

		when(dateMetier.maintenant()).thenReturn(MAINTENANT.plusDays(15).plusMinutes(1));
		var vue = offres.vue(demande).orElseThrow();
		assertThat(vue.statut()).isEqualTo("Expirée");
		assertThat(vue.message()).isEqualTo("Cette offre a expiré le 30/12/2026 : faites une nouvelle demande.");
		assertThatThrownBy(() -> offres.exigerValide(offre)).isInstanceOf(com.example.compteunique.beneficiaire.DemandeRefusee.class)
				.hasMessage("Cette offre a expiré le 30/12/2026 : faites une nouvelle demande.");
	}

	@Test
	@DisplayName("Une seule offre par demande : la redemander renvoie la même, sans nouveau document")
	void uneSeuleOffre() {
		OffrePret offre = preparee();
		assertThat(offres.preparer(demande, simulation)).isSameAs(offre);
		verify(depot).save(any());
		verify(documents).conserver(any(), any());
	}

	@Test
	@DisplayName("Pas d'offre : rien à afficher")
	void sansOffre() {
		assertThat(offres.vue(demande)).isEmpty();
	}

}
