package com.example.compteunique.gestion;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.gestion.ModeDeGestion.DemandeInvalide;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.recette.JournalRecette;
import com.example.compteunique.tarifs.ParametresTarifaires;
import com.example.compteunique.tarifs.TypeFrais;

/**
 * CU-314 / CU-338 : paramètres de la gestion (grille PER par horizon, quota de non coté AV, mandat). Ils sont lus à
 * chaque calcul : une modification s'applique aux allocations suivantes sans changer le code.
 */
@Service
@Loggable
public class ParametresGestion {

	static final String PAGE = "/test/parametres";

	private static final BigDecimal CENT = new BigDecimal("100");

	private final GrilleHorizonPerRepository grille;
	private final QuotaNonCoteAvRepository quotas;
	private final ParametreMandatRepository mandats;
	private final ContratGestionRepository contrats;
	private final DateMetier dateMetier;
	private final JournalRecette journal;
	private final ParametresTarifaires tarifs;
	private final ParametreGestionLibreRepository gestionLibre;

	public ParametresGestion(GrilleHorizonPerRepository grille, QuotaNonCoteAvRepository quotas,
			ParametreMandatRepository mandats, ContratGestionRepository contrats, DateMetier dateMetier,
			JournalRecette journal, ParametresTarifaires tarifs, ParametreGestionLibreRepository gestionLibre) {
		this.gestionLibre = gestionLibre;
		this.grille = grille;
		this.quotas = quotas;
		this.mandats = mandats;
		this.contrats = contrats;
		this.dateMetier = dateMetier;
		this.journal = journal;
		this.tarifs = tarifs;
	}

	@Transactional(readOnly = true)
	public List<GrilleHorizonPer> grille() {
		return grille.findAllByOrderByProfilAscAnneesMinAsc();
	}

	@Transactional(readOnly = true)
	public List<QuotaNonCoteAv> quotas() {
		return quotas.findAll().stream().sorted((a, b) -> a.getProfil().compareTo(b.getProfil())).toList();
	}

	@Transactional(readOnly = true)
	public List<ParametreMandat> mandats() {
		return mandats.findAll().stream().sorted((a, b) -> a.getProduit().compareTo(b.getProduit())).toList();
	}

	/** CU-529 : taux tout compris du mandat pour une nouvelle souscription (conditions tarifaires du produit). */
	@Transactional(readOnly = true)
	public BigDecimal tauxMandat(Produit produit) {
		return tarifs.taux(produit, TypeFrais.MANDAT);
	}

	@Transactional(readOnly = true)
	public List<ContratGestion> contrats() {
		return contrats.findTop50ByOrderByIdDesc();
	}

	@Transactional
	public GrilleHorizonPer modifierGrille(long id, BigDecimal faibleRisque, BigDecimal nonCote, BigDecimal fondsEuros) {
		pourcentage(faibleRisque, "La part minimale d'actifs à faible risque");
		pourcentage(nonCote, "La part minimale de non coté");
		if (faibleRisque.add(nonCote).compareTo(CENT) > 0) {
			throw new DemandeInvalide("Les deux parts minimales ne peuvent pas dépasser 100 % ensemble.");
		}
		GrilleHorizonPer ligne = grille.findById(id)
				.orElseThrow(() -> new DemandeInvalide("Ligne de grille inconnue."));
		BigDecimal fonds = fondsEuros == null ? ligne.getPartFondsEurosPct() : fondsEuros;
		// Le fonds en euros compte dans le minimum à faible risque : seul son excédent s'ajoute au non coté.
		partDuFondsEnEuros(fonds, nonCote);
		String avant = texte(ligne);
		ligne.modifier(faibleRisque, nonCote, dateMetier.maintenant().toOffsetDateTime());
		ligne.fondsEuros(fonds);
		journal.enregistrer(PAGE, "Grille PER, " + ligne.getProfil() + ", à partir de " + ligne.getAnneesMin() + " ans",
				avant, texte(ligne));
		return ligne;
	}

	@Transactional
	public QuotaNonCoteAv modifierQuota(ProfilGestion profil, BigDecimal nonCote, BigDecimal fondsEuros) {
		pourcentage(nonCote, "Le quota de non coté");
		QuotaNonCoteAv quota = quotas.findById(profil).orElseThrow(() -> new DemandeInvalide("Profil inconnu."));
		BigDecimal fonds = fondsEuros == null ? quota.getPartFondsEurosPct() : fondsEuros;
		partDuFondsEnEuros(fonds, nonCote);
		String avant = texte(quota);
		quota.modifier(nonCote, dateMetier.maintenant().toOffsetDateTime());
		quota.fondsEuros(fonds);
		journal.enregistrer(PAGE, "Quota de non coté AV, " + profil, avant, texte(quota));
		return quota;
	}

