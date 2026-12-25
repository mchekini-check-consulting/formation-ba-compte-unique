package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.springframework.stereotype.Component;

import com.example.compteunique.compte.Compte;
import com.example.compteunique.credit.AssuranceEmprunteur.Pret;
import com.example.compteunique.credit.DossierImmobilier.Bien;
import com.example.compteunique.credit.DossierImmobilier.Cout;
import com.example.compteunique.credit.PlanFinancement.Contenu;
import com.example.compteunique.credit.PretImmobilier.Financement;
import com.example.compteunique.credit.SimulateurImmobilier.Garantie;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;

/**
 * CU-606 : le seul calcul du prêt d'un dossier, pour le plan de financement, l'assurance et le récapitulatif, avec une caution
 * et l'assurance confirmée (celle de la banque sinon). Dit aussi ce qui rend un plan ou une assurance « à revoir ».
 */
@Component
class FinancementDossier {

	private final Baremes baremes;
	private final PlanFinancementRepository plans;
	private final AssuranceEmprunteurRepository assurances;
	private final SituationsDeclarees situations;
	private final DossierRepository ouvertures;
	private final DateMetier dateMetier;

	FinancementDossier(Baremes baremes, PlanFinancementRepository plans, AssuranceEmprunteurRepository assurances,
			SituationsDeclarees situations, DossierRepository ouvertures, DateMetier dateMetier) {
		this.baremes = baremes;
		this.plans = plans;
		this.assurances = assurances;
		this.situations = situations;
		this.ouvertures = ouvertures;
		this.dateMetier = dateMetier;
	}

	/** contenu et prets : vides si indisponible donne une raison. */
	record Calcul(Contenu contenu, String indisponible, boolean decalagePossible, PretImmobilier prets) {

		/** Le même plan avec une autre assurance. */
		Contenu avec(DossierImmobilier d, AssuranceEmprunteur a) {
			Financement f = prets.avecAssurance(a.getCout().mensuel()).financer(contenu.montant(), contenu.dureeAns(),
					contenu.decalageMois());
			return FinancementDossier.contenu(d, contenu.montant(), f, tarif(a));
		}

	}

	/** montant : vide tant que le projet n'est pas complet. */
	Calcul calculer(DossierImmobilier d, BigDecimal montant) {
		if (montant == null) {
			return new Calcul(null, DossiersImmobiliers.PROJET_INCOMPLET, false, null);
		}
		var projet = d.projet(d.getCout());
		boolean possible = projet.debutDecalePossible();
		int decalage = possible ? d.getDecalageMois() : 0;
		return baremes.trouver(PretImmobilier.TYPES, Baremes.SIMULATEUR_INDISPONIBLE).map(valeurs -> {
			PretImmobilier banque = new PretImmobilier(valeurs, Garantie.CAUTION, projet.ancienSansTravaux());
			Optional<AssuranceEmprunteur> choisie = confirmee(d)
					.filter(a -> a.getPret().memesMontants(montant, d.getDureeAns(), decalage));
			PretImmobilier prets = choisie.map(a -> banque.avecAssurance(a.getCout().mensuel())).orElse(banque);
			Financement f = prets.financer(montant, d.getDureeAns(), decalage);
			BigDecimal tarif = choisie.isPresent() ? tarif(choisie.get()) : banque.tarifAssuranceBanque();
			return new Calcul(contenu(d, montant, f, tarif), null, possible, prets);
		}).orElseGet(() -> new Calcul(null, DossiersImmobiliers.BAREME_ABSENT, possible, null));
	}

	Optional<PlanFinancement> valide(DossierImmobilier d) {
		return d.getConfirmeLe() == null ? Optional.empty() : plans.findById(d.getId());
	}

	/** Plan à montrer : celui du jour, ou le plan validé si rien n'est calculé ; vide sans l'un ni l'autre. */
	Contenu montre(DossierImmobilier d, Calcul calcul) {
		return calcul.contenu() != null ? calcul.contenu() : valide(d).map(PlanFinancement::getContenu).orElse(null);
	}

	Optional<AssuranceEmprunteur> confirmee(DossierImmobilier d) {
		return assurances.findByDossierIdOrderById(d.getId()).stream().filter(AssuranceEmprunteur::estConfirmee).findFirst();
	}

	boolean contratDepose(DossierImmobilier d) {
		return assurances.findByDossierIdOrderById(d.getId()).stream().anyMatch(a -> a.getDocumentId() != null);
	}

	private static BigDecimal tarif(AssuranceEmprunteur a) {
		return a.auTarifNormal() ? a.getTarifPct() : null;
	}

	private static Contenu contenu(DossierImmobilier d, BigDecimal montant, Financement f, BigDecimal tarifAssurance) {
		Bien b = d.getBien();
		Cout c = d.getCout();
		return new Contenu(b.natureBien(), b.usage(), c.prix(), c.travaux(), c.fraisAgence(), c.fraisNotaire(), d.getApport(),
				montant, f.dureeAns(), f.decalageMois(), d.getJourPrelevement(), f.mensualitePendant(), f.calcul().mensualite(),
				f.calcul().coutTotal(), f.calcul().taegPct(), f.tauxNominalPct(), tarifAssurance,
				f.calcul().assuranceMensuelle(), f.garantiePct(), f.fraisDossier(), f.fraisGarantie(), f.tauxUsurePct());
	}

