package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.credit.Assureur.Decision;
import com.example.compteunique.credit.Assureur.Reponse;
import com.example.compteunique.credit.AssuranceEmprunteur.Etat;
import com.example.compteunique.credit.CalculAssurance.GarantieAssurance;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.recette.JournalRecette;

/**
 * CU-619 partie 2 : assureur simulé. Prochaine réponse choisie par cliente sur /test/scenarios (elle sert une fois, puis
 * revient à « acceptée ») ; réponses arrivées plus tard et étude des contrats sur /test/assurances-pret-immobilier. Ni nom, ni
 * date de naissance, ni donnée de santé. Absent en preprod et prod.
 */
@Service
@Loggable
@ConditionalOnProperty(name = "app.fonctionnalites.outils-test", havingValue = "true")
public class OutilsAssurance {

	static final String REPONSE = "Choisissez une réponse.";
	static final String PRIX = "Indiquez le nouveau prix, de 0,01 à 10 % par an, avec 2 chiffres après la virgule au plus.";
	static final String GARANTIE = "Choisissez au moins une garantie manquante, parmi celles demandées.";
	static final String TEXTE = "Écrivez la raison du refus, en 500 caractères au plus.";

	private static final Reponse PAR_DEFAUT = new Reponse(Decision.ACCEPTEE, null);
	private static final Set<Decision> APRES_COUP = EnumSet.of(Decision.ACCEPTEE, Decision.AVEC_CONDITIONS, Decision.REFUSEE);
	private static final int TEXTE_MAX = 500;

	private final ScenarioAssureurRepository scenarios;
	private final DossierImmobilierRepository dossiers;
	private final AssuranceEmprunteurRepository assurances;
	private final ObjectProvider<AssurancesEmprunteur> service;
	private final CompteService comptes;
	private final JournalRecette journal;
	private final DateMetier dateMetier;

	/** service : demandé seulement à l'usage, car il appelle lui-même l'assureur simulé. */
	public OutilsAssurance(ScenarioAssureurRepository scenarios, DossierImmobilierRepository dossiers,
			AssuranceEmprunteurRepository assurances, ObjectProvider<AssurancesEmprunteur> service, CompteService comptes,
			JournalRecette journal, DateMetier dateMetier) {
		this.scenarios = scenarios;
		this.dossiers = dossiers;
		this.assurances = assurances;
		this.service = service;
		this.comptes = comptes;
		this.journal = journal;
		this.dateMetier = dateMetier;
	}

	/** garanties : celles demandées par la banque pour ce prêt. */
	public record DemandeTest(Long numero, Long dossier, Etat etat, List<GarantieAssurance> garanties, OffsetDateTime le) {
	}

	@Transactional(readOnly = true)
	public Reponse lire(String identifiant) {
		return prochaine(comptes.compteParIdentifiant(identifiant).getCustomerId());
	}

	@Transactional
	public Reponse choisir(String identifiant, Reponse choix) {
		UUID cliente = comptes.compteParIdentifiant(identifiant).getCustomerId();
		Reponse avant = prochaine(cliente);
		Reponse apres = controler(choix);
		if (apres.decision() == Decision.ACCEPTEE) {
			scenarios.deleteById(cliente);
		} else {
			scenarios.save(new ScenarioAssureur(cliente, apres, maintenant()));
		}
		journal.enregistrer("/test/scenarios", "Assureur simulé, prochaine réponse : cliente " + comptes.identifiantMasque(cliente),
				texte(avant), texte(apres));
		return apres;
	}

	/** Une demande part chez l'assureur : la réponse choisie a servi. */
	@Transactional
	public Reponse consommer(UUID cliente, long numero) {
		Reponse reponse = prochaine(cliente);
		scenarios.deleteById(cliente);
		journaliser("/test/scenarios", cliente, numero, null, texte(reponse));
		return reponse;
	}

	/** Demandes en attente de l'assureur et contrats en étude. */
	@Transactional(readOnly = true)
	public List<DemandeTest> lister(String identifiant) {
		return vue(comptes.compteParIdentifiant(identifiant));
	}

