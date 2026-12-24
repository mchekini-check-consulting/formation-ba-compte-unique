package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.recette.JournalRecette;

/**
 * CU-584 (CRE-11) : barèmes de crédit datés. Valeur en vigueur à la date métier = la dernière commencée ; si elle est
 * terminée, il n'y en a pas (jamais une plus ancienne) et l'équipe est alertée une seule fois.
 * <p>
 * En test (app.test.taux-usure-modifiable, comme le taux d'usure de CU-374), la testeuse ajoute des valeurs datées
 * depuis /test/parametres. Une valeur de test passe avant l'officielle, jusqu'à ce que commence une période officielle
 * postérieure à la date (métier) de son ajout (PO, 23/12/2026). En preprod et prod, les valeurs de test sont ignorées,
 * même si une ligne existe en base.
 * <p>
 * Le crédit à la consommation garde {@link TauxUsure} et {@link TauxCredit} jusqu'à CU-585.
 */
@Service
@Loggable
public class Baremes {

	static final String INDISPONIBLE = "Le simulateur est momentanément indisponible.";
	static final String SIMULATEUR_INDISPONIBLE = "Simulateur indisponible";
	static final String ORIGINE_ALERTE = "Barèmes de crédit";
	static final String SOURCE_TEST = "Valeur de test";
	static final BigDecimal EUROS_MAX = new BigDecimal("1000000");

	private static final BigDecimal CENT = new BigDecimal("100");
	private static final int ALERTE_MAX = 500;
	private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy");
	private static final EnumSet<TypeBareme> TOUS = EnumSet.allOf(TypeBareme.class);

	private final BaremeRepository valeurs;
	private final DateMetier dateMetier;
	private final JournalRecette journal;
	private final AlertesEquipe alertes;
	private final boolean modifiable;

	public Baremes(BaremeRepository valeurs, DateMetier dateMetier, JournalRecette journal, AlertesEquipe alertes,
			@Value("${app.test.taux-usure-modifiable:false}") boolean modifiable) {
		this.valeurs = valeurs;
		this.dateMetier = dateMetier;
		this.journal = journal;
		this.alertes = alertes;
		this.modifiable = modifiable;
	}

	/** Une ligne de l'historique (/test/parametres). */
	public record Ligne(TypeBareme type, String libelle, boolean enEuros, int decimales, BigDecimal valeur, LocalDate dateDebut,
			LocalDate dateFin, String source, boolean deTest, boolean retiree, boolean enVigueur) {
	}

	/** Valeur de test saisie sur /test/parametres. */
	public record ValeurDeTest(TypeBareme type, BigDecimal valeur, LocalDate dateDebut, LocalDate dateFin) {
	}

	/** Une valeur nécessaire manque ou est périmée : aucun calcul. */
	public static class BaremeIndisponible extends RuntimeException {

		private static final long serialVersionUID = 1L;

		BaremeIndisponible() {
			super(INDISPONIBLE);
		}

	}

	/** Valeurs en vigueur aujourd'hui (date métier) ; s'il en manque une, l'équipe est alertée et rien n'est rendu. */
	@Transactional
	public Map<TypeBareme, BigDecimal> exiger(Collection<TypeBareme> types) {
		return trouver(types, SIMULATEUR_INDISPONIBLE).orElseThrow(BaremeIndisponible::new);
	}

	/** Comme {@link #exiger}, sans exception : vide s'il manque une valeur. Même conséquence, même alerte (une seule). */
	@Transactional
	public Optional<Map<TypeBareme, BigDecimal>> trouver(Collection<TypeBareme> types, String consequence) {
		LocalDate jour = dateMetier.aujourdhui();
		Map<TypeBareme, List<Bareme>> parType = parType(types);
		Map<TypeBareme, BigDecimal> trouvees = new EnumMap<>(TypeBareme.class);
		for (TypeBareme type : types) {
			enVigueur(parType.getOrDefault(type, List.of()), jour).ifPresent(b -> trouvees.put(type, b.getValeur()));
		}
		if (trouvees.size() < types.size()) {
			alerter(consequence, types.stream().filter(t -> !trouvees.containsKey(t)).toList(), parType, jour);
			return Optional.empty();
		}
		return Optional.of(trouvees);
	}

	/** Toutes les valeurs, par type puis de la plus récente à la plus ancienne. */
	@Transactional(readOnly = true)
	public List<Ligne> historique() {
		LocalDate jour = dateMetier.aujourdhui();
		Map<TypeBareme, List<Bareme>> parType = parType(TOUS);
		return TOUS.stream().flatMap(type -> {
			List<Bareme> lignes = parType.getOrDefault(type, List.of());
			Bareme actuelle = enVigueur(lignes, jour).orElse(null);
			return lignes.stream().map(b -> ligne(b, b == actuelle));
		}).toList();
	}

	@Transactional
	public Ligne ajouterValeurDeTest(ValeurDeTest saisie) {
		verifierModifiable();
		verifier(saisie);
		LocalDate jour = dateMetier.aujourdhui();
		List<Bareme> avant = parType(List.of(saisie.type())).getOrDefault(saisie.type(), List.of());
		Bareme ajoutee = valeurs.save(new Bareme(saisie.type(), saisie.valeur(), saisie.dateDebut(), saisie.dateFin(),
				SOURCE_TEST, true, maintenant()));
		journal.enregistrer(TauxUsure.PAGE, saisie.type().getLibelle(),
				enVigueur(avant, jour).map(Baremes::texte).orElse("aucune valeur en vigueur"), texte(ajoutee));
		return ligne(ajoutee, ajoutee.commenceAu(jour) && !ajoutee.termineAvant(jour));
	}

