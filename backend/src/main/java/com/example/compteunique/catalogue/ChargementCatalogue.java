package com.example.compteunique.catalogue;

import java.time.LocalDate;
import java.time.Month;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.event.Level;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.catalogue.JournalBatch.Declenchement;
import com.example.compteunique.catalogue.JournalBatch.Statut;
import com.example.compteunique.catalogue.LecteurCatalogue.FichierIllisible;
import com.example.compteunique.catalogue.LecteurCatalogue.Lecture;
import com.example.compteunique.catalogue.LecteurCatalogue.LigneCatalogue;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.evenements.ConfigurationKafka.Topic;
import com.example.compteunique.evenements.Evenements;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;

/**
 * CU-381 (TECH-13) : chargement du catalogue des unités de compte et des valeurs liquidatives, pour la date métier
 * (TECH-12). Fichier absent ou illisible : rien n'est modifié, le journal passe en échec et l'équipe est alertée. Sinon,
 * les lignes valides sont chargées, les autres rejetées avec leur motif, et un seul événement « catalogue mis à jour »
 * est enregistré.
 * <p>
 * TECH-18 (décisions PO du 16/12/2026) :
 * <ul>
 * <li>Un échec ne compte plus comme « déjà fait » : nouvel essai automatique toutes les 15 minutes jusqu'à 11 h. Une
 * alerte au premier échec automatique du jour, une alerte finale si rien n'est chargé à 11 h, une information de
 * reprise au premier succès après un échec. Après 11 h, une seule tentative si aucune n'a eu lieu ce jour-là.</li>
 * <li>Au premier succès du jour, les jours ouvrés précédents sans chargement réussi (5 au plus) sont rattrapés, du plus
 * ancien au plus récent : leurs valeurs liquidatives complètent l'historique et les supports inconnus sont créés, sans
 * modifier les supports existants ni publier d'événement. Seule la date du jour déclenche la chaîne.</li>
 * <li>Contrôles : aucune tentative à 3 h, rien chargé à 11 h, calendrier de l'année suivante vide en décembre.</li>
 * <li>Les jours ouvrés suivent le calendrier de la Bourse ({@link CalendrierBourse}).</li>
 * </ul>
 * Tentatives, relances et contrôles prennent le même verrou : jamais de double chargement ni de double alerte.
 */
@Service
@Loggable
public class ChargementCatalogue {

	private static final Logger log = LoggerFactory.getLogger(ChargementCatalogue.class);

	static final Pattern NOM_FICHIER = Pattern.compile("catalogue_uc_(\\d{4}-\\d{2}-\\d{2})\\.csv");

	/** Taille maximale d'un fichier déposé (le fichier de test fait 15 ko). */
	static final int TAILLE_MAX = 5_000_000;

	static final String ORIGINE_ALERTE = "Batch catalogue";
	static final String ORIGINE_CALENDRIER = "Calendrier des jours non ouvrés";
	private static final String METHODE_CONTROLER = "ChargementCatalogue.controler";
	private static final String CATALOGUE_DU = "Catalogue du ";

	static final String FICHIER_ABSENT = "FICHIER_ABSENT";
	static final String FICHIER_ILLISIBLE = "FICHIER_ILLISIBLE";
	static final String RATTRAPAGE = "RATTRAPAGE";
	static final String HEURE_LIMITE = "HEURE_LIMITE";
	static final String NON_LANCE = "NON_LANCE";
	static final String REPRISE = "REPRISE";
	static final String CALENDRIER_INCOMPLET = "CALENDRIER_INCOMPLET";

	/** Les tentatives de chargement du jour : automatiques ou manuelles (pas les rattrapages ni les contrôles). */
	private static final List<Declenchement> TENTATIVES = List.of(Declenchement.AUTOMATIQUE, Declenchement.MANUEL);

	private static final DateTimeFormatter JJ_MM = DateTimeFormatter.ofPattern("dd/MM");

