package com.example.compteunique.clausedeces;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.CodesSms;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.documents.MesDocuments;
import com.example.compteunique.documents.NouveauDocument;
import com.example.compteunique.documents.TypeDocument;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeDeGestion.ContratOuvert;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;

/**
 * CU-343 (AV-14) et CU-620 (PER-33) : bénéficiaires en cas de décès d'un contrat signé (module clausedeces, ADR-001).
 * <ul>
 * <li>La clause en vigueur le reste jusqu'au bon code SMS ; la nouvelle version, la fin de l'ancienne et le document
 * sont alors enregistrés dans une seule transaction.</li>
 * <li>Mêmes règles de code que le versement libre : 5 minutes, 3 codes faux = 30 minutes de blocage, sur les clauses de
 * tous les contrats de la cliente ; chaque envoi et chaque saisie laisse une preuve, jamais le code.</li>
 * <li>Demande abandonnée ou bloquée : les personnes saisies, jamais signées, sont effacées.</li>
 * <li>Clause acceptée par un bénéficiaire : consultable, non modifiable (revérifié à la signature).</li>
 * <li>Aucun message n'est envoyé aux bénéficiaires ; aucun nom ni date de naissance dans les logs.</li>
 * </ul>
 */
@Service
@Loggable
public class ClausesDeces {

	public static final String INTERRUPTEUR = "beneficiaires-deces";
	static final Duration BLOCAGE = Duration.ofMinutes(30);
	/** Demande quittée avant tout code : abandonnée 30 minutes après sa création, comme le versement libre. */
	static final Duration SANS_CODE = Duration.ofMinutes(30);

	static final String INDISPONIBLE = "La modification de vos bénéficiaires en cas de décès sera bientôt disponible.";
	static final String CONTRAT_INACCESSIBLE = "Ce contrat n'est pas accessible.";
	static final String DEMANDE_INCOMPLETE = "Demande incomplète : recommencez votre saisie.";
	static final String INCONNUE = "Cette modification est introuvable : recommencez votre saisie.";
	static final String IDENTIQUE = "Cette clause est déjà celle de votre contrat : il n'y a rien à signer.";
	static final String ACCEPTEE = "Un bénéficiaire a accepté cette clause : elle ne peut plus être modifiée sans son "
			+ "accord. Contactez votre service client.";
	static final String CHANGEE = "La clause de votre contrat a changé depuis son affichage : voici la clause à jour. "
			+ "Rien n'a été modifié.";
	static final String CODE_REQUIS = "Demandez un code pour signer.";
	static final String ABANDON = "Code expiré sans signature : votre clause n'a pas été modifiée. Vérifiez votre saisie "
			+ "et recommencez.";
	static final String CODE_INCORRECT = "Code incorrect : vérifiez-le ou demandez un nouveau code.";
	static final String BLOQUE = "Trois codes erronés : la signature est bloquée jusqu'à %s.";
	static final String AUCUN_BENEFICIAIRE = "Aucun bénéficiaire désigné : le capital entrera dans votre succession";

