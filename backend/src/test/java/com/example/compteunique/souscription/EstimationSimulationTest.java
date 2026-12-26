package com.example.compteunique.souscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilKyc;
import com.example.compteunique.simulateurav.CalculAssuranceVie.Frequence;
import com.example.compteunique.simulateurav.SimulateurAssuranceVie;
import com.example.compteunique.simulateurper.SimulateurPer;
import com.example.compteunique.souscription.EstimationSimulation.Demande;
import com.example.compteunique.souscription.EstimationSimulation.Estimation;

// CU-708 : encadré « Votre simulation », capital recalculé avec le profil de la cliente et son âge réel.
class EstimationSimulationTest {

	private static final UUID CLIENTE = UUID.randomUUID();
	private static final BigDecimal INITIAL = new BigDecimal("10000");
	private static final BigDecimal CENT = new BigDecimal("100");
	private static final BigDecimal CAPITAL = new BigDecimal("22800");

	private final CompteService comptes = mock(CompteService.class);
	private final DossierRepository dossiers = mock(DossierRepository.class);
	private final ProfilClientService profils = mock(ProfilClientService.class);
	private final ModeDeGestion gestion = mock(ModeDeGestion.class);
	private final SimulateurAssuranceVie assuranceVie = mock(SimulateurAssuranceVie.class);
	private final SimulateurPer per = mock(SimulateurPer.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final EstimationSimulation service = new EstimationSimulation(comptes, dossiers, profils, gestion,
			assuranceVie, per, dateMetier);

	@BeforeEach
	void contexte() {
		Compte compte = mock(Compte.class);
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(compte.getDossierId()).thenReturn(1L);
		when(comptes.compteCourant("j")).thenReturn(compte);
		ProfilKyc kyc = mock(ProfilKyc.class);
		when(kyc.getProfilInvestisseur()).thenReturn("PRUDENT");
		when(profils.profilValide(CLIENTE)).thenReturn(Optional.of(kyc));
		when(gestion.profilParDefaut("PRUDENT")).thenReturn(ProfilGestion.PRUDENT);
		Dossier dossier = mock(Dossier.class);
		when(dossier.getDateNaissance()).thenReturn(LocalDate.of(1980, 12, 27));
		when(dossiers.findById(1L)).thenReturn(Optional.of(dossier));
		when(dateMetier.aujourdhui()).thenReturn(LocalDate.of(2026, 12, 26));
	}

	@Test
	@DisplayName("Assurance vie : versements, fréquence et durée simulés, profil proposé à la souscription")
	void assuranceVie() {
		when(assuranceVie.estimer(INITIAL, CENT, Frequence.MENSUELLE, 8, ProfilGestion.PRUDENT)).thenReturn(CAPITAL);

		assertThat(service.estimer("j", Produit.AV, new Demande(INITIAL, CENT, Frequence.MENSUELLE, 8, null, null, null)))
				.isEqualTo(new Estimation(CAPITAL, ProfilGestion.PRUDENT, null));
	}

	@Test
	@DisplayName("PER : âge réel (45 ans la veille de l'anniversaire) utilisé et renvoyé, versement annuel compris")
	void per() {
		when(per.estimer(45, 64, INITIAL, CENT, BigDecimal.TEN, ProfilGestion.PRUDENT)).thenReturn(CAPITAL);

		assertThat(service.estimer("j", Produit.PER, new Demande(INITIAL, null, null, null, CENT, BigDecimal.TEN, 64)))
				.isEqualTo(new Estimation(CAPITAL, ProfilGestion.PRUDENT, 45));
	}

	@Test
	@DisplayName("Sans profil valide : 409")
	void sansProfil() {
		when(profils.profilValide(CLIENTE)).thenReturn(Optional.empty());
		Demande d = new Demande(INITIAL, null, null, 8, null, null, null);

		assertThatThrownBy(() -> service.estimer("j", Produit.AV, d)).isInstanceOfSatisfying(DemandeRefusee.class,
				r -> assertThat(r.getStatut()).isEqualTo(HttpStatus.CONFLICT));
	}

}
