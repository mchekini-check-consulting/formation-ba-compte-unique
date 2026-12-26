package com.example.compteunique.suivi;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.arbitrage.Arbitrages;
import com.example.compteunique.arbitrage.Arbitrages.ArbitrageSuivi;
import com.example.compteunique.arrondi.Arrondi;
import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.CatalogueService.SupportUc;
import com.example.compteunique.catalogue.CatalogueService.ValeurLiquidative;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeDeGestion.LigneContrat;
import com.example.compteunique.gestion.ModeGestion;
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.ordres.OrdresService;
import com.example.compteunique.rachat.SuiviRachats;
import com.example.compteunique.rachat.SuiviRachats.RachatSuivi;
import com.example.compteunique.registre.Registre;
import com.example.compteunique.registre.Registre.PositionContrat;
import com.example.compteunique.registre.Registre.VersementExecute;
import com.example.compteunique.tarifs.TauxContrat;
import com.example.compteunique.tarifs.TauxDuContrat;
import com.example.compteunique.tarifs.TypeFrais;
import com.example.compteunique.versement.RemboursementVersements;

/**
 * AV-09 (CU-334) et PER-10 (CU-317) : suivi de l'épargne d'un contrat de la cliente connectée, en lecture seule (aucune
 * écriture en base). Les positions viennent du registre (TECH-10), les valeurs liquidatives du catalogue ; tout est
 * calculé ici, jamais enregistré ni recalculé par l'écran (décisions PO du 02/12/2026, S1 à S10).
 * <ul>
 * <li>Unité de compte : somme investie = coût exact des parts détenues (montant du registre,
 * jamais parts × PMP arrondi, CU-538), valeur actuelle = parts × dernière VL connue, gain = valeur − somme
 * investie ; variation entre les deux dernières VL connues (S2) ; gain du jour sur les parts détenues à la date de la
 * VL précédente (S3).</li>
 * <li>Fonds en euros : son solde, sans variation ni gain du jour.</li>
 * <li>Versements en cours : affichés à part, hors total et hors somme investie (S7).</li>
 * <li>Frais : taux enregistrés avec le contrat (CU-529), selon le mode de gestion ; un taux non renseigné n'est pas
 * affiché (S6). Rien sur les frais prélevés.</li>
 * </ul>
 */
@Service
@Loggable
@Transactional(readOnly = true)
public class SuiviEpargne {

	static final String NOM_FONDS_EUROS = "Fonds en euros";
	private static final BigDecimal CENT = new BigDecimal("100");

	/** Une ligne du détail. Champs propres aux unités de compte vides pour le fonds en euros. */
	public record LigneSupport(String codeSupport, String nom, boolean fondsEuros, boolean retire, BigDecimal nombreParts,
			BigDecimal prixMoyen, BigDecimal sommeInvestie, BigDecimal valeurLiquidative, LocalDate dateVl,
			BigDecimal valeurActuelle, BigDecimal gain, BigDecimal gainPct, BigDecimal variationPct,
			LocalDate variationDepuis, BigDecimal gainDuJour, BigDecimal partPct) {
	}

	/**
	 * Versement investi : date d'investissement (date de valeur) et, PO 04/12/2026, date du versement (encaissement),
	 * lue à sa source (PO 03/12/2026) ; vide pour une reprise de test sans ordre d'origine.
	 */
	public record Versement(LocalDate date, String codeSupport, String support, BigDecimal montant, LocalDate verseLe) {
	}

	/** Versement en cours ; verseLe : date d'encaissement (PO 03/12/2026), lue à sa source. */
	public record VersementEnCours(UUID id, String codeSupport, String support, BigDecimal montant,
			OffsetDateTime demandeLe, LocalDate dateExecutionPrevue, LocalDate verseLe) {
	}

	/**
	 * Décision PO V9 du 02/12/2026 : versement rejeté à l'exécution, affiché « Rejeté – remboursé » avec son motif une
	 * fois le compte courant recrédité (rembourse), « Rejeté » sinon (contrat de test, ou remboursement repris par l'équipe).
	 */
	public record VersementRejete(UUID id, String codeSupport, String support, BigDecimal montant,
			LocalDate dateExecutionPrevue, String motif, boolean rembourse) {
	}

	public record Frais(TypeFrais type, BigDecimal tauxPct) {
	}

