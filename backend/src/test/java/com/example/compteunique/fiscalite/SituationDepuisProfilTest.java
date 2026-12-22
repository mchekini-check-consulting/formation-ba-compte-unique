package com.example.compteunique.fiscalite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.profil.Reponses;
import com.example.compteunique.profil.SituationFiscaleDuProfil.Affichee;
import com.example.compteunique.profil.SituationFiscaleDuProfil.Etat;

// CU-570 : règle d'ajout à la situation fiscale depuis le profil (avec la vraie base : ProfilSituationFiscaleIT).
class SituationDepuisProfilTest {

	private static final UUID CLIENTE = UUID.randomUUID();

	private final SituationFiscaleRepository situations = mock(SituationFiscaleRepository.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
	private final SituationDepuisProfil service = new SituationDepuisProfil(situations,
			mock(VersementPerRepository.class), dateMetier, fonctionnalites);

	@BeforeEach
	void avisEnVigueur() {
		SituationFiscale avis = mock(SituationFiscale.class);
		when(avis.getId()).thenReturn(7L);
		when(avis.getPlafondEuros()).thenReturn(new BigDecimal("4710.60"));
		when(avis.getAnneePlafond()).thenReturn(2026);
		when(avis.getTmi()).thenReturn(30);
		when(situations.findByCustomerIdOrderBySaisieLeDescIdDesc(CLIENTE)).thenReturn(List.of(avis));
		when(dateMetier.maintenant()).thenReturn(ZonedDateTime.of(2026, 12, 22, 10, 0, 0, 0, DateMetier.PARIS));
		when(fonctionnalites.etats()).thenReturn(Map.of(Fiscalite.INTERRUPTEUR, true));
	}

	private static Reponses reponses(long plafond, int annee, int tmi) {
		return new Reponses(null, null, null, null, null, null, null, null, null, plafond, annee, tmi, null);
	}

	@Test
	@DisplayName("État : lisible, désactivée, illisible si la base ne répond pas")
	void etat() {
		assertThat(service.etat(CLIENTE)).isEqualTo(Etat.LISIBLE);
		when(situations.findByCustomerIdOrderBySaisieLeDescIdDesc(CLIENTE))
				.thenThrow(new DataAccessResourceFailureException("base"));
		assertThat(service.etat(CLIENTE)).isEqualTo(Etat.ILLISIBLE);
		when(fonctionnalites.etats()).thenReturn(Map.of());
		assertThat(service.etat(CLIENTE)).isEqualTo(Etat.DESACTIVEE);
	}

	@Test
	@DisplayName("Aucune ligne : valeurs égales à l'euro inférieur, rien d'enregistré, écran sans situation ou périmé")
	void aucuneLigne() {
		assertThat(service.profilValide(CLIENTE, reponses(4710, 2026, 30), new Affichee(1L))).isTrue();
		assertThat(service.profilValide(CLIENTE, reponses(4711, 2026, 30), null)).isFalse();
		for (Affichee perimee : new Affichee[] { new Affichee(null), new Affichee(1L) }) {
			assertThatThrownBy(() -> service.profilValide(CLIENTE, reponses(4711, 2026, 30), perimee))
					.isInstanceOf(DemandeRefusee.class).hasMessage(SituationDepuisProfil.MESSAGE_CHANGEE);
		}
		when(situations.findByCustomerIdOrderBySaisieLeDescIdDesc(CLIENTE)).thenReturn(List.of());
		assertThat(service.profilValide(CLIENTE, reponses(1, 2026, 0), new Affichee(null))).isTrue();
		verify(situations, never()).save(any());
	}

	@Test
	@DisplayName("Une ligne SAISIE si le plafond, l'année ou la TMI change ; centimes gardés si le plafond n'a pas changé")
	void uneLigneParChangement() {
		service.profilValide(CLIENTE, reponses(5000, 2026, 30), new Affichee(7L));
		service.profilValide(CLIENTE, reponses(4710, 2025, 30), new Affichee(7L));
		service.profilValide(CLIENTE, reponses(4710, 2026, 41), new Affichee(7L));

		ArgumentCaptor<SituationFiscale> ajoutees = ArgumentCaptor.forClass(SituationFiscale.class);
		verify(situations, org.mockito.Mockito.times(3)).save(ajoutees.capture());
		assertThat(ajoutees.getAllValues())
				.extracting(s -> s.getPlafondEuros() + " " + s.getAnneePlafond() + " " + s.getTmi() + " " + s.getOrigine())
				.containsExactly("5000 2026 30 SAISIE", "4710.60 2025 30 SAISIE", "4710.60 2026 41 SAISIE");
	}

}