	/**
	 * CU-605 : ce qui a changé depuis la validation du plan. Sans taux du jour, ils ne sont pas comparés : le plan reste
	 * « Validé ». Le taux d'usure compte seulement si le prêt, qui le respectait, passe au-dessus du nouveau (PO, 25/12/2026).
	 * Le tarif de l'assurance de la banque compte seulement s'il est dans les deux plans (CU-606).
	 */
	static List<String> planARevalider(DossierImmobilier d, Calcul calcul, Contenu valide) {
		List<String> raisons = new ArrayList<>();
		Bien b = d.getBien();
		Cout c = d.getCout();
		ajouterSi(raisons, b.natureBien() != valide.natureBien() || b.usage() != valide.usage(),
				"Le type de bien ou son usage a changé.");
		ajouterSi(raisons, differe(valide.prix(), c.prix()) || differe(valide.travaux(), c.travaux())
				|| differe(valide.fraisAgence(), c.fraisAgence()) || differe(valide.fraisNotaire(), c.fraisNotaire()),
				"Les coûts de votre projet ont changé.");
		ajouterSi(raisons, differe(valide.apport(), d.getApport()), "Votre apport a changé.");
		boolean dureeChangee = !Objects.equals(valide.dureeAns(), d.getDureeAns());
		ajouterSi(raisons, dureeChangee, "La durée de remboursement a changé.");
		boolean decalageChange = valide.decalageMois() != (calcul.decalagePossible() ? d.getDecalageMois() : 0);
		ajouterSi(raisons, decalageChange, "Le début de remboursement a changé.");
		ajouterSi(raisons, !Objects.equals(valide.jourPrelevement(), d.getJourPrelevement()), "Le jour de prélèvement a changé.");
		Contenu plan = calcul.contenu();
		if (plan != null) {
			boolean tauxDuPret = !dureeChangee && !decalageChange && differe(valide.tauxNominalPct(), plan.tauxNominalPct());
			boolean assurance = valide.tauxAssurancePct() != null && plan.tauxAssurancePct() != null
					&& differe(valide.tauxAssurancePct(), plan.tauxAssurancePct());
			ajouterSi(raisons, tauxDuPret || assurance || differe(valide.fraisDossier(), plan.fraisDossier())
					|| differe(valide.garantiePct(), plan.garantiePct()), "Les taux ou les frais de la banque ont changé.");
			ajouterSi(raisons, raisons.isEmpty() && !valide.depasseUsure() && plan.depasseUsure(),
					"Le taux d'usure a baissé : le TAEG de votre prêt le dépasse maintenant.");
		}
		return raisons;
	}

	/**
	 * Ce qui rend une assurance « à revoir » (PO, 25/12/2026). montant : vide si le projet n'est plus complet, le prêt n'est
	 * alors pas comparé. L'âge n'est vérifié de nouveau que si la date limite a changé.
	 */
	List<String> assuranceARevoir(AssuranceEmprunteur a, DossierImmobilier d, Compte compte, BigDecimal montant, Calcul calcul) {
		List<String> raisons = new ArrayList<>();
		Pret pret = a.getPret();
		if (montant != null) {
			ajouterSi(raisons, differe(pret.montant(), montant), "Le montant de votre prêt a changé.");
			ajouterSi(raisons, pret.dureeAns() != d.getDureeAns(), "La durée de remboursement a changé.");
			ajouterSi(raisons, pret.decalageMois() != (calcul.decalagePossible() ? d.getDecalageMois() : 0),
					"Le début de remboursement a changé.");
		}
		ajouterSi(raisons, pret.usage() != d.getBien().usage(), "L'usage du logement a changé.");
		ajouterSi(raisons, a.auTarifNormal() && calcul.contenu() != null
				&& differe(a.getTarifPct(), calcul.prets().tarifAssuranceBanque()), "Le prix de l'assurance de la banque a changé.");
		if (a.isSansQuestionnaire()) {
			LocalDate limite = d.getBien().dateLimite();
			ajouterSi(raisons, !Objects.equals(limite, pret.dateLimite()) && !finitAvantSoixanteAns(d, compte, pret.mois()),
					"Avec votre nouvelle date limite, le prêt ne se termine plus avant vos 60 ans.");
			if (partManquante(d)) {
				raisons.add("Il manque votre part assurée sur un prêt immobilier en cours.");
			} else {
				ajouterSi(raisons, !montantSansQuestion(d, pret.montant()),
						"Avec vos prêts immobiliers en cours, votre part assurée dépasse 200 000 €.");
			}
		}
		return raisons;
	}

	/** Les deux conditions de l'accord sans question de santé ; toutes les parts assurées sont connues. */
	boolean sansQuestionDeSante(DossierImmobilier d, Compte compte, Pret pret) {
		return montantSansQuestion(d, pret.montant()) && finitAvantSoixanteAns(d, compte, pret.mois());
	}

	private boolean partManquante(DossierImmobilier d) {
		return situations.pretsImmobiliersGardes(d).stream().anyMatch(c -> !d.getPartsAssurees().containsKey(c.getId()));
	}

	private boolean montantSansQuestion(DossierImmobilier d, BigDecimal montant) {
		return CalculAssurance.montantSansQuestion(montant, situations.pretsImmobiliersGardes(d).stream()
				.map(c -> CalculAssurance.assure(c.getContenu().capitalRestant(), d.getPartsAssurees().get(c.getId()))).toList());
	}

	private boolean finitAvantSoixanteAns(DossierImmobilier d, Compte compte, int mois) {
		LocalDate naissance = ouvertures.findById(compte.getDossierId()).map(Dossier::getDateNaissance).orElse(null);
		return CalculAssurance.avantSoixanteAns(
				CalculAssurance.finDuPret(d.getBien().dateLimite(), dateMetier.aujourdhui(), mois), naissance);
	}

	private static void ajouterSi(List<String> raisons, boolean change, String raison) {
		if (change) {
			raisons.add(raison);
		}
	}

	static boolean differe(BigDecimal a, BigDecimal b) {
		return a == null || b == null ? a != b : a.compareTo(b) != 0;
	}

}