	/** Réponse de l'assureur arrivée plus tard. */
	@Transactional
	public List<DemandeTest> repondre(String identifiant, long numero, Reponse choix) {
		Compte compte = comptes.compteParIdentifiant(identifiant);
		Reponse reponse = controler(choix);
		if (!APRES_COUP.contains(reponse.decision())) {
			throw refus(REPONSE);
		}
		service.getObject().recevoir(compte, numero, reponse);
		journaliser("/test/assurances-pret-immobilier", compte.getCustomerId(), numero, Etat.EN_ATTENTE, texte(reponse));
		return vue(compte);
	}

	/** Contrat d'un autre assureur ; un refus demande au moins une garantie manquante et un texte, montrés à la cliente. */
	@Transactional
	public List<DemandeTest> etudier(String identifiant, long numero, boolean accepte, Set<GarantieAssurance> manquantes,
			String texte) {
		Compte compte = comptes.compteParIdentifiant(identifiant);
		String raison = texte == null ? "" : texte.strip();
		if (!accepte) {
			List<GarantieAssurance> demandees = assurances.findById(numero).map(OutilsAssurance::garanties).orElse(List.of());
			if (manquantes == null || manquantes.isEmpty() || !demandees.containsAll(manquantes)) {
				throw refus(GARANTIE);
			}
			if (raison.isEmpty() || raison.length() > TEXTE_MAX) {
				throw refus(TEXTE);
			}
		}
		service.getObject().etudier(compte, numero, accepte ? Set.of() : manquantes, accepte ? null : raison);
		// Le texte libre n'est pas recopié dans le journal.
		journaliser("/test/assurances-pret-immobilier", compte.getCustomerId(), numero, Etat.EN_ETUDE,
				accepte ? Etat.ACCEPTEE.name() : Etat.REFUSEE + " (" + String.join(", ",
						manquantes.stream().sorted().map(GarantieAssurance::name).toList()) + ")");
		return vue(compte);
	}

	private Reponse prochaine(UUID cliente) {
		return scenarios.findById(cliente).map(ScenarioAssureur::getReponse).orElse(PAR_DEFAUT);
	}

	/** Le prix n'est gardé qu'avec des conditions. */
	private static Reponse controler(Reponse choix) {
		if (choix.decision() == null) {
			throw refus(REPONSE);
		}
		if (choix.decision() != Decision.AVEC_CONDITIONS) {
			return new Reponse(choix.decision(), null);
		}
		BigDecimal prix = choix.nouveauTarifPct();
		if (prix == null || prix.signum() <= 0 || prix.compareTo(BigDecimal.TEN) > 0 || prix.stripTrailingZeros().scale() > 2) {
			throw refus(PRIX);
		}
		return choix;
	}

	private List<DemandeTest> vue(Compte compte) {
		return dossiers.findByCustomerIdOrderByIdDesc(compte.getCustomerId()).stream()
				.flatMap(d -> assurances.findByDossierIdOrderById(d.getId()).stream())
				.filter(a -> a.getEtat() == Etat.EN_ATTENTE || a.getEtat() == Etat.EN_ETUDE)
				.map(a -> new DemandeTest(a.getId(), a.getDossierId(), a.getEtat(), garanties(a),
						DateMetier.heureDeParis(a.getDemandeLe())))
				.toList();
	}

	private static List<GarantieAssurance> garanties(AssuranceEmprunteur a) {
		return CalculAssurance.exigees(a.getPret().usage());
	}

	private void journaliser(String page, UUID cliente, long numero, Object avant, String apres) {
		journal.enregistrer(page, "Réponse simulée sur l'assurance : dossier "
				+ assurances.dossierDeLaDemande(numero).map(String::valueOf).orElse("aucun") + ", cliente "
				+ comptes.identifiantMasque(cliente), avant, apres);
	}

	private static String texte(Reponse r) {
		return r.decision() + (r.nouveauTarifPct() == null ? "" : " (" + r.nouveauTarifPct().toPlainString().replace('.', ',') + " % par an)");
	}

	private static DemandeRefusee refus(String message) {
		return new DemandeRefusee(HttpStatus.BAD_REQUEST, message);
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

}
