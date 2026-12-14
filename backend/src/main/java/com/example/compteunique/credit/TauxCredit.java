package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.recette.JournalRecette;

/**
 * CU-355 : taux du crédit à la consommation (taux nominal et assurance emprunteur, par an). Taux du produit : VALEURS
 * PROVISOIRES (BA, 14/12/2026), 5,50 % et 0,30 %. En test (même réglage que le taux d'usure,
 * app.test.taux-usure-modifiable), la testeuse fixe d'autres taux depuis /test/parametres (journal de recette) ; en
 * preprod et prod, toujours les taux du produit.
 */
@Service
@Loggable
public class TauxCredit {

	static final String OBJET = "Taux du crédit (nominal / assurance)";
	private static final BigDecimal MAXIMUM = new BigDecimal("100");

	private final ReglageTauxCreditRepository reglages;
	private final JournalRecette journal;
	private final DateMetier dateMetier;
	private final Taux produit;
	private final boolean modifiable;

	public TauxCredit(ReglageTauxCreditRepository reglages, JournalRecette journal, DateMetier dateMetier,
			@Value("${app.credit.taux-nominal}") BigDecimal nominal,
			@Value("${app.credit.taux-assurance}") BigDecimal assurance,
			@Value("${app.test.taux-usure-modifiable:false}") boolean modifiable) {
		this.reglages = reglages;
		this.journal = journal;
		this.dateMetier = dateMetier;
		this.produit = new Taux(nominal.setScale(2, RoundingMode.UNNECESSARY),
				assurance.setScale(2, RoundingMode.UNNECESSARY));
		this.modifiable = modifiable;
	}

	/** Taux annuels en %. */
	public record Taux(BigDecimal tauxNominalPct, BigDecimal tauxAssurancePct) {

		@Override
		public String toString() {
			return TauxUsure.libelle(tauxNominalPct) + " / " + TauxUsure.libelle(tauxAssurancePct);
		}

	}

	/** État affiché à la page de test. */
	public record Etat(Taux enVigueur, Taux produit, boolean tauxDeTest, boolean modifiable) {
	}

	@Transactional(readOnly = true)
	public Taux enVigueur() {
		return tauxDeTest().orElse(produit);
	}

	@Transactional(readOnly = true)
	public Etat etat() {
		var test = tauxDeTest();
		return new Etat(test.orElse(produit), produit, test.isPresent(), modifiable);
	}

	@Transactional
	public Etat fixer(BigDecimal nominal, BigDecimal assurance) {
		verifierModifiable();
		Taux nouveau = new Taux(valide(nominal), valide(assurance));
		Taux avant = enVigueur();
		ReglageTauxCredit reglage = reglages.findById(ReglageTauxCredit.ID_UNIQUE).orElseGet(ReglageTauxCredit::new);
		reglage.fixer(nouveau.tauxNominalPct(), nouveau.tauxAssurancePct(), dateMetier.maintenant().toOffsetDateTime());
		reglages.save(reglage);
		journal.enregistrer(TauxUsure.PAGE, OBJET, avant, nouveau);
		return new Etat(nouveau, produit, true, modifiable);
	}

	@Transactional
	public Etat revenirAuxTauxDuProduit() {
		verifierModifiable();
		var test = tauxDeTest();
		if (test.isPresent()) {
			reglages.deleteById(ReglageTauxCredit.ID_UNIQUE);
			journal.enregistrer(TauxUsure.PAGE, OBJET, test.get(), produit + " (taux du produit)");
		}
		return new Etat(produit, produit, false, modifiable);
	}

	private Optional<Taux> tauxDeTest() {
		if (!modifiable) {
			return Optional.empty();
		}
		return reglages.findById(ReglageTauxCredit.ID_UNIQUE)
				.map(r -> new Taux(r.getTauxNominalPct(), r.getTauxAssurancePct()));
	}

	private void verifierModifiable() {
		if (!modifiable) {
			throw new TauxCreditNonModifiable();
		}
	}

	/** Taux de 0 à 100 %, deux décimales au plus (0 % possible : crédit gratuit ou sans assurance). */
	private static BigDecimal valide(BigDecimal taux) {
		if (taux == null || taux.signum() < 0 || taux.compareTo(MAXIMUM) > 0 || taux.stripTrailingZeros().scale() > 2) {
			throw new TauxCreditInvalide();
		}
		return taux.setScale(2, RoundingMode.UNNECESSARY);
	}

	/** Changement demandé en preprod ou prod. */
	public static class TauxCreditNonModifiable extends RuntimeException {

		private static final long serialVersionUID = 1L;

		TauxCreditNonModifiable() {
			super("Les taux du crédit ne peuvent pas être modifiés dans cet environnement.");
		}

	}

	/** Taux absent, négatif, au-delà de 100 % ou à plus de deux décimales. */
	public static class TauxCreditInvalide extends RuntimeException {

		private static final long serialVersionUID = 1L;

		TauxCreditInvalide() {
			super("Saisissez deux taux entre 0 et 100 %, à deux décimales au plus, par exemple 5,5 et 0,3.");
		}

	}

}
