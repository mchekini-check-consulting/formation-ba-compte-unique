package com.example.compteunique.gestion;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Month;
import java.time.MonthDay;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.arrondi.Arrondi;
import com.example.compteunique.catalogue.CatalogueService.SupportUc;
import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.gestion.FraisMandat.Nature;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.ordres.PositionsContrat;
import com.example.compteunique.recette.JournalRecette;
import com.example.compteunique.tarifs.TauxDuContrat;
import com.example.compteunique.tarifs.TypeFrais;

/**
 * CU-314 / CU-338 : frais de la gestion sous mandat. La cliente paie le taux tout compris de son contrat (CU-529)
 * sur l'encours ; il couvre les frais de mandat et ceux des supports. Si les supports coûtent plus, l'écart est à la
 * charge de l'établissement. Les frais sont calculés et enregistrés, jamais prélevés ici (décision PO du 26/11/2026) : le
 * prélèvement sera fait par PER-24 (CU-352) et AV-16 (CU-459), après TECH-10. Calcul annuel au 31/12 selon la date métier
 * ({@link TacheFraisMandat}), une seule fois par contrat et par année ; calcul « test » à la demande sur /test/frais-mandat.
 * Les positions ne sont jamais débitées ici.
 */
@Service
@Loggable
public class FraisDuMandat {

	private static final BigDecimal CENT = new BigDecimal("100");
	private static final MonthDay ECHEANCE = MonthDay.of(Month.DECEMBER, 31);

	private final ContratGestionRepository contrats;
	private final FraisMandatRepository frais;
	private final TauxDuContrat tauxContrats;
	private final PositionsContrat positions;
	private final CatalogueService catalogue;
	private final DateMetier dateMetier;
	private final ChangementGestionRepository changements;
	private final JournalRecette journal;

	public FraisDuMandat(ContratGestionRepository contrats, FraisMandatRepository frais, TauxDuContrat tauxContrats,
			PositionsContrat positions, CatalogueService catalogue, DateMetier dateMetier,
			ChangementGestionRepository changements, JournalRecette journal) {
		this.contrats = contrats;
		this.frais = frais;
		this.tauxContrats = tauxContrats;
		this.positions = positions;
		this.catalogue = catalogue;
		this.dateMetier = dateMetier;
		this.changements = changements;
		this.journal = journal;
	}

	/** Année dont les frais du mandat restent à calculer pour un contrat. */
	public record Echeance(String numeroContrat, int annee) {
	}

	/**
	 * Échéances du 31/12 atteintes ou dépassées par la date métier, non encore calculées : contrats sous mandat à la fin
	 * de ce 31/12 (historique des modes de gestion), avec un encours.
	 */
	@Transactional(readOnly = true)
	public List<Echeance> echeancesACalculer() {
		LocalDate jour = dateMetier.aujourdhui();
		int derniere = ECHEANCE.equals(MonthDay.from(jour)) ? jour.getYear()
				: jour.getYear() - 1;
		List<Echeance> echeances = new ArrayList<>();
		for (String numero : changements.contratsPassesEn(ModeGestion.MANDAT)) {
			List<ChangementGestion> historique = changements.findByNumeroContratOrderByIdDesc(numero);
			int premiere = annee(historique.getLast());
			for (int annee = premiere; annee <= derniere; annee++) {
				if (sousMandatFin(historique, annee) && !dejaCalcule(numero, annee)) {
					echeances.add(new Echeance(numero, annee));
				}
			}
		}
		return echeances;
	}

	/** Calcul annuel d'une échéance, une seule fois : déjà calculé ou sans encours, rien n'est enregistré. */
	@Transactional
	public Optional<FraisMandat> calculerAnnuel(Echeance echeance) {
		ContratGestion contrat = contrat(echeance.numeroContrat());
		if (dejaCalcule(contrat.getNumeroContrat(), echeance.annee())) {
			return Optional.empty();
		}
		FraisMandat calcule = calcul(contrat, echeance.annee(), Nature.ANNUEL);
		return calcule.getEncours().signum() == 0 ? Optional.empty() : Optional.of(frais.save(calcule));
	}

	/** Contrats actuellement sous mandat (page de test). */
	@Transactional(readOnly = true)
	public List<ContratGestion> contratsSousMandat() {
		return contrats.findByModeOrderByNumeroContrat(ModeGestion.MANDAT);
	}

	/** Page de test : « Calculer les frais de l'année » pour chaque contrat sous mandat (calculs « test » remplacés). */
	@Transactional
	public List<FraisMandat> calculerTest() {
		return contratsSousMandat().stream().map(c -> calculer(c.getNumeroContrat())).toList();
	}

	private boolean dejaCalcule(String numero, int annee) {
		return frais.existsByNumeroContratAndAnneeAndNature(numero, (short) annee, Nature.ANNUEL);
	}

