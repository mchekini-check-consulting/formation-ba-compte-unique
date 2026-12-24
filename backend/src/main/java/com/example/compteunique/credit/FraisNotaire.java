package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.arrondi.Arrondi;
import com.example.compteunique.credit.SimulateurImmobilier.TypeBien;
import com.example.compteunique.credit.SimulateurImmobilier.UsageBien;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Loggable;

/**
 * CU-590 (CRE-17) : estimation des frais de notaire, sur le prix du bien seul (ni travaux, ni frais d'agence). Chaque
 * poste est arrondi au centime. Vide si un taux ou un tarif manque ou est périmé : l'équipe est alertée une seule fois et
 * la cliente saisit elle-même le montant ; le simulateur reste ouvert.
 */
@Service
@Loggable
public class FraisNotaire {

	private static final List<TypeBareme> COMMUNS = List.of(TypeBareme.NOTAIRE_HONORAIRES_TRANCHE_1,
			TypeBareme.NOTAIRE_HONORAIRES_TRANCHE_2, TypeBareme.NOTAIRE_HONORAIRES_TRANCHE_3,
			TypeBareme.NOTAIRE_HONORAIRES_TRANCHE_4, TypeBareme.NOTAIRE_TVA, TypeBareme.NOTAIRE_CONTRIBUTION,
			TypeBareme.NOTAIRE_AUTRES_FRAIS, TypeBareme.NOTAIRE_FRAIS_ASSIETTE, TypeBareme.NOTAIRE_TAXE_COMMUNALE,
			TypeBareme.NOTAIRE_PLAFOND_PREMIER_ACHAT, TypeBareme.NOTAIRE_TAXES_NEUF);
	/** Début de chaque tranche d'honoraires, dans l'ordre des quatre premiers barèmes ci-dessus. */
	private static final List<BigDecimal> DEBUTS = List.of(BigDecimal.ZERO, new BigDecimal("6500"),
			new BigDecimal("17000"), new BigDecimal("60000"));

	private static final String NON_ESTIMES = "Frais de notaire non estimés";
	private static final BigDecimal CENT = new BigDecimal("100");
	private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy");

	private final Baremes baremes;
	private final TauxDepartementRepository taux;
	private final TarifOutreMerRepository outreMer;
	private final DateMetier dateMetier;

	public FraisNotaire(Baremes baremes, TauxDepartementRepository taux, TarifOutreMerRepository outreMer,
			DateMetier dateMetier) {
		this.baremes = baremes;
		this.taux = taux;
		this.outreMer = outreMer;
		this.dateMetier = dateMetier;
	}

	/** Détail affiché à la cliente ; tauxTaxesPct : taux exact, non arrondi. */
	public record Estimation(BigDecimal taxes, BigDecimal honoraires, BigDecimal contribution, BigDecimal autres,
			BigDecimal total, BigDecimal tauxTaxesPct, boolean outreMer) {
	}

	/** Logement à estimer ; proprietaireRecent : vide sans réponse. */
	public record Achat(TypeBien typeBien, UsageBien usage, BigDecimal prix, String departement,
			Boolean proprietaireRecent) {

		/** La hausse à 5 % ne s'applique pas à un premier achat en résidence principale. */
		private boolean premierAchat() {
			return usage == UsageBien.RESIDENCE_PRINCIPALE && Boolean.FALSE.equals(proprietaireRecent);
		}

	}

	private record Tarif(BigDecimal majorationPct, BigDecimal tvaPct, BigDecimal contributionPct) {
	}

	/** Achat déjà vérifié : ancien avec un département existant, ou neuf. Une construction n'est jamais estimée. */
	@Transactional
	public Optional<Estimation> estimer(Achat achat) {
		if (achat.typeBien() == TypeBien.CONSTRUCTION) {
			return Optional.empty();
		}
		return baremes.trouver(COMMUNS, NON_ESTIMES).flatMap(valeurs -> achat.typeBien() == TypeBien.NEUF
				? Optional.of(chiffrer(achat, valeurs, valeurs.get(TypeBareme.NOTAIRE_TAXES_NEUF), tarifMetropole(valeurs)))
				: ancien(achat, valeurs));
	}