	private final SupportRepository supports;
	private final HistoriqueVlRepository historique;
	private final FichierDeposeRepository fichiers;
	private final JournalBatchRepository journaux;
	private final EvenementCatalogueRepository evenements;
	private final DateMetier dateMetier;
	private final Evenements kafka;
	private final AlertesEquipe alertes;
	private final CalendrierBourse calendrier;
	private final ReglagesBatch reglages;

	public ChargementCatalogue(SupportRepository supports, HistoriqueVlRepository historique,
			FichierDeposeRepository fichiers, JournalBatchRepository journaux, EvenementCatalogueRepository evenements,
			DateMetier dateMetier, Evenements kafka, AlertesEquipe alertes, CalendrierBourse calendrier,
			ReglagesBatch reglages) {
		this.supports = supports;
		this.historique = historique;
		this.fichiers = fichiers;
		this.journaux = journaux;
		this.evenements = evenements;
		this.dateMetier = dateMetier;
		this.kafka = kafka;
		this.alertes = alertes;
		this.calendrier = calendrier;
		this.reglages = reglages;
	}

	/** Vrai si un chargement a réussi pour ce jour métier (automatique, manuel ou rattrapage). */
	@Transactional(readOnly = true)
	public boolean dejaCharge(LocalDate jour) {
		return journaux.existsByDateMetierAndStatut(jour, Statut.TERMINE);
	}

	/**
	 * Faut-il tenter le chargement automatique maintenant ? Un jour ouvré, dès l'heure du batch, tant que rien n'est
	 * chargé : la première tentative du jour à toute heure (même après l'heure limite, décision PO D3), puis un nouvel
	 * essai à chaque délai de relance, avant l'heure limite seulement. Revérifié sous verrou par {@link #lancer}.
	 */
	@Transactional(readOnly = true)
	public boolean aTenter(ZonedDateTime maintenant) {
		LocalDate jour = maintenant.toLocalDate();
		if (maintenant.getHour() < reglages.heure() || !calendrier.estOuvre(jour) || dejaCharge(jour)
				|| journaux.existsByDateMetierAndStatut(jour, Statut.NON_CHARGE)) {
			return false;
		}
		Optional<JournalBatch> derniere = journaux.findFirstByDateMetierAndDeclenchementInOrderByIdDesc(jour,
				TENTATIVES);
		if (derniere.isEmpty()) {
			return true;
		}
		return avantLimite(maintenant) && !maintenant.toOffsetDateTime()
				.isBefore(derniere.get().getDebut().plusMinutes(reglages.relanceMinutes()));
	}

	/**
	 * Exécute le batch pour la date métier du jour. Automatique : seulement si {@link #aTenter} (rien sinon, résultat
	 * null). Manuel (page de test) : autant de fois que voulu ; rejouer le même fichier ne change rien.
	 */
	@Transactional
	@LogMetier(message = "catalogue chargé", messageEchec = "chargement du catalogue en échec")
	public JournalBatch lancer(Declenchement declenchement) {
		journaux.verrouiller();
		ZonedDateTime maintenant = dateMetier.maintenant();
		OffsetDateTime debut = maintenant.toOffsetDateTime();
		LocalDate jour = maintenant.toLocalDate();
		Activite.date(jour);
		if (!calendrier.estOuvre(jour)) {
			throw new JourNonOuvre();
		}
		if (declenchement == Declenchement.AUTOMATIQUE && !aTenter(maintenant)) {
			Activite.sansLigne(); // déjà chargé, ou trop tôt pour un nouvel essai
			return null;
		}
		boolean premierSucces = !dejaCharge(jour);
		boolean apresEchec = journaux.existsByDateMetierAndStatut(jour, Statut.ECHEC);
		JournalBatch journal = new JournalBatch(jour, declenchement, nomFichier(jour), debut);
		Lecture lecture;
		try {
			lecture = lire(jour);
		} catch (FichierIndisponible indisponible) {
			Activite.refus("chargement du catalogue en échec", indisponible.motifCode);
			return echec(journal, indisponible, maintenant);
		}
		if (premierSucces) {
			rattraper(jour, debut);
		}
		JournalBatch charge = charger(journal, lecture, debut);
		if (premierSucces && apresEchec) {
			alertes.signaler(ORIGINE_ALERTE, CATALOGUE_DU + JJ_MM.format(jour)
					+ " chargé après un échec : la chaîne de nuit reprend (exécution des ordres, positions).");
			Activite.etapeNuit("ChargementCatalogue.lancer", Level.INFO, "catalogue chargé après un échec", jour,
					REPRISE);
		}
		return charge;
	}