	private static final Map<String, String> MOTIFS = Stream.concat(Clause.MOTIFS.entrySet().stream(),
			Map.ofEntries(Map.entry(INDISPONIBLE, "FONCTION_INDISPONIBLE"),
					Map.entry(CONTRAT_INACCESSIBLE, "CONTRAT_INACCESSIBLE"),
					Map.entry(DEMANDE_INCOMPLETE, "DEMANDE_INCOMPLETE"), Map.entry(INCONNUE, "DEMANDE_INCONNUE"),
					Map.entry(IDENTIQUE, "CLAUSE_IDENTIQUE"), Map.entry(ACCEPTEE, "CLAUSE_ACCEPTEE"),
					Map.entry(CHANGEE, "CLAUSE_CHANGEE"), Map.entry(CODE_REQUIS, "CODE_NON_DEMANDE"),
					Map.entry(ABANDON, "CODE_EXPIRE"), Map.entry(CODE_INCORRECT, "CODE_SMS_FAUX")).entrySet().stream())
			.collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));

	private static final Map<Produit, String> NOMS = Map.of(Produit.PER, "PER", Produit.AV, "Assurance vie");
	private static final DateTimeFormatter HEURE = DateTimeFormatter.ofPattern("H 'h' mm", Locale.FRENCH);
	private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy");

	public record BeneficiaireVue(String nom, String prenom, LocalDate dateNaissance, BigDecimal quotePartPct,
			boolean accepte) {
	}

	/** Une version signée ; texte : clause standard ; fin vide : clause en vigueur. */
	public record ClauseVue(int version, TypeClause type, String texte, List<BeneficiaireVue> beneficiaires,
			OffsetDateTime debut, OffsetDateTime fin) {
	}

	/** Page du contrat ; nonModifiable et serviceClient : remplis si un bénéficiaire a accepté. */
	public record Consultation(String numeroContrat, Produit produit, ClauseVue enVigueur, List<ClauseVue> historique,
			String nonModifiable, String serviceClient, ClauseStandard clauseStandard) {
	}

	/** Saisie ; versionVue : version de la clause affichée à la cliente. */
	public record Demande(UUID id, String numeroContrat, Integer versionVue, TypeClause type,
			List<Beneficiaire> beneficiaires) {
	}

	/** Récapitulatif (à signer) ou confirmation (signée). */
	public record Vue(UUID id, String numeroContrat, TypeClause type, String texte, List<Beneficiaire> beneficiaires,
			DemandeClause.Statut statut, OffsetDateTime codeEnvoyeLe, OffsetDateTime signeLe) {
	}

	private final Fonctionnalites fonctionnalites;
	private final CompteService comptes;
	private final DossierRepository dossiers;
	private final ModeDeGestion gestion;
	private final ClausesContrat contrats;
	private final ClauseSigneeRepository clauses;
	private final DemandeClauseRepository demandes;
	private final SignatureClauseRepository signatures;
	private final MesDocuments documents;
	private final CodesSms codes;
	private final DateMetier dateMetier;
	private final String serviceClient;

	@SuppressWarnings("java:S107") // un service de module qui appelle plusieurs fonctions publiques (ADR-001)
	public ClausesDeces(Fonctionnalites fonctionnalites, CompteService comptes, DossierRepository dossiers,
			ModeDeGestion gestion, ClausesContrat contrats, ClauseSigneeRepository clauses,
			DemandeClauseRepository demandes, SignatureClauseRepository signatures, MesDocuments documents,
			CodesSms codes, DateMetier dateMetier, @Value("${app.conseiller.coordonnees}") String serviceClient) {
		this.fonctionnalites = fonctionnalites;
		this.comptes = comptes;
		this.dossiers = dossiers;
		this.gestion = gestion;
		this.contrats = contrats;
		this.clauses = clauses;
		this.demandes = demandes;
		this.signatures = signatures;
		this.documents = documents;
		this.codes = codes;
		this.dateMetier = dateMetier;
		this.serviceClient = serviceClient;
	}

	/** Clause en vigueur et historique d'un contrat de la cliente connectée. */
	@Transactional(readOnly = true)
	public Consultation consulter(String jetonSession, String numeroContrat) {
		exigerOuvert();
		ContratOuvert contrat = contrat(comptes.compteCourant(jetonSession), numeroContrat);
		List<ClauseSignee> versions = contrats.versions(contrat);
		ClauseSignee enVigueur = versions.getFirst();
		boolean acceptee = enVigueur.estAcceptee();
		return new Consultation(contrat.numeroContrat(), contrat.produit(), vue(enVigueur),
				versions.stream().skip(1).map(ClausesDeces::vue).toList(), acceptee ? ACCEPTEE : null,
				acceptee ? serviceClient : null, ClauseStandard.ACTUELLE);
	}

	/**
	 * Récapitulatif, après tous les contrôles : aucune clause n'est modifiée. Une nouvelle saisie remplace la précédente
	 * et annule le code envoyé ; une demande déjà signée est renvoyée telle quelle.
	 */
	@Transactional
	@LogMetier(message = "clause bénéficiaire saisie", messageEchec = "clause bénéficiaire refusée")
	public Vue saisir(String jetonSession, Demande demande) {
		Activite.sansLigne(); // l'action est la signature ; seul un refus a sa ligne (comme le versement)
		try {
			return saisirControle(jetonSession, demande);
		} catch (RuntimeException refus) {
			Activite.motifSiAbsent(motif(refus));
			throw refus;
		}
	}

	private Vue saisirControle(String jetonSession, Demande demande) {
		exigerOuvert();
		if (demande == null || demande.id() == null || demande.versionVue() == null) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, DEMANDE_INCOMPLETE);
		}
		Compte compte = comptes.compteCourant(jetonSession);
		Activite.cliente(compte.getCustomerId());
		ContratOuvert contrat = contrat(compte, demande.numeroContrat());
		Activite.contrat(contrat.numeroContrat());
		DemandeClause existante = demandes.verrouiller(demande.id()).orElse(null);
		if (existante != null) {
			exigerA(existante, compte);
			if (!existante.getNumeroContrat().equals(contrat.numeroContrat())) {
				throw new DemandeRefusee(HttpStatus.FORBIDDEN, CONTRAT_INACCESSIBLE);
			}
			if (existante.estSignee()) {
				return vue(existante);
			}
			if (existante.estAbandonnee()) {
				throw new DemandeRefusee(HttpStatus.GONE, ABANDON);
			}
		}
		ClauseSignee enVigueur = contrats.versions(contrat).getFirst();
		exigerModifiable(enVigueur, demande.versionVue());
		Clause clause = Clause.valider(demande.type(), demande.beneficiaires(), titulaire(compte),
				dateMetier.maintenant().toLocalDate());
		if (clause.memeQue(enVigueur.clause())) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, IDENTIQUE);
		}
		DemandeClause fiche = existante != null ? existante
				: new DemandeClause(demande.id(), compte.getCustomerId(), contrat.numeroContrat(), maintenant());
		fiche.saisir(clause, demande.versionVue());
		return vue(demandes.saveAndFlush(fiche));
	}

	/** Envoie un code de signature par SMS (nouveau code après un code erroné), sauf pendant un blocage. */
	@Transactional(noRollbackFor = DemandeRefusee.class)
	public Vue envoyerCode(String jetonSession, UUID id) {
		Compte compte = comptes.compteCourant(jetonSession);
		OffsetDateTime maintenant = maintenant();
		DemandeClause fiche = signable(compte, id, maintenant);
		if (!fiche.estSignee()) {
			exigerModifiableOuAbandonner(fiche, contrats.versions(contrat(compte, fiche.getNumeroContrat())).getFirst(),
					maintenant);
			fiche.codeEnvoye(codes.envoyer(compte, code -> "Hi-Tech Bank : votre code pour signer vos bénéficiaires en "
					+ "cas de décès est " + code + ". Il est valable 5 minutes."), maintenant);
			tracer(fiche, SignatureClause.Resultat.CODE_ENVOYE, maintenant);
		}
		return vue(fiche);
	}

	/**
	 * Signature : bon code dans les 5 minutes, puis acceptation et version revérifiées sous le verrou du contrat. Un refus
	 * et sa preuve sont enregistrés ; toute autre erreur annule tout. Déjà signée (double clic) : renvoyée telle quelle.
	 */
	@Transactional(noRollbackFor = DemandeRefusee.class)
	@LogMetier(message = "clause bénéficiaire signée", messageEchec = "clause bénéficiaire refusée")
	public Vue signer(String jetonSession, UUID id, String code) {
		try {
			return signerControle(jetonSession, id, code);
		} catch (RuntimeException refus) {
			Activite.motifSiAbsent(motif(refus));
			throw refus;
		}
	}

	private Vue signerControle(String jetonSession, UUID id, String code) {
		Compte compte = comptes.compteCourant(jetonSession);
		Activite.cliente(compte.getCustomerId());
		OffsetDateTime maintenant = maintenant();
		DemandeClause fiche = signable(compte, id, maintenant);
		Activite.contrat(fiche.getNumeroContrat());
		if (fiche.estSignee()) {
			Activite.sansLigne(); // double clic : la ligne de la signature est déjà écrite
			return vue(fiche);
		}
		exigerCodeCorrect(fiche, code, maintenant);
		ContratOuvert contrat = contrat(compte, fiche.getNumeroContrat());
		Activite.produit(contrat.produit());
		ClauseSignee ancienne = contrats.verrouillerEnVigueur(contrat);
		exigerModifiableOuAbandonner(fiche, ancienne, maintenant);
		ancienne.terminer(maintenant);
		clauses.saveAndFlush(ancienne); // la base n'accepte qu'une clause en vigueur par contrat
		Clause clause = fiche.clause();
		int version = ancienne.getVersion() + 1;
		clauses.save(new ClauseSignee(contrat.numeroContrat(), compte.getCustomerId(), version, clause, maintenant));
		documents.conserver(compte.getCustomerId(), new NouveauDocument(TypeDocument.CLAUSE_BENEFICIAIRES_DECES,
				"Bénéficiaires en cas de décès, contrat " + contrat.numeroContrat(), String.valueOf(version),
				texteDocument(contrat, version, clause, maintenant), maintenant, null));
		fiche.signer(maintenant);
		return vue(fiche);
	}

	/** Demande signée, ou à signer : ni bloquée, ni abandonnée, ni code expiré (alors abandonnée, avec sa preuve). */
	private DemandeClause signable(Compte compte, UUID id, OffsetDateTime maintenant) {
		exigerOuvert();
		DemandeClause fiche = demandes.verrouiller(id)
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.NOT_FOUND, INCONNUE));
		exigerA(fiche, compte);
		if (fiche.estSignee()) {
			return fiche;
		}
		demandes.blocageEnCours(fiche.getCustomerId(), maintenant).ifPresent(jusquAu -> {
			throw bloque(jusquAu);
		});
		if (fiche.estAbandonnee()) {
			throw new DemandeRefusee(HttpStatus.GONE, ABANDON);
		}
		if (fiche.getCodeEnvoyeLe() != null && maintenant.isAfter(fiche.getCodeEnvoyeLe().plus(CodesSms.VALIDITE))) {
			throw expiree(fiche, maintenant);
		}
		return fiche;
	}

	private void exigerCodeCorrect(DemandeClause fiche, String code, OffsetDateTime maintenant) {
		if (fiche.getCodeHache() == null) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, CODE_REQUIS);
		}
		switch (CodesSms.controler(fiche.getCodeHache(), fiche.getCodeEnvoyeLe(), fiche.getCodesFaux(), code,
				maintenant)) {
			case CORRECT -> tracer(fiche, SignatureClause.Resultat.CORRECT, maintenant);
			case EXPIRE -> throw expiree(fiche, maintenant);
			case INCORRECT -> {
				fiche.codeFaux();
				tracer(fiche, SignatureClause.Resultat.INCORRECT, maintenant);
				throw new DemandeRefusee(HttpStatus.BAD_REQUEST, CODE_INCORRECT);
			}
			case INCORRECT_DERNIER -> {
				fiche.bloquer(maintenant, BLOCAGE);
				tracer(fiche, SignatureClause.Resultat.BLOQUE, maintenant);
				abandonner(fiche, maintenant);
				throw bloque(fiche.getBloqueJusquAu());
			}
		}
	}

	private DemandeRefusee expiree(DemandeClause fiche, OffsetDateTime maintenant) {
		tracer(fiche, SignatureClause.Resultat.EXPIRE, maintenant);
		abandonner(fiche, maintenant);
		return new DemandeRefusee(HttpStatus.GONE, ABANDON);
	}

	/** Refus définitif pour cette demande : la page réaffiche la clause à jour. */
	private static void exigerModifiable(ClauseSignee enVigueur, int versionVue) {
		if (enVigueur.estAcceptee()) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, ACCEPTEE, true);
		}
		if (enVigueur.getVersion() != versionVue) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, CHANGEE, true);
		}
	}

	private void exigerModifiableOuAbandonner(DemandeClause fiche, ClauseSignee enVigueur, OffsetDateTime maintenant) {
		try {
			exigerModifiable(enVigueur, fiche.getVersionVue());
		} catch (DemandeRefusee refus) {
			abandonner(fiche, maintenant);
			throw refus;
		}
	}

	/** Chaque minute : demandes au code expiré, ou sans code 30 minutes après leur création. */
	@Scheduled(fixedDelayString = "${app.clauses-deces.abandon-ms:60000}")
	@Transactional
	public int abandonnerLesCodesExpires() {
		OffsetDateTime maintenant = maintenant();
		List<DemandeClause> expirees = demandes.aAbandonner(maintenant.minus(CodesSms.VALIDITE),
				maintenant.minus(SANS_CODE));
		expirees.forEach(fiche -> abandonner(fiche, maintenant));
		return expirees.size();
	}

	private void abandonner(DemandeClause fiche, OffsetDateTime maintenant) {
		fiche.abandonner(maintenant);
		tracer(fiche, SignatureClause.Resultat.ABANDONNE, maintenant);
	}

	private void tracer(DemandeClause fiche, SignatureClause.Resultat resultat, OffsetDateTime le) {
		signatures.save(new SignatureClause(fiche.getId(), resultat, le));
	}

	/** CU-543 : motif lisible d'un refus (jamais de donnée personnelle) ; null pour une erreur technique. */
	static String motif(RuntimeException refus) {
		if (!(refus instanceof DemandeRefusee) || refus.getMessage() == null) {
			return null;
		}
		if (refus.getMessage().startsWith(BLOQUE.substring(0, BLOQUE.indexOf('%')))) {
			return "SIGNATURE_BLOQUEE";
		}
		return MOTIFS.getOrDefault(refus.getMessage(), "AUTRE");
	}

	private void exigerOuvert() {
		if (!Boolean.TRUE.equals(fonctionnalites.etats().get(INTERRUPTEUR))) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, INDISPONIBLE);
		}
	}

	private ContratOuvert contrat(Compte compte, String numeroContrat) {
		return gestion.contratOuvert(numeroContrat).filter(c -> c.customerId().equals(compte.getCustomerId()))
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.FORBIDDEN, CONTRAT_INACCESSIBLE));
	}

	private static void exigerA(DemandeClause fiche, Compte compte) {
		if (!fiche.getCustomerId().equals(compte.getCustomerId())) {
			throw new DemandeRefusee(HttpStatus.FORBIDDEN, CONTRAT_INACCESSIBLE);
		}
	}

	private Dossier titulaire(Compte compte) {
		return dossiers.findById(compte.getDossierId()).orElseThrow(CompteInaccessibleException::new);
	}

	private static DemandeRefusee bloque(OffsetDateTime jusquAu) {
		return new DemandeRefusee(HttpStatus.LOCKED,
				String.format(BLOQUE, DateMetier.heureDeParis(jusquAu).format(HEURE)));
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

	private static ClauseVue vue(ClauseSignee c) {
		Clause clause = c.clause();
		return new ClauseVue(c.getVersion(), clause.type(), ClauseStandard.texte(clause.versionTexte()),
				c.getBeneficiaires().stream().map(ClausesDeces::vue).toList(), c.getDebut(), c.getFin());
	}

	private static BeneficiaireVue vue(ClauseSignee.Designe designe) {
		Beneficiaire b = designe.beneficiaire();
		return new BeneficiaireVue(b.nom(), b.prenom(), b.dateNaissance(), b.quotePartPct(), designe.aAccepte());
	}

	private static Vue vue(DemandeClause fiche) {
		Clause clause = fiche.clause();
		return new Vue(fiche.getId(), fiche.getNumeroContrat(), clause.type(),
				ClauseStandard.texte(clause.versionTexte()), clause.beneficiaires(), fiche.getStatut(),
				fiche.getCodeEnvoyeLe(), fiche.getSigneLe());
	}

	private static String texteDocument(ContratOuvert contrat, int version, Clause clause, OffsetDateTime signeLe) {
		String contenu = switch (clause.type()) {
			case STANDARD -> "Clause standard (texte n° " + clause.versionTexte() + ") :\n"
					+ ClauseStandard.texte(clause.versionTexte());
			case NOMMEE -> "Personnes désignées :\n" + clause.beneficiaires().stream()
					.map(b -> "- " + b.prenom() + " " + b.nom() + ", date de naissance : " + b.dateNaissance().format(JOUR)
							+ ", quote-part : " + b.quotePartPct().stripTrailingZeros().toPlainString().replace('.', ',')
							+ " %")
					.collect(Collectors.joining("\n"));
			case AUCUN -> AUCUN_BENEFICIAIRE + ".";
		};
		return "Bénéficiaires en cas de décès\n" + NOMS.get(contrat.produit()) + " Hi-Tech Bank, contrat n° "
				+ contrat.numeroContrat() + "\n\n" + contenu + "\n\nVersion " + version
				+ " de la clause, signée par code SMS le " + DateMetier.heureDeParis(signeLe).format(JOUR)
				+ ". Elle remplace la clause précédente.";
	}

}
