package com.example.compteunique.conformite;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.conformite.Controle.Operation;
import com.example.compteunique.conformite.Controle.Statut;
import com.example.compteunique.conformite.ServiceSanctions.Identite;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.messagerie.Messagerie;
import com.example.compteunique.recette.JournalRecette;
import com.example.compteunique.recette.ResultatControleTest;
import com.example.compteunique.recette.ScenariosControle;

/** CU-10 : enregistrement des contrôles gel des avoirs / PPE et des décisions du responsable. */
@Service
@Loggable
public class RegistreControles {

	static final String PAGE = "/test/ppe";
	static final String DECISION_INCOMPLETE = "Indiquez le nom du responsable (100 caractères au plus) et le motif (300 caractères au plus).";
	static final String PAS_EN_ATTENTE = "Cette demande n'attend pas la décision d'un responsable.";
	static final String PAS_SUSPENDUE = "Cette demande n'est ni bloquée ni en attente.";
	static final String INTROUVABLE = "Demande introuvable";
	static final String OBJET_EMAIL = "Hi-Tech Bank : votre demande";
	static final int RESPONSABLE_MAX = 100;
	static final int MOTIF_MAX = 300;

	/** Contrôles qui arrêtent une demande. */
	private static final Set<Statut> ARRETS = Set.of(Statut.ATTENTE_RESPONSABLE, Statut.BLOQUE, Statut.EN_ATTENTE);

	private final ControleRepository controles;
	private final CompteService comptes;
	private final DossierRepository dossiers;
	private final ScenariosControle scenarios;
	private final JournalRecette journal;
	private final Messagerie messagerie;
	private final DateMetier dateMetier;

	public RegistreControles(ControleRepository controles, CompteService comptes, DossierRepository dossiers,
			ScenariosControle scenarios, JournalRecette journal, Messagerie messagerie, DateMetier dateMetier) {
		this.controles = controles;
		this.comptes = comptes;
		this.dossiers = dossiers;
		this.scenarios = scenarios;
		this.journal = journal;
		this.messagerie = messagerie;
		this.dateMetier = dateMetier;
	}

	/** Identité du dossier de la cliente, avec le résultat choisi sur /test/scenarios (dev et qualif) s'il y en a un. */
	@Transactional(readOnly = true)
	public Identite identite(UUID cliente) {
		Dossier dossier = dossier(cliente);
		return new Identite(dossier.getNomNaissance(), dossier.getPrenoms(), dossier.getDateNaissance(),
				dossier.getNationalite().name(),
				scenarios.lire(cliente).map(ResultatControleTest::casDuBouchon).orElse(null));
	}

	@Transactional(readOnly = true)
	public Optional<Statut> dernierDeSouscription(Long souscriptionId) {
		return dernierOuvert(souscriptionId).map(Controle::getStatut);
	}

	@Transactional(readOnly = true)
	public Optional<Statut> derniereProposition(UUID cliente, Produit produit, Long souscriptionId) {
		Optional<Controle> dernier = souscriptionId != null
				? controles.findFirstBySouscriptionIdAndOperationOrderByIdDesc(souscriptionId, Operation.PROPOSITION)
				: controles.findFirstByCustomerIdAndOperationAndProduitAndSouscriptionIdIsNullOrderByIdDesc(cliente,
						Operation.PROPOSITION, produit);
		return dernier.filter(c -> !c.estClos()).map(Controle::getStatut);
	}

	/** Dernier contrôle de la souscription, s'il n'est pas clos : un contrôle plus ancien ne redevient jamais valable. */
	private Optional<Controle> dernierOuvert(Long souscriptionId) {
		return controles.findFirstBySouscriptionIdAndOperationOrderByIdDesc(souscriptionId, Operation.SOUSCRIPTION)
				.filter(c -> !c.estClos());
	}

	/**
	 * Enregistre le résultat d'un contrôle. Deux envois simultanés : un arrêt déjà enregistré pour la même demande
	 * l'emporte, il n'est jamais remplacé par un résultat favorable.
	 */
	@Transactional
	public Statut enregistrer(UUID cliente, Operation operation, Produit produit, Long souscriptionId, Statut statut,
			int essais) {
		Optional<Statut> dejaArrete = (operation == Operation.SOUSCRIPTION ? dernierDeSouscription(souscriptionId)
				: derniereProposition(cliente, produit, souscriptionId).filter(s -> s != Statut.EN_ATTENTE))
				.filter(ARRETS::contains);
		scenarios.consommer(cliente);
		if (dejaArrete.isPresent()) {
			return dejaArrete.get();
		}
		controles.save(new Controle(cliente, operation, produit, souscriptionId, statut, essais, maintenant()));
		return statut;
	}

	/** AV-11 (CU-340) : dernier contrôle de rachat bloqué (gel des avoirs) et pas clos par l'équipe. */
	@Transactional(readOnly = true)
	public boolean rachatBloque(UUID cliente, Produit produit) {
		return dernierRachat(cliente, produit).map(Controle::getStatut).filter(Statut.BLOQUE::equals).isPresent();
	}