	/**
	 * TECH-18 : contrôles de la chaîne de nuit, à chaque vérification du batch, après la tentative de chargement. Une
	 * seule alerte par jour et par contrôle, gardée dans le journal du batch (ligne CONTROLE) :
	 * <ul>
	 * <li>un jour ouvré, à l'heure de contrôle (3 h), aucune tentative : « batch catalogue non lancé » ;</li>
	 * <li>un jour ouvré, à l'heure limite (11 h), des tentatives mais rien de chargé : alerte finale ;</li>
	 * <li>en décembre, le calendrier ne contient aucun jour non ouvré pour l'année suivante.</li>
	 * </ul>
	 */
	@Transactional
	public void controler() {
		journaux.verrouiller();
		ZonedDateTime maintenant = dateMetier.maintenant();
		LocalDate jour = maintenant.toLocalDate();
		controlerCalendrier(jour);
		if (!calendrier.estOuvre(jour)) {
			return;
		}
		boolean tente = journaux.existsByDateMetierAndDeclenchementIn(jour, TENTATIVES);
		if (maintenant.getHour() >= reglages.heureControle() && !tente
				&& !journaux.existsByDateMetierAndStatut(jour, Statut.NON_LANCE)) {
			String message = "Batch catalogue non lancé le " + JJ_MM.format(jour) + " : aucune tentative de chargement à "
					+ reglages.heureControle() + " h.";
			journaux.save(JournalBatch.controle(jour, Statut.NON_LANCE, NON_LANCE, message,
					maintenant.toOffsetDateTime()));
			alertes.signaler(ORIGINE_ALERTE, message);
			Activite.etapeNuit(METHODE_CONTROLER, Level.ERROR, "batch catalogue non lancé", jour,
					NON_LANCE);
		}
		if (!avantLimite(maintenant) && tente && !dejaCharge(jour)
				&& !journaux.existsByDateMetierAndStatut(jour, Statut.NON_CHARGE)) {
			String message = CATALOGUE_DU + JJ_MM.format(jour)
					+ " non chargé : ordres reportés au prochain jour ouvré, relance manuelle possible.";
			journaux.save(JournalBatch.controle(jour, Statut.NON_CHARGE, HEURE_LIMITE, message,
					maintenant.toOffsetDateTime()));
			alertes.signaler(ORIGINE_ALERTE, message);
			Activite.etapeNuit(METHODE_CONTROLER, Level.ERROR,
					"catalogue non chargé à l'heure limite", jour, HEURE_LIMITE);
		}
	}

	/** Décision PO du 16/12/2026 : chaque 1er décembre (ou au premier contrôle de décembre), une alerte par année. */
	private void controlerCalendrier(LocalDate jour) {
		int anneeSuivante = jour.getYear() + 1;
		if (Month.DECEMBER.equals(jour.getMonth()) && calendrier.anneeVide(anneeSuivante)
				&& alertes.signalerUneFois(ORIGINE_CALENDRIER,
						"Calendrier des jours non ouvrés de " + anneeSuivante + " à compléter")) {
			Activite.etapeNuit(METHODE_CONTROLER, Level.WARN,
					"calendrier des jours non ouvrés à compléter", jour, CALENDRIER_INCOMPLET);
		}
	}

