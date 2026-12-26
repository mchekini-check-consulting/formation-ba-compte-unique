package com.example.compteunique.simulateurav;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.recette.JournalRecette;

/**
 * CU-548 (AV-18) : hypothèses et limites du simulateur d'assurance vie. Paramètre daté : la version en vigueur est la
 * plus récente dont la date de début est passée (date métier) ; on ajoute une version, on n'en modifie jamais (BA,
 * 17/12/2026). Rendements des unités de compte provisoires tant que la conformité ne les a pas validés.
 */
@Service
@Loggable
public class ParametresSimulateurAv {

	static final String PAGE = "/test/parametres";

	private static final BigDecimal CENT = new BigDecimal("100");
	private static final int DUREE_MAX = 99;

	/** Une version : taux en %, montants en euros, durées en années. */
	public record Valeurs(LocalDate debutValidite, BigDecimal rendementUcPrudentPct, BigDecimal rendementUcEquilibrePct,
			BigDecimal rendementUcDynamiquePct, BigDecimal rendementUcLibrePct, BigDecimal fraisFondsEurosDefautPct,
			BigDecimal versementInitialMin, BigDecimal versementMax, int dureeMinAns, int dureeMaxAns,
			BigDecimal rendementMaxPct, BigDecimal fraisMaxPct, BigDecimal fraisVersementMaxPct,
			boolean valideConformite) {

		/** Rendement des unités de compte d'un profil de gestion pilotée ; null : gestion libre. */
		public BigDecimal rendementUcPct(ProfilGestion profil) {
			if (profil == null) {
				return rendementUcLibrePct;
			}
			return switch (profil) {
			case PRUDENT -> rendementUcPrudentPct;
			case EQUILIBRE -> rendementUcEquilibrePct;
			case DYNAMIQUE -> rendementUcDynamiquePct;
			};
		}

	}

	private final ParametreSimulateurAvRepository versions;
	private final DateMetier dateMetier;
	private final JournalRecette journal;

	public ParametresSimulateurAv(ParametreSimulateurAvRepository versions, DateMetier dateMetier,
			JournalRecette journal) {
		this.versions = versions;
		this.dateMetier = dateMetier;
		this.journal = journal;
	}

	/** Version en vigueur à la date métier ; avant la première version : la première. */
	@Transactional(readOnly = true)
	public Valeurs enVigueur() {
		LocalDate aujourdhui = dateMetier.aujourdhui();
		List<ParametreSimulateurAv> toutes = versions.findAllByOrderByDebutValiditeDesc();
		if (toutes.isEmpty()) {
			throw new IllegalStateException("Aucun paramètre du simulateur d'assurance vie");
		}
		return toutes.stream().filter(v -> !v.getDebutValidite().isAfter(aujourdhui)).findFirst()
				.orElseGet(toutes::getLast).valeurs();
	}

	/** Toutes les versions, de la plus récente à la plus ancienne (/test/parametres). */
	@Transactional(readOnly = true)
	public List<Valeurs> versions() {
		return versions.findAllByOrderByDebutValiditeDesc().stream().map(ParametreSimulateurAv::valeurs).toList();
	}

	/** Outil de recette : nouvelle version datée ; refus 400 si une valeur manque ou sort des limites, 409 si la date existe. */
	@Transactional
	public Valeurs ajouter(Valeurs v) {
		if (!valide(v)) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, "Renseignez la date de début et toutes les valeurs : taux "
					+ "entre 0 et 100 %, rendements et frais par défaut dans leurs maximums, versement minimum supérieur à "
					+ "0 et inférieur au maximum, durées de 1 à 99 ans (minimum inférieur ou égal au maximum).");
		}
		if (versions.existsByDebutValidite(v.debutValidite())) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, "Une version commence déjà le " + v.debutValidite()
					+ " : choisissez une autre date (une version n'est jamais modifiée).");
		}
		Valeurs ajoutee = versions
				.saveAndFlush(new ParametreSimulateurAv(v, dateMetier.maintenant().toOffsetDateTime())).valeurs();
		journal.enregistrer(PAGE, "Simulateur d'assurance vie", "—", "version du " + v.debutValidite()
				+ (v.valideConformite() ? ", validée par la conformité" : ", provisoire"));
		return ajoutee;
	}

	private static boolean valide(Valeurs v) {
		if (v == null || v.debutValidite() == null || !pourcentage(v.rendementMaxPct())
				|| !pourcentage(v.fraisMaxPct()) || !pourcentage(v.fraisVersementMaxPct())) {
			return false;
		}
		boolean rendements = Stream.of(v.rendementUcPrudentPct(), v.rendementUcEquilibrePct(),
				v.rendementUcDynamiquePct(), v.rendementUcLibrePct())
				.allMatch(r -> pourcentage(r) && r.compareTo(v.rendementMaxPct()) <= 0);
		boolean frais = pourcentage(v.fraisFondsEurosDefautPct())
				&& v.fraisFondsEurosDefautPct().compareTo(v.fraisMaxPct()) <= 0;
		boolean versements = v.versementInitialMin() != null && v.versementMax() != null
				&& v.versementInitialMin().signum() > 0 && v.versementInitialMin().compareTo(v.versementMax()) < 0;
		boolean durees = v.dureeMinAns() >= 1 && v.dureeMinAns() <= v.dureeMaxAns() && v.dureeMaxAns() <= DUREE_MAX;
		return rendements && frais && versements && durees;
	}

	private static boolean pourcentage(BigDecimal valeur) {
		return valeur != null && valeur.signum() >= 0 && valeur.compareTo(CENT) <= 0 && valeur.scale() <= 2;
	}

}