	/** AV-11 (CU-340) : remplace un contrôle resté sans réponse ; les autres opérations de la cliente sont inchangées. */
	@Transactional
	public void enregistrerRachat(UUID cliente, Produit produit, Statut statut, int essais) {
		scenarios.consommer(cliente);
		dernierRachat(cliente, produit).filter(c -> c.getStatut() == Statut.EN_ATTENTE)
				.ifPresent(c -> c.clore(maintenant()));
		controles.save(new Controle(cliente, Operation.RACHAT, produit, null, statut, essais, maintenant()));
	}

	private Optional<Controle> dernierRachat(UUID cliente, Produit produit) {
		return controles
				.findFirstByCustomerIdAndOperationAndProduitAndSouscriptionIdIsNullOrderByIdDesc(cliente, Operation.RACHAT,
						produit)
				.filter(c -> !c.estClos());
	}

	/** Un contrôle ne sert qu'à une seule demande : l'ancien est clos, son résultat et sa décision sont gardés. */
	@Transactional
	public void clore(Long souscriptionId) {
		dernierOuvert(souscriptionId).ifPresent(c -> c.clore(maintenant()));
	}

	@Transactional
	public boolean utiliser(Long souscriptionId) {
		Optional<Controle> valide = dernierOuvert(souscriptionId)
				.filter(c -> c.getUtiliseLe() == null)
				.filter(c -> c.getStatut() == Statut.VALIDE || c.getStatut() == Statut.ACCORDE);
		valide.ifPresent(c -> c.utiliser(maintenant()));
		return valide.isPresent();
	}

	/** Demandes arrêtées : PPE en attente d'un responsable, gel des avoirs, service sans réponse. */
	@Transactional(readOnly = true)
	public List<Controle> arretes() {
		return controles.findTop100ByStatutInAndClosLeIsNullOrderByIdDesc(ARRETS);
	}

	/** Décisions des responsables, de la plus récente à la plus ancienne. */
	@Transactional(readOnly = true)
	public List<Controle> decisions() {
		return controles.findTop50ByDecideLeIsNotNullOrderByDecideLeDesc();
	}

	/** Décision du responsable (nom, motif, date), puis la cliente en est informée par e-mail. */
	@Transactional
	public Controle decider(Long id, boolean accord, String responsable, String motif) {
		String nom = texte(responsable, RESPONSABLE_MAX);
		String raison = texte(motif, MOTIF_MAX);
		Controle controle = verrouiller(id);
		if (controle.getStatut() != Statut.ATTENTE_RESPONSABLE) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, PAS_EN_ATTENTE);
		}
		controle.decider(accord, nom, raison, maintenant());
		if (messagerie.envoyerEmail(dossier(controle.getCustomerId()).getEmail(), OBJET_EMAIL,
				texteEmail(controle, accord))) {
			controle.informee(maintenant());
		}
		journaliser(controle, Statut.ATTENTE_RESPONSABLE, controle.getStatut());
		return controle;
	}

	/** Page de test : clôt une demande bloquée ou sans réponse, pour que la testeuse puisse rejouer le parcours. */
	@Transactional
	public Controle cloreEnTest(Long id) {
		Controle controle = verrouiller(id);
		Statut avant = controle.getStatut();
		if (controle.estClos() || avant != Statut.BLOQUE && avant != Statut.EN_ATTENTE) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, PAS_SUSPENDUE);
		}
		controle.clore(maintenant());
		journaliser(controle, avant, Statut.CLOS);
		return controle;
	}

	static String texteEmail(Controle controle, boolean accord) {
		String produit = controle.getProduit() == Produit.PER ? "PER" : "assurance vie";
		if (controle.getOperation() == Operation.PROPOSITION) {
			return accord ? "Votre demande de proposition de supports (" + produit
					+ ") est acceptée : vous pouvez les consulter depuis votre espace."
					: "Votre demande de proposition de supports (" + produit + ") n'est pas acceptée.";
		}
		return accord ? "Votre demande de souscription (" + produit
				+ ") est acceptée : vous pouvez la finaliser depuis votre espace."
				: "Votre demande de souscription (" + produit + ") n'est pas acceptée : aucun contrat n'est créé.";
	}

	private void journaliser(Controle controle, Statut avant, Statut apres) {
		journal.enregistrer(PAGE, controle.getOperation() + " " + controle.getProduit() + ", cliente "
				+ comptes.identifiantMasque(controle.getCustomerId()), avant, apres);
	}

	private Controle verrouiller(Long id) {
		return controles.findWithLockById(id)
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.NOT_FOUND, INTROUVABLE));
	}

	private Dossier dossier(UUID cliente) {
		return dossiers.findById(comptes.compteDe(cliente).getDossierId())
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.NOT_FOUND, INTROUVABLE));
	}

	private static String texte(String saisie, int max) {
		String texte = saisie == null ? "" : saisie.strip();
		if (texte.isEmpty() || texte.length() > max) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, DECISION_INCOMPLETE);
		}
		return texte;
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

}