	private boolean avantLimite(ZonedDateTime maintenant) {
		return maintenant.getHour() < reglages.heureLimite();
	}

	private static String nomFichier(LocalDate jour) {
		return "catalogue_uc_" + jour + ".csv";
	}

	/** Dernier fichier déposé pour ce jour, lu ; absent ou illisible : {@link FichierIndisponible}. */
	private Lecture lire(LocalDate jour) {
		var fichier = fichiers.findFirstByDateFichierOrderByIdDesc(jour);
		if (fichier.isEmpty()) {
			throw new FichierIndisponible(FICHIER_ABSENT, "Fichier absent : " + nomFichier(jour), "fichier absent");
		}
		try {
			return LecteurCatalogue.lire(fichier.get().getContenu(), jour);
		} catch (FichierIllisible illisible) {
			throw new FichierIndisponible(FICHIER_ILLISIBLE, "Fichier illisible : " + illisible.getMessage(),
					"fichier illisible");
		}
	}

	private JournalBatch charger(JournalBatch journal, Lecture lecture, OffsetDateTime le) {
		Map<String, Support> existants = existants(lecture);
		int ajoutes = 0;
		int modifies = 0;
		int retires = 0;
		for (LigneCatalogue ligne : lecture.lignes()) {
			Support support = existants.get(ligne.codeIsin());
			if (support == null) {
				support = supports.save(new Support(ligne, le));
				ajoutes++;
			} else {
				boolean etaitActif = support.estActif();
				if (support.mettreAJour(ligne, le)) {
					if (etaitActif && !support.estActif()) {
						retires++;
						// CU-383 : seul un passage actif → retire publie l'événement, clé = code ISIN. Un support déjà
						// retiré au premier chargement n'a jamais été proposé : rien à signaler aux autres modules.
						kafka.enregistrer(Topic.CATALOGUE, "SupportRetire", support.getCodeIsin(),
								Map.of("codeIsin", support.getCodeIsin(), "nom", support.getNom()));
					} else {
						modifies++;
					}
				}
			}
			ajouterVl(support, ligne, journal);
		}
		journal.terminer(ajoutes, modifies, retires, rejets(lecture), dateMetier.maintenant().toOffsetDateTime());
		Activite.nombre(lecture.lignes().size());
		Activite.toujoursVisible(); // « catalogue chargé » : info même avec LOG_LEVEL=warn (règle Grafana de 3 h)
		Activite.rejetes(journal.getRejetees());
		JournalBatch enregistre = journaux.save(journal);
		evenements.save(new EvenementCatalogue(enregistre));
		// CU-382 : publié dans le topic catalogue, clé = date métier (événement de fin de traitement).
		kafka.enregistrer(Topic.CATALOGUE, "CatalogueMisAJour", enregistre.getDateMetier().toString(),
				Map.of("ajoutes", enregistre.getAjoutes(), "modifies", enregistre.getModifies(), "retires",
						enregistre.getRetires(), "rejetees", enregistre.getRejetees()));
		return enregistre;
	}

	/**
	 * TECH-18 (décision PO D5) : rattrapage des jours ouvrés précédents sans chargement réussi, du plus ancien au plus
	 * récent. Un fichier absent ou illisible ne bloque pas le chargement du jour : une alerte liste les jours non
	 * rattrapés, une seule fois par jour manqué.
	 */
	private void rattraper(LocalDate jour, OffsetDateTime le) {
		List<String> nonRattrapes = new ArrayList<>();
		for (LocalDate manque : calendrier.joursOuvresPrecedents(jour, reglages.rattrapageJours())) {
			if (dejaCharge(manque)) {
				continue;
			}
			JournalBatch journal = new JournalBatch(manque, Declenchement.RATTRAPAGE, nomFichier(manque), le);
			try {
				completerHistorique(journal, lire(manque));
				Activite.etapeNuit("ChargementCatalogue.rattraper", Level.INFO, "catalogue rattrapé", manque,
						RATTRAPAGE);
			} catch (FichierIndisponible indisponible) {
				if (!journaux.existsByDateMetierAndDeclenchementAndStatut(manque, Declenchement.RATTRAPAGE,
						Statut.ECHEC)) {
					journal.echouer(indisponible.motifCode, indisponible.texteJournal, le);
					journaux.save(journal);
					nonRattrapes.add(JJ_MM.format(manque));
					Activite.etapeNuit("ChargementCatalogue.rattraper", Level.WARN, "catalogue non rattrapé", manque,
							indisponible.motifCode);
				}
			}
		}
		if (!nonRattrapes.isEmpty()) {
			alertes.signaler(ORIGINE_ALERTE, "Jours non rattrapés (fichier absent ou illisible) : "
					+ String.join(", ", nonRattrapes) + ". Le chargement du jour continue.");
		}
	}