	private Optional<Estimation> ancien(Achat achat, Map<TypeBareme, BigDecimal> valeurs) {
		LocalDate jour = dateMetier.aujourdhui();
		String code = achat.departement();
		var dernierTaux = taux.findFirstByDepartementAndDateDebutLessThanEqualOrderByDateDebutDesc(code, jour);
		var tauxEnVigueur = dernierTaux.filter(t -> enCours(t.getDateFin(), jour));
		if (tauxEnVigueur.isEmpty()) {
			alerter("taux", code, dernierTaux.map(TauxDepartement::getDateFin));
			return Optional.empty();
		}
		Optional<Tarif> tarif = Departements.outreMer(code) ? tarifOutreMer(code, jour)
				: Optional.of(tarifMetropole(valeurs));
		BigDecimal vote = tauxEnVigueur.get().getTauxPct();
		BigDecimal retenu = achat.premierAchat() ? vote.min(valeurs.get(TypeBareme.NOTAIRE_PLAFOND_PREMIER_ACHAT)) : vote;
		BigDecimal taxes = retenu.multiply(CENT.add(valeurs.get(TypeBareme.NOTAIRE_FRAIS_ASSIETTE))).movePointLeft(2)
				.add(valeurs.get(TypeBareme.NOTAIRE_TAXE_COMMUNALE));
		return tarif.map(t -> chiffrer(achat, valeurs, taxes, t));
	}

	private Optional<Tarif> tarifOutreMer(String code, LocalDate jour) {
		var dernier = outreMer.findFirstByDepartementAndDateDebutLessThanEqualOrderByDateDebutDesc(code, jour);
		var enVigueur = dernier.filter(t -> enCours(t.getDateFin(), jour));
		if (enVigueur.isEmpty()) {
			alerter("tarif d'outre-mer", code, dernier.map(TarifOutreMer::getDateFin));
		}
		return enVigueur.map(t -> new Tarif(t.getMajorationPct(), t.getTvaPct(), t.getContributionPct()));
	}

	private static Tarif tarifMetropole(Map<TypeBareme, BigDecimal> valeurs) {
		return new Tarif(BigDecimal.ZERO, valeurs.get(TypeBareme.NOTAIRE_TVA),
				valeurs.get(TypeBareme.NOTAIRE_CONTRIBUTION));
	}

	private static Estimation chiffrer(Achat achat, Map<TypeBareme, BigDecimal> valeurs, BigDecimal tauxTaxes, Tarif tarif) {
		BigDecimal prix = achat.prix();
		BigDecimal taxes = Arrondi.euros(pourCent(prix, tauxTaxes));
		BigDecimal horsTaxe = honorairesHorsTaxe(prix, valeurs);
		BigDecimal majores = horsTaxe.add(pourCent(horsTaxe, tarif.majorationPct()));
		BigDecimal honoraires = Arrondi.euros(majores.add(pourCent(majores, tarif.tvaPct())));
		BigDecimal contribution = Arrondi.euros(pourCent(prix, tarif.contributionPct()));
		BigDecimal autres = Arrondi.euros(valeurs.get(TypeBareme.NOTAIRE_AUTRES_FRAIS));
		return new Estimation(taxes, honoraires, contribution, autres, taxes.add(honoraires).add(contribution).add(autres),
				tauxTaxes, achat.typeBien() == TypeBien.ANCIEN && Departements.outreMer(achat.departement()));
	}

	private static BigDecimal honorairesHorsTaxe(BigDecimal prix, Map<TypeBareme, BigDecimal> valeurs) {
		BigDecimal total = BigDecimal.ZERO;
		for (int i = 0; i < DEBUTS.size(); i++) {
			BigDecimal fin = i + 1 < DEBUTS.size() ? prix.min(DEBUTS.get(i + 1)) : prix;
			BigDecimal part = fin.subtract(DEBUTS.get(i)).max(BigDecimal.ZERO);
			total = total.add(pourCent(part, valeurs.get(COMMUNS.get(i))));
		}
		return total;
	}

	private static BigDecimal pourCent(BigDecimal montant, BigDecimal pct) {
		return montant.multiply(pct).movePointLeft(2);
	}

	private static boolean enCours(LocalDate fin, LocalDate jour) {
		return fin == null || !fin.isBefore(jour);
	}

	/** Le département n'est pas une donnée personnelle ; ni prix, ni cliente dans l'alerte. */
	private void alerter(String objet, String departement, Optional<LocalDate> fin) {
		baremes.alerterUneFois(NON_ESTIMES + ", " + objet + " du département " + departement + " absent ou périmé"
				+ fin.map(f -> " (fin le " + JOUR.format(f) + ")").orElse(""));
	}

}