	public record Detail(String numeroContrat, OffsetDateTime ouvertLe, Produit produit, ModeGestion mode, ProfilGestion profil,
			LocalDate dateValorisation, BigDecimal total, BigDecimal sommeInvestie, List<LigneSupport> supports,
			List<Versement> versements, List<VersementEnCours> versementsEnCours, List<Frais> frais,
			List<VersementRejete> versementsRejetes, OffsetDateTime reequilibrageDemandeLe,
			List<ArbitrageSuivi> arbitrages, List<RachatSuivi> rachats) {
	}

	/** Valeur d'un contrat, pour sa ligne dans l'espace. */
	public record Valorisation(String numeroContrat, Produit produit, OffsetDateTime ouvertLe, BigDecimal total,
			LocalDate dateValorisation) {
	}

	/** Contrat inconnu ou d'une autre cliente : même refus dans les deux cas. */
	public static class ContratRefuse extends RuntimeException {

		ContratRefuse() {
			super("Ce contrat n'est pas accessible.");
		}

	}

	private final ModeDeGestion gestion;
	private final Registre registre;
	private final CatalogueService catalogue;
	private final OrdresService ordres;
	private final TauxDuContrat taux;
	private final DateMetier dateMetier;
	private final RemboursementVersements remboursements;
	private final DatesDeVersement dates;
	private final Arbitrages arbitrages;
	private final SuiviRachats rachats;

	@SuppressWarnings("java:S107") // un service de module qui appelle plusieurs fonctions publiques (ADR-001)
	public SuiviEpargne(ModeDeGestion gestion, Registre registre, CatalogueService catalogue, OrdresService ordres,
			TauxDuContrat taux, DateMetier dateMetier, RemboursementVersements remboursements,
			DatesDeVersement dates, Arbitrages arbitrages, SuiviRachats rachats) {
		this.rachats = rachats;
		this.arbitrages = arbitrages;
		this.dates = dates;
		this.remboursements = remboursements;
		this.gestion = gestion;
		this.registre = registre;
		this.catalogue = catalogue;
		this.ordres = ordres;
		this.taux = taux;
		this.dateMetier = dateMetier;
	}

	/** Valeur de chaque contrat de la cliente connectée. */
	public List<Valorisation> valorisations(String jetonSession) {
		LocalDate jour = dateMetier.aujourdhui();
		return gestion.contrats(jetonSession).stream().map(c -> valoriser(c, jour)).toList();
	}

	/**
	 * CU-709 : valeur d'un seul contrat, déjà lu parmi ceux de la cliente ({@link ModeDeGestion#contratsDe}). Toujours dans
	 * sa propre transaction : son erreur ne touche pas la lecture des autres contrats.
	 */
	@Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
	public Valorisation valorisation(LigneContrat contrat) {
		return valoriser(contrat, dateMetier.aujourdhui());
	}

	private Valorisation valoriser(LigneContrat c, LocalDate jour) {
		List<LigneSupport> lignes = lignes(c.numeroContrat(), jour);
		return new Valorisation(c.numeroContrat(), c.produit(), DateMetier.heureDeParis(c.ouvertLe()), total(lignes),
				dateValorisation(lignes, jour));
	}

	/** Détail d'un contrat de la cliente connectée ; refus pour un autre contrat. */
	public Detail detail(String jetonSession, String numeroContrat) {
		LigneContrat contrat = gestion.contrats(jetonSession).stream()
				.filter(c -> c.numeroContrat().equals(numeroContrat)).findFirst().orElseThrow(ContratRefuse::new);
		LocalDate jour = dateMetier.aujourdhui();
		List<LigneSupport> lignes = lignes(contrat.numeroContrat(), jour);
		BigDecimal sommeInvestie = lignes.stream().map(LigneSupport::sommeInvestie).reduce(BigDecimal.ZERO,
				BigDecimal::add);
		DatesDeVersement.Encaissements encaissements = dates.du(contrat.numeroContrat());
		List<Versement> versements = versements(contrat.numeroContrat(), encaissements);
		List<VersementEnCours> enCours = ordres.versementsEnCours(contrat.numeroContrat()).stream()
				.map(v -> new VersementEnCours(v.id(), v.codeSupport(), nom(v.codeSupport()), Arrondi.euros(v.montant()),
						v.demandeLe(), v.dateExecutionPrevue(), encaissements.de(v.id()).orElse(null)))
				.toList();
		return new Detail(contrat.numeroContrat(), DateMetier.heureDeParis(contrat.ouvertLe()), contrat.produit(),
				contrat.mode(), contrat.profil(),
				dateValorisation(lignes, jour), total(lignes), Arrondi.euros(sommeInvestie), lignes, versements, enCours,
				frais(contrat.numeroContrat(), contrat.mode()), rejetes(contrat.numeroContrat()),
				// AV-08 / PER-12 : un arbitrage demandé par la cliente n'est pas un rééquilibrage.
				ordres.arbitrageEnAttenteDepuis(contrat.numeroContrat(), arbitrages.idsDuContrat(contrat.numeroContrat()))
						.map(DateMetier::heureDeParis).orElse(null),
				arbitrages.duContrat(contrat.numeroContrat()), rachats.duContrat(contrat.numeroContrat()));
	}

