package com.example.compteunique.rachat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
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
import java.util.stream.Stream;

import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.beneficiaire.CodesSms;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.compte.Mouvement;
import com.example.compteunique.compte.MouvementRepository;
import com.example.compteunique.conformite.Controle.Statut;
import com.example.compteunique.conformite.ControleConformite;
import com.example.compteunique.conformite.ControleConformite.Verdict;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.execution.OrdresExecutes;
import com.example.compteunique.fiscalite.FiscaliteAssuranceVie;
import com.example.compteunique.fiscalite.FiscaliteAssuranceVie.Valeurs;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeDeGestion.ContratVersement;
import com.example.compteunique.gestion.ModeDeGestion.LigneContrat;
import com.example.compteunique.gestion.ModeGestion;
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.ordres.OrdresEnMemoire;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilKyc;
import com.example.compteunique.profil.Reponses;
import com.example.compteunique.rachat.Rachats.Demande;
import com.example.compteunique.rachat.Rachats.Vue;

/**
 * AV-11 (CU-340) : tout le module Rachat avec les vrais modules Ordres et Registre en mémoire (OrdresEnMemoire) ;
 * cliente, contrat, profil, conformité, SMS et compte courant simulés.
 */
public final class RachatsEnMemoire {

	public static final UUID CLIENTE = UUID.fromString("00000000-0000-0000-0000-000000000001");
	public static final String JETON = "jeton";
	public static final String CODE = "123456";
	public static final String CONTRAT = "AV-TEST-RACHAT";
	public static final String UC = "QZ0000000017";
	public static final String UC2 = "QZ0000000025";
	public static final String FE = FondsEuros.CODE;

	public final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
	public final CompteService comptes = mock(CompteService.class);
	public final CompteRepository depotComptes = mock(CompteRepository.class);
	public final MouvementRepository depotMouvements = mock(MouvementRepository.class);
	public final ModeDeGestion gestion = mock(ModeDeGestion.class);
	public final ProfilClientService profils = mock(ProfilClientService.class);
	public final ControleConformite conformite = mock(ControleConformite.class);
	public final AlertesEquipe alertes = mock(AlertesEquipe.class);
	public final CodesSms codes = mock(CodesSms.class);
	public final Compte compte = mock(Compte.class);

	public final Map<UUID, DemandeRachat> demandes = new HashMap<>();
	public final List<Paiement> paiements = new ArrayList<>();
	public final Map<AnneeFiscale.Cle, AnneeFiscale> annees = new HashMap<>();
	public final List<Mouvement> mouvements = new ArrayList<>();
	public final List<SignatureRachat> signatures = new ArrayList<>();

	public final Rachats service;
	public final RachatsControles controles;
	public final CalculPaiements calcul;
	public final VirementsRachats virements;
	public final SuiviRachats suivi;

	private final OrdresEnMemoire ordres;
	private final List<LigneContrat> contrats = new ArrayList<>();
	private final Map<UUID, Integer> ordreDeSignature = new HashMap<>();

