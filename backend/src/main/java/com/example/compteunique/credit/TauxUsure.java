package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.recette.JournalRecette;

/**
 * CU-374 : taux d'usure du crédit à la consommation (epic CU-353). Le contrôle du TAEG de l'offre de prêt (CU-368)
 * appellera {@link #enVigueur()} : jamais de taux écrit ailleurs.
 * <p>
 * En production (app.test.taux-usure-modifiable = false, helm.yaml), c'est toujours le taux officiel et rien ne peut
 * le changer. En test, la testeuse fixe un taux de test depuis /test/parametres ; chaque changement est noté dans le
 * journal de recette (/test/journal).
 * <p>
 * Taux officiel : valeur provisoire unique (BA, 14/12/2026), en attendant les taux publiés par la Banque de France
 * chaque trimestre par tranche de montant.
 */
@Service
@Loggable
public class TauxUsure {

	static final String PAGE = "/test/parametres";
	static final String OBJET = "Taux d'usure";
	static final BigDecimal MAXIMUM = new BigDecimal("100");

	private final ReglageTauxUsureRepository reglages;
	private final JournalRecette journal;
	private final DateMetier dateMetier;
	private final BigDecimal officiel;
	private final boolean modifiable;

	public TauxUsure(ReglageTauxUsureRepository reglages, JournalRecette journal, DateMetier dateMetier,
			@Value("${app.credit.taux-usure-officiel}") BigDecimal officiel,
			@Value("${app.test.taux-usure-modifiable:false}") boolean modifiable) {
		this.reglages = reglages;
		this.journal = journal;
		this.dateMetier = dateMetier;
		this.officiel = officiel.setScale(2, RoundingMode.UNNECESSARY);
		this.modifiable = modifiable;
	}

	/** État affiché à la page de test : taux en vigueur, taux officiel, taux de test ou non, modifiable ou non. */
	public record Etat(BigDecimal tauxPct, BigDecimal tauxOfficielPct, boolean tauxDeTest, boolean modifiable) {
	}

	/** Taux d'usure à appliquer (en %, par exemple 8.00) : le taux de test s'il y en a un en test, sinon l'officiel. */
	@Transactional(readOnly = true)
	public BigDecimal enVigueur() {
		return tauxDeTest().orElse(officiel);
	}

	@Transactional(readOnly = true)
	public Etat etat() {
		var test = tauxDeTest();
		return new Etat(test.orElse(officiel), officiel, test.isPresent(), modifiable);
	}

	/** CU-374 : la testeuse fixe un taux de test ; refusé en preprod et prod. */
	@Transactional
	public Etat fixer(BigDecimal tauxPct) {
		verifierModifiable();
		BigDecimal nouveau = valide(tauxPct);
		Optional<BigDecimal> avant = tauxDeTest();
		ReglageTauxUsure reglage = reglages.findById(ReglageTauxUsure.ID_UNIQUE).orElseGet(ReglageTauxUsure::new);
		reglage.fixer(nouveau, maintenant());
		reglages.save(reglage);
		journal.enregistrer(PAGE, OBJET, avant.map(TauxUsure::libelle).orElseGet(this::libelleOfficiel), libelle(nouveau));
		return new Etat(nouveau, officiel, true, modifiable);
	}

	/** Revient au taux officiel ; refusé en preprod et prod (où l'on y est toujours). */
	@Transactional
	public Etat revenirAuTauxOfficiel() {
		verifierModifiable();
		var test = tauxDeTest();
		if (test.isPresent()) {
			reglages.deleteById(ReglageTauxUsure.ID_UNIQUE);
			journal.enregistrer(PAGE, OBJET, libelle(test.get()), libelleOfficiel());
		}
		return new Etat(officiel, officiel, false, modifiable);
	}

	/** En production, jamais de taux de test, même si une ligne de réglage traînait en base. */
	private Optional<BigDecimal> tauxDeTest() {
		if (!modifiable) {
			return Optional.empty();
		}
		return reglages.findById(ReglageTauxUsure.ID_UNIQUE).map(ReglageTauxUsure::getTauxPct);
	}

	static String libelle(BigDecimal taux) {
		return taux.toPlainString().replace('.', ',') + " %";
	}

	private String libelleOfficiel() {
		return libelle(officiel) + " (officiel)";
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

	private void verifierModifiable() {
		if (!modifiable) {
			throw new TauxUsureNonModifiable();
		}
	}

	private static BigDecimal valide(BigDecimal taux) {
		if (taux == null || taux.signum() <= 0 || taux.compareTo(MAXIMUM) > 0
				|| taux.stripTrailingZeros().scale() > 2) {
			throw new TauxInvalide();
		}
		return taux.setScale(2, RoundingMode.UNNECESSARY);
	}

	/** Changement demandé dans un environnement où le taux d'usure est fixe (preprod, prod). */
	public static class TauxUsureNonModifiable extends RuntimeException {

		private static final long serialVersionUID = 1L;

		TauxUsureNonModifiable() {
			super("Le taux d'usure ne peut pas être modifié dans cet environnement.");
		}

	}

	/** Taux absent, nul, négatif, au-delà de 100 % ou à plus de deux décimales. */
	public static class TauxInvalide extends RuntimeException {

		private static final long serialVersionUID = 1L;

		TauxInvalide() {
			super("Saisissez un taux entre 0,01 et 100 %, à deux décimales au plus, par exemple 21,5.");
		}

	}

}
