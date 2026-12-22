package com.example.compteunique.rachat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fiscalite.FiscaliteAssuranceVie;
import com.example.compteunique.fiscalite.FiscaliteAssuranceVie.PrelevementsRachat;
import com.example.compteunique.fiscalite.FiscaliteAssuranceVie.RachatPartiel;
import com.example.compteunique.fiscalite.FiscaliteAssuranceVie.Valeurs;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeDeGestion.LigneContrat;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.rachat.AnneeFiscale.Cle;
import com.example.compteunique.registre.Registre;
import com.example.compteunique.registre.Registre.SituationContrat;

/**
 * AV-11 (CU-340) : fiscalité d'un rachat à une date d'exécution, la même pour l'estimation du récapitulatif et pour le
 * montant réel : ancienneté, situation matrimoniale, primes de tous les contrats, année civile et taux à cette date.
 */
@Service
@Loggable
public class EstimationRachat {

	private static final Set<String> COUPLE = Set.of("MARIE", "PACSE");

	/** Prélèvements, et option appliquée (vide à partir de 8 ans). */
	record Resultat(PrelevementsRachat prelevements, OptionFiscale option) {
	}

	private final FiscaliteAssuranceVie fiscalite;
	private final ModeDeGestion gestion;
	private final Registre registre;
	private final ProfilClientService profils;
	private final AnneeFiscaleRepository annees;
	private final DemandeRachatRepository demandes;
	private final PaiementRepository paiements;

	public EstimationRachat(FiscaliteAssuranceVie fiscalite, ModeDeGestion gestion, Registre registre,
			ProfilClientService profils, AnneeFiscaleRepository annees, DemandeRachatRepository demandes,
			PaiementRepository paiements) {
		this.fiscalite = fiscalite;
		this.gestion = gestion;
		this.registre = registre;
		this.profils = profils;
		this.annees = annees;
		this.demandes = demandes;
		this.paiements = paiements;
	}

	/** Contrat de moins de 8 ans à cette date : l'option fiscale est à choisir. */
	@Transactional(readOnly = true)
	public boolean optionPossible(UUID cliente, String contrat, LocalDate execution) {
		return anciennete(cliente, contrat, execution) < fiscalite.enVigueurLe(execution).ancienneteAns();
	}

	/** Option déjà fixée pour l'année civile de cette date. */
	@Transactional(readOnly = true)
	public Optional<OptionFiscale> optionFixee(UUID cliente, LocalDate execution) {
		return annees.findById(new Cle(cliente, execution.getYear())).map(AnneeFiscale::getOptionFiscale);
	}

	/**
	 * Récapitulatif : l'abattement estimé des autres rachats signés, pas encore calculés, est déjà déduit (PO 22/12/2026).
	 *
	 * @param rachat ce rachat, exclu des rachats en cours
	 */
	@Transactional(readOnly = true)
	Resultat estimer(UUID cliente, String contrat, UUID rachat, BigDecimal montant, SituationContrat situation,
			OptionFiscale choix, LocalDate execution) {
		BigDecimal utilise = annees.findById(new Cle(cliente, execution.getYear()))
				.map(AnneeFiscale::getAbattementUtilise).orElse(BigDecimal.ZERO);
		return calculer(cliente, contrat, montant, situation, choix, execution,
				utilise.add(reserve(cliente, rachat, execution.getYear())));
	}

	/** Montant réel : seul compte l'abattement déjà utilisé, lu sous le verrou de l'année par l'appelant. */
	@Transactional(readOnly = true)
	Resultat reel(DemandeRachat demande, BigDecimal montant, SituationContrat situation, AnneeFiscale annee,
			LocalDate execution) {
		OptionFiscale option = annee.getOptionFiscale() != null ? annee.getOptionFiscale() : demande.getOptionFiscale();
		return calculer(demande.getCustomerId(), demande.getNumeroContrat(), montant, situation, option, execution,
				annee.getAbattementUtilise());
	}

	@SuppressWarnings("java:S107") // ce que la fiscalité d'un rachat exige
	private Resultat calculer(UUID cliente, String contrat, BigDecimal montant, SituationContrat situation,
			OptionFiscale choix, LocalDate execution, BigDecimal abattementUtilise) {
		Valeurs valeurs = fiscalite.enVigueurLe(execution);
		int anciennete = anciennete(cliente, contrat, execution);
		OptionFiscale option = anciennete >= valeurs.ancienneteAns() ? null
				: Optional.ofNullable(choix).orElse(OptionFiscale.PFU);
		BigDecimal primes = contrats(cliente).stream().map(LigneContrat::numeroContrat).filter(c -> !c.equals(contrat))
				.map(registre::primesNettes).reduce(situation.primesNettes(), BigDecimal::add);
		boolean couple = profils.derniereVersion(cliente).map(p -> p.getReponses().statutMatrimonial())
				.filter(COUPLE::contains).isPresent();
		return new Resultat(valeurs.rachatPartiel(new RachatPartiel(montant, situation.valeur(),
				situation.primesNettes(), primes, anciennete, couple, abattementUtilise, option == OptionFiscale.BAREME)),
				option);
	}

	private BigDecimal reserve(UUID cliente, UUID rachat, int annee) {
		return demandes.signes(cliente).stream()
				.filter(d -> d.getTraiteLe() == null && !d.getId().equals(rachat)
						&& d.getDateExecutionPrevue().getYear() == annee)
				.map(d -> d.estimation().abattementUtilise().subtract(paiements.findByRachatIdOrderByJourExecution(d.getId())
						.stream().map(Paiement::getAbattement).reduce(BigDecimal.ZERO, BigDecimal::add))
						.max(BigDecimal.ZERO))
				.reduce(BigDecimal.ZERO, BigDecimal::add);
	}

	private int anciennete(UUID cliente, String contrat, LocalDate execution) {
		LocalDate ouverture = contrats(cliente).stream().filter(c -> c.numeroContrat().equals(contrat)).findFirst()
				.map(c -> DateMetier.heureDeParis(c.ouvertLe()).toLocalDate()).orElseThrow();
		return FiscaliteAssuranceVie.anciennete(ouverture, execution);
	}

	private List<LigneContrat> contrats(UUID cliente) {
		return gestion.contratsDe(cliente).stream().filter(c -> c.produit() == Produit.AV).toList();
	}

}