	public RachatsEnMemoire(OrdresEnMemoire ordres, OrdresExecutes executions) {
		this.ordres = ordres;
		DemandeRachatRepository depotDemandes = depotDemandes();
		PaiementRepository depotPaiements = depotPaiements();
		AnneeFiscaleRepository depotAnnees = depotAnnees();
		SignatureRachatRepository depotSignatures = mock(SignatureRachatRepository.class);
		when(depotSignatures.save(any())).thenAnswer(appel -> {
			signatures.add(appel.getArgument(0));
			return appel.getArgument(0);
		});
		FiscaliteAssuranceVie fiscalite = mock(FiscaliteAssuranceVie.class);
		when(fiscalite.enVigueurLe(any())).thenReturn(new Valeurs(LocalDate.of(2018, 1, 1), new BigDecimal("12.8"),
				new BigDecimal("7.5"), new BigDecimal("4600"), new BigDecimal("9200"), new BigDecimal("150000"),
				new BigDecimal("17.2"), 8));
		EstimationRachat estimation = new EstimationRachat(fiscalite, gestion, ordres.registre, profils, depotAnnees,
				depotDemandes, depotPaiements);
		service = new Rachats(fonctionnalites, comptes, gestion, ordres.service, ordres.positions, ordres.catalogue,
				ordres.registre, estimation, depotDemandes, depotSignatures, depotAnnees, codes, ordres.dateMetier);
		controles = new RachatsControles(service, conformite);
		calcul = new CalculPaiements(depotDemandes, depotPaiements, depotAnnees, estimation, ordres.service, executions,
				ordres.registre, alertes, ordres.boite.evenements(), ordres.boite.configuration(), ordres.dateMetier);
		virements = new VirementsRachats(depotPaiements, new CreditRachats(depotPaiements, depotDemandes, depotComptes,
				depotMouvements, alertes, ordres.dateMetier), conformite, alertes);
		suivi = new SuiviRachats(depotDemandes, depotPaiements, ordres.service, ordres.catalogue);

		when(fonctionnalites.etats()).thenReturn(Map.of(Rachats.INTERRUPTEUR, true));
		when(compte.getId()).thenReturn(5L);
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(compte.getIbanMasque()).thenReturn("FR76 •••• 789");
		when(compte.isActif()).thenReturn(true);
		when(comptes.compteCourant(JETON)).thenReturn(compte);
		when(depotComptes.verrouiller(5L)).thenReturn(Optional.of(compte));
		when(depotMouvements.save(any())).thenAnswer(appel -> {
			mouvements.add(appel.getArgument(0));
			return appel.getArgument(0);
		});
		when(codes.envoyer(any(), any())).thenAnswer(appel -> CodesSms.hacher(CODE));
		when(gestion.contratsDe(CLIENTE)).thenReturn(contrats);
		conformite(Statut.VALIDE, null);
	}

	private DemandeRachatRepository depotDemandes() {
		DemandeRachatRepository depot = mock(DemandeRachatRepository.class);
		when(depot.verrouiller(any())).thenAnswer(appel -> Optional.ofNullable(demandes.get(appel.getArgument(0))));
		when(depot.findById(any())).thenAnswer(appel -> Optional.ofNullable(demandes.get(appel.getArgument(0))));
		when(depot.saveAndFlush(any())).thenAnswer(appel -> {
			DemandeRachat d = appel.getArgument(0);
			demandes.put(d.getId(), d);
			return d;
		});
		when(depot.blocageEnCours(any(), any())).thenAnswer(appel -> demandes.values().stream()
				.map(DemandeRachat::getBloqueJusquAu)
				.filter(b -> b != null && b.isAfter(appel.getArgument(1))).max(Comparator.naturalOrder()));
		when(depot.aAbandonner(any(), any())).thenAnswer(appel -> demandes.values().stream()
				.filter(d -> d.getStatut() == DemandeRachat.Statut.A_SIGNER
						&& (d.getCodeEnvoyeLe() != null ? d.getCodeEnvoyeLe().isBefore(appel.getArgument(0))
								: d.getCreeLe().isBefore(appel.getArgument(1))))
				.toList());
		when(depot.aPayer()).thenAnswer(appel -> signes().filter(d -> d.getTraiteLe() == null).toList());
		when(depot.signes(any())).thenAnswer(appel -> signes().toList());
		when(depot.signesDuContrat(anyString())).thenAnswer(
				appel -> signes().filter(d -> d.getNumeroContrat().equals(appel.getArgument(0))).toList());
		return depot;
	}

	/** Dans l'ordre des signatures (l'heure métier simulée peut être la même). */
	private Stream<DemandeRachat> signes() {
		return demandes.values().stream().filter(DemandeRachat::estSigne)
				.sorted(Comparator.comparing(d -> ordreDeSignature.get(d.getId())));
	}