	@Transactional
	public ParametreMandat modifierMandat(Produit produit, BigDecimal taux, BigDecimal minimum) {
		pourcentage(taux, "Le taux de frais tout compris");
		if (minimum == null || minimum.signum() < 0 || minimum.scale() > 2) {
			throw new DemandeInvalide("Le montant minimum du mandat doit être positif, en euros et centimes.");
		}
		ParametreMandat mandat = mandats.findById(produit).orElseThrow(() -> new DemandeInvalide("Produit inconnu."));
		String avant = texte(mandat);
		tarifs.modifier(produit, TypeFrais.MANDAT, taux);
		mandat.modifier(minimum, dateMetier.maintenant().toOffsetDateTime());
		journal.enregistrer(PAGE, "Mandat " + produit, avant, texte(mandat));
		return mandat;
	}

	/** GL-01 (CU-525) : minimum par support d'une répartition en gestion libre. */
	@Transactional(readOnly = true)
	public ParametreGestionLibre gestionLibre() {
		return gestionLibre.findById(ParametreGestionLibre.UNIQUE)
				.orElseThrow(() -> new IllegalStateException("Paramètre de la gestion libre absent"));
	}

	/** GL-01 (CU-525) : nouveau minimum par support, appliqué aux répartitions suivantes sans changer le code. */
	@Transactional
	public ParametreGestionLibre modifierMinimumParSupport(BigDecimal minimum) {
		if (minimum == null || minimum.signum() < 0 || minimum.stripTrailingZeros().scale() > 2) {
			throw new DemandeInvalide("Le minimum par support doit être positif, en euros et centimes.");
		}
		ParametreGestionLibre parametre = gestionLibre();
		String avant = texte(parametre);
		parametre.modifier(minimum.setScale(2), dateMetier.maintenant().toOffsetDateTime());
		journal.enregistrer(PAGE, "Gestion libre, minimum par support", avant, texte(parametre));
		return parametre;
	}

	/**
	 * CU-467 : la grille PER, les quotas de non coté et le minimum par support de la gestion libre reprennent leurs
	 * valeurs par défaut, part du fonds en euros comprise (CU-544).
	 */
	@Transactional
	public void revenirAuxValeursParDefaut() {
		for (GrilleHorizonPer ligne : grille.findAll()) {
			if (ligne.getDefautFaibleRisquePct() != null && ligne.getDefautNonCotePct() != null
					&& (differe(ligne.getPartMinFaibleRisquePct(), ligne.getDefautFaibleRisquePct())
							|| differe(ligne.getPartMinNonCotePct(), ligne.getDefautNonCotePct())
							|| differe(ligne.getPartFondsEurosPct(), ligne.getDefautFondsEurosPct()))) {
				modifierGrille(ligne.getId(), ligne.getDefautFaibleRisquePct(), ligne.getDefautNonCotePct(),
						ligne.getDefautFondsEurosPct());
			}
		}
		for (QuotaNonCoteAv quota : quotas.findAll()) {
			if (quota.getDefautNonCotePct() != null
					&& (differe(quota.getPartMinNonCotePct(), quota.getDefautNonCotePct())
							|| differe(quota.getPartFondsEurosPct(), quota.getDefautFondsEurosPct()))) {
				modifierQuota(quota.getProfil(), quota.getDefautNonCotePct(), quota.getDefautFondsEurosPct());
			}
		}
		ParametreGestionLibre libre = gestionLibre();
		if (libre.getMinimumParSupport().compareTo(libre.getDefautMinimumParSupport()) != 0) {
			modifierMinimumParSupport(libre.getDefautMinimumParSupport());
		}
	}

	/** Vrai si la valeur par défaut existe et diffère de la valeur en vigueur. */
	private static boolean differe(BigDecimal valeur, BigDecimal defaut) {
		return defaut != null && valeur.compareTo(defaut) != 0;
	}

	private static String texte(GrilleHorizonPer l) {
		return "faible risque " + l.getPartMinFaibleRisquePct() + " %, non coté " + l.getPartMinNonCotePct()
				+ " %, fonds en euros " + l.getPartFondsEurosPct() + " %";
	}

	private static String texte(QuotaNonCoteAv q) {
		return "non coté " + q.getPartMinNonCotePct() + " %, fonds en euros " + q.getPartFondsEurosPct() + " %";
	}

	private static String texte(ParametreGestionLibre p) {
		return "minimum par support " + p.getMinimumParSupport() + " €";
	}

	private static String texte(ParametreMandat m) {
		return "minimum " + m.getMontantMinimum() + " €";
	}

	private static void partDuFondsEnEuros(BigDecimal fonds, BigDecimal autres) {
		pourcentage(fonds, "La part du fonds en euros");
		if (fonds.add(autres).compareTo(CENT) > 0) {
			throw new DemandeInvalide("Les parts ne peuvent pas dépasser 100 % ensemble.");
		}
	}

	private static void pourcentage(BigDecimal valeur, String nom) {
		if (valeur == null || valeur.signum() < 0 || valeur.compareTo(CENT) > 0 || valeur.scale() > 2) {
			throw new DemandeInvalide(nom + " doit être un pourcentage entre 0 et 100 (deux décimales).");
		}
	}

}
