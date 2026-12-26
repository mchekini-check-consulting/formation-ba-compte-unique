package com.example.compteunique.simulateurper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fiscalite.Paliers;
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.recette.JournalRecette;

/**
 * CU-555 à CU-557 : hypothèses et limites du simulateur PER. Paramètre daté, comme celui du simulateur d'assurance vie :
 * on ajoute une version, on n'en modifie jamais (BA, 17/12/2026). Rendements des unités de compte et taux de conversion
 * en rente provisoires tant que la conformité ne les a pas validés.
 */
@Service
@Loggable
public class ParametresSimulateurPer {

	static final String PAGE = "/test/parametres";

	private static final BigDecimal CENT = new BigDecimal("100");
	private static final int AGE_MAX = 120;

	/** Une version : taux en %, montants en euros, âges en années ; tauxConversionParAge : « âge=taux;… ». */
	public record Valeurs(LocalDate debutValidite, BigDecimal rendementUcPrudentPct, BigDecimal rendementUcEquilibrePct,
			BigDecimal rendementUcDynamiquePct, BigDecimal rendementUcLibrePct, String tauxConversionParAge,
			int ageActuelMin, int ageActuelMax, int ageDepartMin, int ageDepartMax, int ageDepartDefaut,
			BigDecimal versementMax, BigDecimal rendementMaxPct, BigDecimal fraisMaxPct, BigDecimal fraisVersementMaxPct,
			boolean valideConformite) {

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

		/** Taux de conversion en rente (fraction de 1) à l'âge de départ, interpolé entre deux âges de la liste. */
		public double tauxConversion(int ageDepart) {
			return Paliers.lire(tauxConversionParAge).interpoler(ageDepart) / CENT.doubleValue();
		}

	}

	private final ParametreSimulateurPerRepository versions;
	private final DateMetier dateMetier;
	private final JournalRecette journal;

	public ParametresSimulateurPer(ParametreSimulateurPerRepository versions, DateMetier dateMetier,
			JournalRecette journal) {
		this.versions = versions;
		this.dateMetier = dateMetier;
		this.journal = journal;
	}

	/** Version en vigueur à la date métier ; avant la première version : la première. */
	@Transactional(readOnly = true)
	public Valeurs enVigueur() {
		LocalDate aujourdhui = dateMetier.aujourdhui();
		List<ParametreSimulateurPer> toutes = versions.findAllByOrderByDebutValiditeDesc();
		if (toutes.isEmpty()) {
			throw new IllegalStateException("Aucun paramètre du simulateur PER");
		}
		return toutes.stream().filter(v -> !v.getDebutValidite().isAfter(aujourdhui)).findFirst()
				.orElseGet(toutes::getLast).valeurs();
	}

	/** Toutes les versions, de la plus récente à la plus ancienne (/test/parametres). */
	@Transactional(readOnly = true)
	public List<Valeurs> versions() {
		return versions.findAllByOrderByDebutValiditeDesc().stream().map(ParametreSimulateurPer::valeurs).toList();
	}

	/** Outil de recette : nouvelle version datée ; refus 400 si une valeur manque ou sort des limites, 409 si la date existe. */
	@Transactional
	public Valeurs ajouter(Valeurs v) {
		if (!valide(v)) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, "Renseignez la date de début et toutes les valeurs : taux "
					+ "entre 0 et 100 %, rendements dans leur maximum, âges de 0 à 120 ans (minimum ≤ défaut ≤ maximum), "
					+ "versement maximum supérieur à 0 et taux de conversion écrits « âge=taux;âge=taux ».");
		}
		if (versions.existsByDebutValidite(v.debutValidite())) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, "Une version commence déjà le " + v.debutValidite()
					+ " : choisissez une autre date (une version n'est jamais modifiée).");
		}
		Valeurs ajoutee = versions
				.saveAndFlush(new ParametreSimulateurPer(v, dateMetier.maintenant().toOffsetDateTime())).valeurs();
		journal.enregistrer(PAGE, "Simulateur PER", "—", "version du " + v.debutValidite()
				+ (v.valideConformite() ? ", validée par la conformité" : ", provisoire"));
		return ajoutee;
	}

	private static boolean valide(Valeurs v) {
		if (v == null || v.debutValidite() == null || !pourcentage(v.rendementMaxPct())
				|| !pourcentage(v.fraisMaxPct()) || !pourcentage(v.fraisVersementMaxPct()) || Paliers.lire(v.tauxConversionParAge()) == null) {
			return false;
		}
		boolean rendements = Stream.of(v.rendementUcPrudentPct(), v.rendementUcEquilibrePct(),
				v.rendementUcDynamiquePct(), v.rendementUcLibrePct())
				.allMatch(r -> pourcentage(r) && r.compareTo(v.rendementMaxPct()) <= 0);
		boolean ages = v.ageActuelMin() >= 0 && v.ageActuelMin() <= v.ageActuelMax() && v.ageActuelMax() <= AGE_MAX
				&& v.ageDepartMin() >= 0 && v.ageDepartMin() <= v.ageDepartDefaut()
				&& v.ageDepartDefaut() <= v.ageDepartMax() && v.ageDepartMax() <= AGE_MAX;
		return rendements && ages && v.versementMax() != null && v.versementMax().signum() > 0;
	}

	private static boolean pourcentage(BigDecimal valeur) {
		return valeur != null && valeur.signum() >= 0 && valeur.compareTo(CENT) <= 0 && valeur.scale() <= 2;
	}

}