	private PaiementRepository depotPaiements() {
		PaiementRepository depot = mock(PaiementRepository.class);
		when(depot.saveAndFlush(any())).thenAnswer(appel -> {
			Paiement p = appel.getArgument(0);
			paiements.add(p);
			ReflectionTestUtils.setField(p, "id", (long) paiements.size());
			return p;
		});
		when(depot.findByRachatIdOrderByJourExecution(any())).thenAnswer(appel -> paiements.stream()
				.filter(p -> p.getRachatId().equals(appel.getArgument(0)))
				.sorted(Comparator.comparing(Paiement::getJourExecution)).toList());
		when(depot.aVerser()).thenAnswer(appel -> paiements.stream()
				.filter(p -> p.getStatut() == Paiement.Statut.A_VERSER).map(Paiement::getId).toList());
		when(depot.findById(anyLong())).thenAnswer(appel -> Optional.of(paiement(appel.getArgument(0))));
		when(depot.verrouiller(anyLong())).thenAnswer(appel -> Optional.of(paiement(appel.getArgument(0))));
		when(depot.reprendre(any())).thenAnswer(appel -> {
			List<Paiement> repris = paiements.stream().filter(p -> p.getStatut() == Paiement.Statut.A_REPRENDRE
					&& p.getJourExecution().isBefore(appel.getArgument(0))).toList();
			repris.forEach(p -> p.suspendre(Paiement.Statut.A_VERSER));
			return repris.size();
		});
		return depot;
	}

	private Paiement paiement(Long id) {
		return paiements.get(id.intValue() - 1);
	}

	private AnneeFiscaleRepository depotAnnees() {
		AnneeFiscaleRepository depot = mock(AnneeFiscaleRepository.class);
		doAnswer(appel -> {
			AnneeFiscale.Cle cle = new AnneeFiscale.Cle(appel.getArgument(0), appel.getArgument(1));
			annees.computeIfAbsent(cle, AnneeFiscale::new);
			return null;
		}).when(depot).creerSiAbsente(any(), anyInt());
		when(depot.verrouiller(any())).thenAnswer(appel -> Optional.ofNullable(annees.get(appel.getArgument(0))));
		when(depot.findById(any())).thenAnswer(appel -> Optional.ofNullable(annees.get(appel.getArgument(0))));
		when(depot.findByOptionRachatId(any())).thenAnswer(appel -> annees.values().stream()
				.filter(a -> appel.getArgument(0).equals(a.getOptionRachatId())).toList());
		return depot;
	}

	/** Contrat de la cliente ; ouverture : ancienneté fiscale. */
	public void contrat(String numero, Produit produit, ModeGestion mode, LocalDate ouverture) {
		doReturn(new ContratVersement(numero, CLIENTE, produit, mode, null)).when(gestion).contratDe(CLIENTE, numero);
		doReturn(Optional.of(CLIENTE)).when(gestion).titulaire(numero);
		contrats.removeIf(c -> c.numeroContrat().equals(numero));
		contrats.add(new LigneContrat(produit, numero, ouverture.atTime(10, 0).atZone(DateMetier.PARIS).toOffsetDateTime(),
				mode, ProfilGestion.EQUILIBRE));
	}

	public void conformite(Statut statut, String message) {
		when(conformite.controlerRachat(any(), any())).thenReturn(new Verdict(statut, message));
	}

	/** Dernière version du profil, même à revalider : seul le statut matrimonial sert au rachat. */
	public void statutMatrimonial(String statut) {
		ProfilKyc profil = mock(ProfilKyc.class);
		Reponses reponses = mock(Reponses.class);
		when(reponses.statutMatrimonial()).thenReturn(statut);
		when(profil.getReponses()).thenReturn(reponses);
		when(profils.derniereVersion(CLIENTE)).thenReturn(Optional.of(profil));
	}

	public static Demande demande(String montant, String support, OptionFiscale option) {
		return new Demande(UUID.randomUUID(), CONTRAT, new BigDecimal(montant), support, option);
	}

	public Vue saisir(Demande demande) {
		return service.saisir(JETON, demande);
	}

	/** Saisie, code et signature. */
	public Vue racheter(Demande demande) {
		saisir(demande);
		controles.envoyerCode(JETON, demande.id());
		return signer(demande.id());
	}

	public Vue signer(UUID id) {
		Vue vue = service.signer(JETON, id, CODE);
		ordreDeSignature.putIfAbsent(id, ordreDeSignature.size());
		return vue;
	}

	/** Total crédité sur le compte courant, en centimes. */
	public long credite() {
		return mouvements.stream().mapToLong(Mouvement::getMontantCentimes).sum();
	}

	/** Ordres du contrat, dans l'ordre de la demande. */
	public long nombreOrdres() {
		return ordres.service.derniers().stream().filter(o -> o.getNumeroContrat().equals(CONTRAT)).count();
	}

}
