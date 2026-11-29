package com.example.compteunique.gestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.compteunique.catalogue.Adequation;
import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.catalogue.SupportsEligibles;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.ordres.OrdresService;
import com.example.compteunique.ordres.PositionsContrat;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilKyc;

// CU-377 (D2) : le fonds en euros dans le module Gestion.
class FondsEurosGestionTest {

	private static final ZonedDateTime LE = ZonedDateTime.of(2026, 12, 1, 10, 0, 0, 0, DateMetier.PARIS);
	private static final UUID CLIENTE = UUID.randomUUID();

	private final CompteService comptes = mock(CompteService.class);
	private final ProfilClientService profils = mock(ProfilClientService.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final SupportsEligibles supports = mock(SupportsEligibles.class);
	private final CatalogueService catalogue = mock(CatalogueService.class);
	private final PositionsContrat positions = mock(PositionsContrat.class);
	private final OrdresService ordres = mock(OrdresService.class);
	private final ContratGestionRepository contrats = mock(ContratGestionRepository.class);
	private final ParametreMandatRepository mandats = mock(ParametreMandatRepository.class);
	private final QuotaNonCoteAvRepository quotas = mock(QuotaNonCoteAvRepository.class);
	private final ModeDeGestion service = new ModeDeGestion(comptes, profils, dateMetier, supports, catalogue, positions,
			ordres, contrats, mock(ChangementGestionRepository.class), mandats, mock(GrilleHorizonPerRepository.class),
			quotas, mock(ReequilibrageRepository.class), mock(SignalementNonCoteRepository.class),
			mock(Adequation.class), true);

	@Test
	@DisplayName("Produit d'un contrat : PER ou assurance vie, vide pour un contrat inconnu")
	void produitDuContrat() {
		when(contrats.findByNumeroContrat("PER-1")).thenReturn(Optional.of(
				new ContratGestion("PER-1", CLIENTE, Produit.PER, 2041, ProfilGestion.EQUILIBRE, LE.toOffsetDateTime())));

		assertThat(service.produit("PER-1")).contains(Produit.PER);
		assertThat(service.produit("X-1")).isEmpty();
	}

	@Test
	@DisplayName("Passage en gestion pilotée : le fonds en euros n'est pas arbitré, les unités de compte le sont")
	void fondsEnEurosNonArbitre() {
		Compte compte = mock(Compte.class);
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(comptes.compteCourant("jeton")).thenReturn(compte);
		when(dateMetier.maintenant()).thenReturn(LE);
		ProfilKyc kyc = mock(ProfilKyc.class);
		when(kyc.getProfilInvestisseur()).thenReturn("EQUILIBRE");
		when(profils.profilValide(CLIENTE)).thenReturn(Optional.of(kyc));
		ContratGestion contrat = new ContratGestion("AV-1", CLIENTE, Produit.AV, null, ProfilGestion.EQUILIBRE,
				LE.toOffsetDateTime());
		contrat.changer(ModeGestion.LIBRE, ProfilGestion.EQUILIBRE, null, LE.toOffsetDateTime());
		when(contrats.findWithLockByCustomerIdAndProduit(any(), any())).thenReturn(Optional.of(contrat));
		when(quotas.findById(any())).thenReturn(
				Optional.of(new QuotaNonCoteAv(ProfilGestion.EQUILIBRE, BigDecimal.ZERO, LE.toOffsetDateTime())));
		when(mandats.findById(any())).thenReturn(Optional.of(
				new ParametreMandat(Produit.AV, BigDecimal.ONE, BigDecimal.TEN, LE.toOffsetDateTime())));
		when(supports.lister(any(), anyString())).thenReturn(AllocationTest.CATALOGUE);
		when(positions.encoursParSupport("AV-1")).thenReturn(new TreeMap<>(
				Map.of(FondsEuros.CODE, new BigDecimal("3000.00"), "QZ0000000298", new BigDecimal("1000.00"))));
		when(ordres.montantDisponible("AV-1", "QZ0000000298")).thenReturn(new BigDecimal("1000.00"));

		service.choisir("jeton", Produit.AV, ModeGestion.PILOTEE, null);

		verify(ordres, never()).montantDisponible("AV-1", FondsEuros.CODE);
		org.mockito.ArgumentCaptor<OrdresService.DemandeOrdre> demandes = org.mockito.ArgumentCaptor
				.forClass(OrdresService.DemandeOrdre.class);
		verify(ordres, org.mockito.Mockito.atLeastOnce()).passer(demandes.capture());
		List<OrdresService.DemandeOrdre> passees = demandes.getAllValues();
		assertThat(passees).allSatisfy(d -> assertThat(d.supportDepart()).isEqualTo("QZ0000000298"));
		assertThat(passees.stream().map(OrdresService.DemandeOrdre::montant).reduce(BigDecimal.ZERO, BigDecimal::add))
				.isEqualByComparingTo("1000");
	}

}