	/** Rattrapage : seulement l'historique des VL (et les supports encore inconnus), sans événement. */
	private void completerHistorique(JournalBatch journal, Lecture lecture) {
		Map<String, Support> existants = existants(lecture);
		int ajoutes = 0;
		for (LigneCatalogue ligne : lecture.lignes()) {
			Support support = existants.get(ligne.codeIsin());
			if (support == null) {
				support = supports.save(new Support(ligne, journal.getDebut()));
				existants.put(ligne.codeIsin(), support);
				ajoutes++;
			}
			ajouterVl(support, ligne, journal);
		}
		journal.terminer(ajoutes, 0, 0, rejets(lecture), dateMetier.maintenant().toOffsetDateTime());
		journal.motif(RATTRAPAGE);
		journaux.save(journal);
	}

	private Map<String, Support> existants(Lecture lecture) {
		return supports.findByCodeIsinIn(lecture.lignes().stream().map(LigneCatalogue::codeIsin).toList())
				.stream()
				.collect(Collectors.toMap(Support::getCodeIsin, Function.identity()));
	}

	private void ajouterVl(Support support, LigneCatalogue ligne, JournalBatch journal) {
		if (!historique.existsBySupportAndDateVl(support, ligne.dateVl())) {
			historique.save(new HistoriqueVl(support, ligne.valeurLiquidative(), ligne.dateVl(),
					journal.getNomFichier()));
		}
	}

	private static List<LigneRejetee> rejets(Lecture lecture) {
		return lecture.rejets().stream()
				.map(rejet -> new LigneRejetee(rejet.numeroLigne(), rejet.codeIsin(), rejet.motif()))
				.toList();
	}

	/**
	 * Échec d'une tentative : rien n'est modifié, la tentative reste au journal. Manuelle : alerte comme avant
	 * TECH-18. Automatique : une alerte au premier échec du jour (nouvel essai prévu) ; après l'heure limite,
	 * l'alerte finale part du contrôle, dans la même minute.
	 */
	private JournalBatch echec(JournalBatch journal, FichierIndisponible indisponible, ZonedDateTime maintenant) {
		LocalDate jour = journal.getDateMetier();
		boolean premierEchecAutomatique = !journaux.existsByDateMetierAndDeclenchementAndStatut(jour,
				Declenchement.AUTOMATIQUE, Statut.ECHEC);
		journal.echouer(indisponible.motifCode, indisponible.texteJournal, dateMetier.maintenant().toOffsetDateTime());
		JournalBatch enregistre = journaux.save(journal);
		if (journal.getDeclenchement() == Declenchement.MANUEL) {
			MDC.put("layer", "service");
			try {
				// Alerte de l'équipe (Grafana « Logs métier ») : texte fixe, jamais de donnée.
				log.error("chargement du catalogue en echec : catalogue conserve, ordres sans VL du jour reportes");
			} finally {
				MDC.remove("layer");
			}
			// CU-382 : alerte de l'équipe par le mécanisme commun (e-mail à ALERTE_EQUIPE_EMAIL et journal des alertes).
			alertes.signaler(ORIGINE_ALERTE, "Batch catalogue en échec : " + indisponible.causeAlerte);
		} else if (premierEchecAutomatique && avantLimite(maintenant)) {
			alertes.signaler(ORIGINE_ALERTE, CATALOGUE_DU + JJ_MM.format(jour) + " : " + indisponible.causeAlerte
					+ ", nouvel essai toutes les " + reglages.relanceMinutes() + " minutes jusqu'à "
					+ reglages.heureLimite() + " h.");
		}
		return enregistre;
	}