	private static int annee(ChangementGestion changement) {
		return DateMetier.heureDeParis(changement.getChangeLe()).getYear();
	}

	/** Mode en vigueur à la fin de l'année : celui du dernier changement de cette année ou d'une année précédente. */
	private static boolean sousMandatFin(List<ChangementGestion> historique, int annee) {
		return historique.stream().filter(c -> annee(c) <= annee).findFirst()
				.map(c -> c.getMode() == ModeGestion.MANDAT).orElse(false);
	}

	private ContratGestion contrat(String numeroContrat) {
		return contrats.findByNumeroContrat(numeroContrat == null ? "" : numeroContrat.trim())
				.orElseThrow(ModeDeGestion.ContratIntrouvable::new);
	}

	/** Calcul « test » d'un contrat sous mandat pour l'année en cours : remplace le précédent, sans débiter les positions. */
	@Transactional
	public FraisMandat calculer(String numeroContrat) {
		ContratGestion contrat = contrat(numeroContrat);
		if (contrat.getMode() != ModeGestion.MANDAT) {
			throw new HorsMandat();
		}
		int annee = dateMetier.aujourdhui().getYear();
		String numero = contrat.getNumeroContrat();
		frais.deleteByNumeroContratAndAnneeAndNature(numero, (short) annee, Nature.TEST);
		FraisMandat calcule = frais.save(calcul(contrat, annee, Nature.TEST));
		journal.enregistrer("/test/frais-mandat", numero + ", frais " + annee + " (test)", null, "cliente "
				+ calcule.getFraisCliente() + " €, établissement " + calcule.getEcartEtablissement() + " €");
		return calcule;
	}

	private FraisMandat calcul(ContratGestion contrat, int annee, Nature nature) {
		// CU-529 : le taux signé, enregistré avec le contrat, jamais celui du produit.
		BigDecimal taux = tauxContrats.taux(contrat.getNumeroContrat(), TypeFrais.MANDAT)
				.orElseThrow(TauxDuContrat.TauxNonEnregistres::new);
		Map<String, BigDecimal> parSupport = positions.encoursParSupport(contrat.getNumeroContrat());
		BigDecimal encours = BigDecimal.ZERO;
		BigDecimal coutSupports = BigDecimal.ZERO;
		for (Map.Entry<String, BigDecimal> position : parSupport.entrySet()) {
			encours = encours.add(position.getValue());
			BigDecimal fraisSupport = catalogue.support(position.getKey()).map(SupportUc::fraisSupportPct)
					.orElse(BigDecimal.ZERO);
			coutSupports = coutSupports.add(position.getValue().multiply(fraisSupport));
		}
		BigDecimal fraisCliente = encours.multiply(taux).divide(CENT, 2, Arrondi.MODE);
		BigDecimal coutReel = coutSupports.divide(CENT, 2, Arrondi.MODE);
		BigDecimal ecart = coutReel.subtract(fraisCliente).max(BigDecimal.ZERO);
		return new FraisMandat(contrat.getNumeroContrat(), annee, nature, dateMetier.maintenant().toOffsetDateTime(),
				encours.setScale(2, Arrondi.MODE), taux, fraisCliente, coutReel, ecart);
	}

	/**
	 * Vidage des contrats de test (décision PO du 30/11/2026) : supprime les calculs « annuel » et « test » d'un contrat de
	 * test, sinon le calcul déjà fait empêcherait celui du 31/12. Jamais un contrat souscrit ; refusé en preprod et prod.
	 */
	@Transactional
	public int supprimerTest(String numeroContrat) {
		String numero = numeroContrat == null ? "" : numeroContrat.strip();
		if (!positions.contratsDeTest(List.of(numero)).contains(numero)) {
			throw new ModeDeGestion.DemandeInvalide("La suppression des frais est réservée aux contrats de test.");
		}
		List<FraisMandat> calculs = frais.findByNumeroContratOrderById(numero);
		for (FraisMandat f : calculs) {
			journal.enregistrer("/test/frais-mandat", numero + ", frais " + f.getAnnee() + " (" + f.getNature() + ")",
					"encours " + f.getEncours() + " €, cliente " + f.getFraisCliente() + " €, établissement "
							+ f.getEcartEtablissement() + " €", "supprimés");
		}
		frais.deleteAll(calculs);
		return calculs.size();
	}

	/** Les 50 derniers calculs (route de test). */
	@Transactional(readOnly = true)
	public List<FraisMandat> derniers() {
		return frais.findTop50ByOrderByIdDesc();
	}

	/** Contrat qui n'est pas sous mandat (409). */
	public static class HorsMandat extends RuntimeException {

		private static final long serialVersionUID = 1L;

		public HorsMandat() {
			super("Ce contrat n'est pas en gestion sous mandat : aucun frais de mandat à calculer.");
		}

	}

}
