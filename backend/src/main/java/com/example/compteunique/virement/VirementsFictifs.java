package com.example.compteunique.virement;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.Beneficiaire;
import com.example.compteunique.beneficiaire.BeneficiaireService;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.recette.JournalRecette;
import com.example.compteunique.virement.SeuilAtteint.Seuil;

/**
 * CU-707, recette : virements passés fictifs, pour essayer les seuils de la semaine et du mois sans changer la date. Marqués
 * « fictif » en base, sans mouvement ni effet sur le solde. Absent en preprod et prod.
 */
@Service
@Loggable
@ConditionalOnProperty(name = "app.fonctionnalites.outils-test", havingValue = "true")
class VirementsFictifs {

	static final String SANS_BENEFICIAIRE = "Cette cliente n'a pas de bénéficiaire : ajoutez-en un d'abord.";
	static final String DATE_FUTURE = "Choisissez une date passée.";

	private final CompteService comptes;
	private final BeneficiaireService beneficiaires;
	private final VirementRepository virements;
	private final SeuilsVirement seuils;
	private final JournalRecette journal;
	private final Clock horloge = Clock.systemDefaultZone();

	VirementsFictifs(CompteService comptes, BeneficiaireService beneficiaires, VirementRepository virements,
			SeuilsVirement seuils, JournalRecette journal) {
		this.comptes = comptes;
		this.beneficiaires = beneficiaires;
		this.virements = virements;
		this.seuils = seuils;
		this.journal = journal;
	}

	/** Totaux comptés aujourd'hui pour les seuils, virements réels compris. */
	public record Totaux(long fictifs, long jourCentimes, long semaineCentimes, long moisCentimes) {
	}

	@Transactional(readOnly = true)
	public Totaux totaux(String identifiant) {
		return totaux(comptes.compteParIdentifiant(identifiant));
	}

	/** le : heure de Paris. */
	@Transactional
	public Totaux ajouter(String identifiant, LocalDateTime le, String montant) {
		Compte compte = comptes.compteParIdentifiant(identifiant);
		Long centimes = VirementService.enCentimes(montant);
		if (centimes == null) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, VirementService.MONTANT_INVALIDE);
		}
		OffsetDateTime date = le == null ? null : le.atZone(DateMetier.PARIS).toOffsetDateTime();
		if (date == null || date.isAfter(OffsetDateTime.now(horloge))) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, DATE_FUTURE);
		}
		Beneficiaire beneficiaire = beneficiaires.premierActif(compte.getCustomerId())
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.CONFLICT, SANS_BENEFICIAIRE));
		virements.saveAndFlush(Virement.fictif(compte.getId(), beneficiaire, centimes, date));
		journal.enregistrer(DemandesVirement.PAGE_TEST, objet(compte), null, "virement fictif ajouté");
		return totaux(compte);
	}

	/** Seulement les virements fictifs de cette cliente. */
	@Transactional
	public Totaux effacer(String identifiant) {
		Compte compte = comptes.compteParIdentifiant(identifiant);
		int effaces = virements.effacerFictifs(compte.getId());
		journal.enregistrer(DemandesVirement.PAGE_TEST, objet(compte), effaces + " virement(s) fictif(s)", "effacés");
		return totaux(compte);
	}

	private String objet(Compte compte) {
		return "Virements fictifs, cliente " + comptes.identifiantMasque(compte.getCustomerId());
	}

	private Totaux totaux(Compte compte) {
		OffsetDateTime maintenant = OffsetDateTime.now(horloge);
		Long id = compte.getId();
		return new Totaux(virements.countByCompteIdAndFictifTrue(id), seuils.total(Seuil.JOUR, id, maintenant),
				seuils.total(Seuil.SEMAINE, id, maintenant), seuils.total(Seuil.MOIS, id, maintenant));
	}

}