	/** Dépôt d'un fichier par la page de test ; sa date est lue dans son nom (catalogue_uc_AAAA-MM-JJ.csv). */
	@Transactional
	public FichierDepose deposer(String nomFichier, String contenu) {
		String nom = nomFichier == null ? "" : nomFichier.trim();
		Matcher correspondance = NOM_FICHIER.matcher(nom);
		if (!correspondance.matches()) {
			throw new DepotInvalide("Le fichier doit s'appeler catalogue_uc_AAAA-MM-JJ.csv.");
		}
		LocalDate date;
		try {
			date = LocalDate.parse(correspondance.group(1));
		} catch (DateTimeParseException e) {
			throw new DepotInvalide("La date du nom de fichier n'existe pas.");
		}
		if (contenu == null || contenu.isBlank()) {
			throw new DepotInvalide("Le fichier est vide.");
		}
		if (contenu.length() > TAILLE_MAX) {
			throw new DepotInvalide("Le fichier est trop volumineux (5 Mo au plus).");
		}
		return fichiers.save(new FichierDepose(nom, date, contenu, dateMetier.maintenant().toOffsetDateTime()));
	}

	/**
	 * CU-377, environnements de test uniquement (seule la page /test/execution l'appelle) : publie « catalogue mis à
	 * jour » pour la date métier du jour, sans charger de fichier, pour lancer la chaîne de nuit.
	 */
	@Transactional
	public void publierMisAJour() {
		kafka.enregistrer(Topic.CATALOGUE, "CatalogueMisAJour", dateMetier.aujourdhui().toString(),
				Map.of("ajoutes", 0, "modifies", 0, "retires", 0, "rejetees", 0));
	}

	/**
	 * CU-383 / CU-412, environnements de test uniquement (seule la page de test l'appelle, absente en preprod et
	 * prod) : efface les supports et leurs valeurs liquidatives pour recharger un fichier de référence. Le journal du
	 * batch, les fichiers déposés et les événements sont gardés pour la traçabilité.
	 */
	@Transactional
	public void vider() {
		historique.deleteAllInBatch();
		supports.deleteAllInBatch();
	}

	@Transactional(readOnly = true)
	public List<FichierDepose> fichiersDeposes() {
		return fichiers.findTop20ByOrderByIdDesc();
	}

	@Transactional(readOnly = true)
	public List<JournalBatch> journal() {
		return journaux.findTop20ByOrderByIdDesc();
	}

	/** Fichier du jour absent ou illisible : motif (code), message du journal, cause courte de l'alerte. */
	private static final class FichierIndisponible extends RuntimeException {

		private final String motifCode;
		private final String texteJournal;
		private final String causeAlerte;

		FichierIndisponible(String motifCode, String texteJournal, String causeAlerte) {
			super(texteJournal, null, false, false);
			this.motifCode = motifCode;
			this.texteJournal = texteJournal;
			this.causeAlerte = causeAlerte;
		}

	}

	/** Lancement demandé un jour non ouvré (week-end ou jour du calendrier) : le batch ne s'exécute pas. */
	public static class JourNonOuvre extends RuntimeException {

		JourNonOuvre() {
			super("La date métier n'est pas un jour ouvré : le batch ne s'exécute pas.");
		}

	}

	/** Dépôt d'un fichier mal nommé, vide ou trop volumineux. */
	public static class DepotInvalide extends RuntimeException {

		DepotInvalide(String message) {
			super(message);
		}

	}

}