	/** Retire toutes les valeurs de test ; elles restent dans l'historique. */
	@Transactional
	public List<Ligne> revenirAuxValeursOfficielles() {
		verifierModifiable();
		List<Bareme> aRetirer = valeurs.findByDeTestTrueAndRetireeLeIsNullAndTypeIn(TOUS);
		if (!aRetirer.isEmpty()) {
			OffsetDateTime maintenant = maintenant();
			aRetirer.forEach(b -> b.retirer(maintenant));
			valeurs.saveAllAndFlush(aRetirer);
			journal.enregistrer(TauxUsure.PAGE, ORIGINE_ALERTE, aRetirer.size() + " valeur(s) de test",
					"valeurs officielles");
		}
		return historique();
	}

	private Map<TypeBareme, List<Bareme>> parType(Collection<TypeBareme> types) {
		return valeurs.findByTypeInOrderByDateDebutDescIdDesc(types).stream()
				.collect(Collectors.groupingBy(Bareme::getType));
	}

	/** Lignes d'un seul type, de la plus récente à la plus ancienne. */
	private Optional<Bareme> enVigueur(List<Bareme> lignes, LocalDate jour) {
		Optional<Bareme> officielle = lignes.stream().filter(b -> !b.isDeTest() && b.commenceAu(jour)).findFirst();
		Optional<Bareme> deTest = lignes.stream()
				.filter(b -> modifiable && b.isDeTest() && b.getRetireeLe() == null && b.commenceAu(jour)
						&& !b.termineAvant(jour))
				.filter(b -> officielle.isEmpty() || !officielle.get().getDateDebut()
						.isAfter(b.getAjouteLe().atZoneSameInstant(DateMetier.PARIS).toLocalDate()))
				.findFirst();
		return deTest.or(() -> officielle.filter(b -> !b.termineAvant(jour)));
	}

	/** Le message porte la date de fin : une nouvelle période périmée donne une nouvelle alerte. */
	private void alerter(String consequence, List<TypeBareme> manquants, Map<TypeBareme, List<Bareme>> parType,
			LocalDate jour) {
		alerterUneFois(consequence + ", valeur absente ou périmée : " + manquants.stream()
				.map(type -> type + parType.getOrDefault(type, List.of()).stream()
						.filter(b -> !b.isDeTest() && b.commenceAu(jour)).findFirst()
						.map(b -> " (fin le " + JOUR.format(b.getDateFin()) + ")").orElse(" (absente)"))
				.collect(Collectors.joining(", ")));
	}

	/** Alerte sans donnée personnelle, une seule fois par message, même si deux visiteuses arrivent ensemble. */
	@Transactional
	public void alerterUneFois(String message) {
		if (!valeurs.verrouillerAlerte()) {
			return;
		}
		alertes.signalerUneFois(ORIGINE_ALERTE,
				message.length() <= ALERTE_MAX ? message : message.substring(0, ALERTE_MAX));
	}

	private static Ligne ligne(Bareme b, boolean enVigueur) {
		return new Ligne(b.getType(), b.getType().getLibelle(), b.getType().isEnEuros(), b.getType().getDecimales(),
				b.getValeur(), b.getDateDebut(), b.getDateFin(), b.getSource(), b.isDeTest(), b.getRetireeLe() != null, enVigueur);
	}

	private static String texte(Bareme b) {
		String valeur = b.getValeur().setScale(b.getType().getDecimales(), RoundingMode.HALF_UP).toPlainString().replace('.', ',')
				+ (b.getType().isEnEuros() ? " €" : " %");
		return valeur + (b.isDeTest() ? " (valeur de test" : " (officielle") + ", du " + JOUR.format(b.getDateDebut())
				+ (b.getDateFin() == null ? "" : " au " + JOUR.format(b.getDateFin())) + ")";
	}

	private static void verifier(ValeurDeTest v) {
		if (v == null || v.type() == null || v.valeur() == null || v.dateDebut() == null || v.dateFin() == null
				|| v.dateFin().isBefore(v.dateDebut())) {
			throw refus("Renseignez la catégorie, la valeur, la date de début et la date de fin (après le début).");
		}
		if (v.type().isUsure() && v.valeur().signum() == 0) {
			throw refus("Saisissez un taux d'usure entre 0,01 et 100 %, à deux décimales au plus.");
		}
		BigDecimal max = v.type().isEnEuros() ? EUROS_MAX : CENT;
		if (v.valeur().signum() < 0 || v.valeur().compareTo(max) > 0 || v.valeur().stripTrailingZeros().scale() > v.type().getDecimales()) {
			throw refus(v.type().isEnEuros() ? "Saisissez un montant entre 0 € et 1 000 000 €, à deux décimales au plus."
					: "Saisissez un taux entre 0 et 100 %, à " + (v.type().getDecimales() == 3 ? "trois" : "deux")
							+ " décimales au plus.");
		}
	}

	private static DemandeRefusee refus(String message) {
		return new DemandeRefusee(HttpStatus.BAD_REQUEST, message);
	}

	private void verifierModifiable() {
		if (!modifiable) {
			throw new DemandeRefusee(HttpStatus.FORBIDDEN,
					"Les barèmes de crédit ne peuvent pas être modifiés dans cet environnement.");
		}
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

}