	/** Versements investis, avec leur date d'encaissement : événement « ordre exécuté » → ordre → date de demande. */
	private List<Versement> versements(String numeroContrat, DatesDeVersement.Encaissements encaissements) {
		List<VersementExecute> executes = registre.versements(numeroContrat);
		Map<UUID, UUID> ordreDe = dates.ordresDesEvenements(executes.stream().map(VersementExecute::evenementOrigine)
				.filter(Objects::nonNull).collect(Collectors.toSet()));
		return executes.stream().map(v -> new Versement(v.dateValeur(), v.codeSupport(), nom(v.codeSupport()),
				Arrondi.euros(v.montant()), Optional.ofNullable(v.evenementOrigine()).map(ordreDe::get)
						.flatMap(encaissements::de).orElse(null)))
				.toList();
	}

	private List<VersementRejete> rejetes(String numeroContrat) {
		Set<UUID> rembourses = remboursements.rembourses(numeroContrat);
		return ordres.versementsRejetes(numeroContrat).stream()
				.map(v -> new VersementRejete(v.id(), v.codeSupport(), nom(v.codeSupport()), Arrondi.euros(v.montant()),
						v.dateExecutionPrevue(), v.motif(), rembourses.contains(v.id())))
				.toList();
	}

	/**
	 * PO 02/12/2026 : « Valeur de mon épargne au » date de la valeur liquidative la plus récente utilisée (chaque ligne
	 * garde la sienne) ; date métier si aucune unité de compte n'a de valeur liquidative (fonds en euros seul, contrat vide).
	 */
	static LocalDate dateValorisation(List<LigneSupport> lignes, LocalDate jour) {
		return lignes.stream().map(LigneSupport::dateVl).filter(Objects::nonNull).max(Comparator.naturalOrder())
				.orElse(jour);
	}

	private static BigDecimal total(List<LigneSupport> lignes) {
		return Arrondi.euros(lignes.stream().map(LigneSupport::valeurActuelle).reduce(BigDecimal.ZERO, BigDecimal::add));
	}

	/** Lignes du contrat : le fonds en euros d'abord, puis les unités de compte par nom ; parts du contrat en %. */
	private List<LigneSupport> lignes(String numeroContrat, LocalDate jour) {
		Map<LocalDate, Map<String, BigDecimal>> partsAu = new HashMap<>();
		List<LigneSupport> lignes = new ArrayList<>();
		for (PositionContrat position : registre.positions(numeroContrat)) {
			lignes.add(position.nombreParts() == null ? fondsEuros(position)
					: uniteDeCompte(numeroContrat, position, jour, partsAu));
		}
		lignes.sort(Comparator.comparing((LigneSupport l) -> !l.fondsEuros()).thenComparing(LigneSupport::nom));
		BigDecimal total = total(lignes);
		return lignes.stream().map(l -> avecPart(l, total)).toList();
	}

	private static LigneSupport fondsEuros(PositionContrat position) {
		BigDecimal solde = Arrondi.euros(position.montant());
		return new LigneSupport(position.codeSupport(), NOM_FONDS_EUROS, true, false, null, null, solde, null, null,
				solde, null, null, null, null, null, null);
	}

