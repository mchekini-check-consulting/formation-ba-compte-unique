package com.example.compteunique.arbitrage;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.example.compteunique.arbitrage.Arbitrages.Demande;
import com.example.compteunique.arbitrage.Arbitrages.Vue;
import com.example.compteunique.catalogue.Adequation;
import com.example.compteunique.catalogue.Adequation.SupportInadapte;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.catalogue.SupportsEligibles;
import com.example.compteunique.catalogue.SupportsEligibles.SupportEligible;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.conformite.Controle.Statut;
import com.example.compteunique.conformite.ControleConformite;
import com.example.compteunique.conformite.ControleConformite.Verdict;
import com.example.compteunique.execution.OrdresExecutes;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeDeGestion.ContratIntrouvable;
import com.example.compteunique.gestion.ModeDeGestion.ContratVersement;
import com.example.compteunique.gestion.ModeGestion;
import com.example.compteunique.gestion.RepartitionGestionLibre;
import com.example.compteunique.ordres.OrdresEnMemoire;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilKyc;

/**
 * AV-08 / PER-12 : le service d'arbitrage avec le vrai module Ordres en mémoire (OrdresEnMemoire), la vraie adéquation
 * et une table des demandes en mémoire ; cliente, contrat, profil, PPE et catalogue éligible simulés.
 */
public final class ArbitragesEnMemoire {

	public static final UUID CLIENTE = UUID.fromString("00000000-0000-0000-0000-000000000001");
	public static final String JETON = "jeton";
	public static final String UC = "QZ0000000017";
	public static final String UC2 = "QZ0000000025";
	public static final String FE = FondsEuros.CODE;

	public final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
	public final CompteService comptes = mock(CompteService.class);
	public final ModeDeGestion gestion = mock(ModeDeGestion.class);
	public final SupportsEligibles eligibles = mock(SupportsEligibles.class);
	public final Adequation adequation = mock(Adequation.class);
	public final ProfilClientService profils = mock(ProfilClientService.class);
	public final ControleConformite conformite = mock(ControleConformite.class);
	public final RepartitionGestionLibre libre = mock(RepartitionGestionLibre.class);
	public final DemandeArbitrageRepository demandes = mock(DemandeArbitrageRepository.class);
	public final Map<UUID, DemandeArbitrage> base = new HashMap<>();
	public final Arbitrages service;

	private final ProfilKyc profil = mock(ProfilKyc.class);

	public ArbitragesEnMemoire(OrdresEnMemoire ordres, OrdresExecutes executions) {
		service = new Arbitrages(fonctionnalites, comptes, gestion, ordres.service, ordres.positions, ordres.catalogue,
				eligibles, adequation, profils, conformite, libre, demandes, executions, ordres.dateMetier);
		when(fonctionnalites.etats()).thenReturn(Map.of(Arbitrages.INTERRUPTEUR, true));
		// Comme Adequation.controler : refus d'un support absent des supports éligibles au profil.
		doAnswer(appel -> {
			Produit produit = appel.getArgument(1);
			String isin = appel.getArgument(3);
			if (eligibles.lister(produit, appel.getArgument(2)).stream().noneMatch(s -> s.codeIsin().equals(isin))) {
				throw new SupportInadapte();
			}
			return null;
		}).when(adequation).controler(any(), any(), any(), any(), any());
		Compte compte = mock(Compte.class);
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(comptes.compteCourant(JETON)).thenReturn(compte);
		doThrow(new ContratIntrouvable()).when(gestion).contratDe(any(), any());
		when(profil.getProfilInvestisseur()).thenReturn("EQUILIBRE");
		when(profils.profilValide(CLIENTE)).thenReturn(Optional.of(profil));
		ppe(Statut.VALIDE, null);
		when(eligibles.lister(any(), eq("EQUILIBRE"))).thenReturn(List.of(eligible(UC), eligible(UC2)));
		when(libre.minimum()).thenReturn(new BigDecimal("50.00"));
		when(demandes.findById(any())).thenAnswer(appel -> Optional.ofNullable(base.get(appel.getArgument(0))));
		when(demandes.save(any())).thenAnswer(appel -> {
			DemandeArbitrage fiche = appel.getArgument(0);
			base.put(fiche.getOrdreId(), fiche);
			return fiche;
		});
		when(demandes.findByNumeroContratOrderByDemandeLeDesc(anyString())).thenAnswer(appel -> {
			List<DemandeArbitrage> duContrat = new ArrayList<>(
					base.values().stream().filter(d -> d.getNumeroContrat().equals(appel.getArgument(0))).toList());
			duContrat.sort(Comparator.comparing(DemandeArbitrage::getDemandeLe).reversed());
			return duContrat;
		});
	}

	/** Contrat de la cliente, avec ce produit et ce mode de gestion. */
	public void contrat(String numero, Produit produit, ModeGestion mode) {
		doReturn(new ContratVersement(numero, CLIENTE, produit, mode, null)).when(gestion).contratDe(CLIENTE, numero);
		doReturn(Optional.of(CLIENTE)).when(gestion).titulaire(numero);
	}

	/** Résultat du contrôle PPE de la cliente (CU-348). */
	public void ppe(Statut statut, String message) {
		when(conformite.controlerProposition(any(), any())).thenReturn(new Verdict(statut, message));
	}

	public void sansProfilValide() {
		when(profils.profilValide(CLIENTE)).thenReturn(Optional.empty());
	}

	public static Demande demande(String contrat, String depart, String arrivee, String montant) {
		return new Demande(UUID.randomUUID(), contrat, depart, arrivee, new BigDecimal(montant), false);
	}

	public static Demande tout(String contrat, String depart, String arrivee) {
		return new Demande(UUID.randomUUID(), contrat, depart, arrivee, null, true);
	}

	public Vue demander(Demande demande) {
		return service.demander(JETON, demande);
	}

	private static SupportEligible eligible(String isin) {
		return new SupportEligible(isin, "Support " + isin, "Actions monde", 4, new BigDecimal("0.80"),
				new BigDecimal("25.00"), LocalDate.of(2026, 11, 30), false, null, "quotidienne");
	}

}