	private LigneSupport uniteDeCompte(String numeroContrat, PositionContrat position, LocalDate jour,
			Map<LocalDate, Map<String, BigDecimal>> partsAu) {
		String isin = position.codeSupport();
		Optional<SupportUc> support = catalogue.support(isin);
		BigDecimal parts = position.nombreParts();
		BigDecimal investi = Arrondi.euros(position.montant());
		Optional<ValeurLiquidative> derniere = catalogue.derniereValeurLiquidative(isin, jour);
		if (derniere.isEmpty()) {
			// Aucune VL connue (support jamais coté depuis l'achat) : la valeur reste la somme investie, sans gain.
			return new LigneSupport(isin, support.map(SupportUc::nom).orElse(isin), false,
					support.map(SupportUc::retire).orElse(false), parts, Arrondi.euros(position.prixMoyen()), investi,
					null, null, investi, null, null, null, null, null, null);
		}
		ValeurLiquidative vl = derniere.get();
		BigDecimal valeur = Arrondi.euros(parts.multiply(vl.valeur()));
		BigDecimal gain = valeur.subtract(investi);
		// CU-541 (PO 04/12/2026) : gain en % sur les montants exacts, arrondi seulement à la fin ; gain en € au centime.
		BigDecimal investiExact = position.montant();
		BigDecimal gainPct = investiExact.signum() > 0
				? pourcentage(parts.multiply(vl.valeur()).subtract(investiExact), investiExact)
				: null;
		Optional<ValeurLiquidative> precedente = catalogue.derniereValeurLiquidative(isin, vl.dateVl().minusDays(1));
		BigDecimal variation = precedente.map(p -> pourcentage(vl.valeur().subtract(p.valeur()), p.valeur()))
				.orElse(null);
		BigDecimal gainDuJour = precedente.map(p -> Arrondi.euros(partsAu
				.computeIfAbsent(p.dateVl(), d -> parts(numeroContrat, d)).getOrDefault(isin, BigDecimal.ZERO)
				.multiply(vl.valeur().subtract(p.valeur())))).orElse(null);
		return new LigneSupport(isin, support.map(SupportUc::nom).orElse(isin), false,
				support.map(SupportUc::retire).orElse(false), parts, Arrondi.euros(position.prixMoyen()), investi,
				vl.valeur(), vl.dateVl(), valeur, gain, gainPct,
				variation, precedente.map(ValeurLiquidative::dateVl).orElse(null), gainDuJour, null);
	}

	/** Parts détenues par support à une date (S3 : les achats postérieurs ne créent pas de gain du jour). */
	private Map<String, BigDecimal> parts(String numeroContrat, LocalDate date) {
		Map<String, BigDecimal> parts = new HashMap<>();
		for (PositionContrat p : registre.positionsAu(numeroContrat, date)) {
			if (p.nombreParts() != null) {
				parts.put(p.codeSupport(), p.nombreParts());
			}
		}
		return parts;
	}

	private static LigneSupport avecPart(LigneSupport l, BigDecimal total) {
		BigDecimal part = total.signum() > 0 ? pourcentage(l.valeurActuelle(), total) : BigDecimal.ZERO.setScale(2);
		return new LigneSupport(l.codeSupport(), l.nom(), l.fondsEuros(), l.retire(), l.nombreParts(), l.prixMoyen(),
				l.sommeInvestie(), l.valeurLiquidative(), l.dateVl(), l.valeurActuelle(), l.gain(), l.gainPct(),
				l.variationPct(), l.variationDepuis(), l.gainDuJour(), part);
	}

	/** valeur ÷ base × 100, au centième. */
	static BigDecimal pourcentage(BigDecimal valeur, BigDecimal base) {
		return valeur.multiply(CENT).divide(base, MathContext.DECIMAL64).setScale(2, Arrondi.MODE);
	}

	private String nom(String codeSupport) {
		return FondsEuros.est(codeSupport) ? NOM_FONDS_EUROS
				: catalogue.support(codeSupport).map(SupportUc::nom).orElse(codeSupport);
	}

	/**
	 * S6 : taux du contrat selon son mode. Libre : unités de compte et fonds en euros ; pilotée : plus le surcoût de
	 * gestion pilotée ; sous mandat : le taux tout compris. Taux non renseigné, ou contrat sans taux : rien.
	 */
	private List<Frais> frais(String numeroContrat, ModeGestion mode) {
		List<TypeFrais> types = switch (mode) {
			case LIBRE -> List.of(TypeFrais.UNITES_DE_COMPTE, TypeFrais.FONDS_EUROS);
			case PILOTEE -> List.of(TypeFrais.UNITES_DE_COMPTE, TypeFrais.FONDS_EUROS, TypeFrais.GESTION_PILOTEE);
			case MANDAT -> List.of(TypeFrais.MANDAT);
		};
		List<TauxContrat> lignes;
		try {
			lignes = taux.lire(numeroContrat);
		} catch (TauxDuContrat.TauxNonEnregistres absents) {
			return List.of();
		}
		return types.stream()
				.flatMap(t -> lignes.stream().filter(l -> l.getTypeFrais() == t && l.getTauxPct() != null)
						.map(l -> new Frais(t, l.getTauxPct())))
				.toList();
	}

}
