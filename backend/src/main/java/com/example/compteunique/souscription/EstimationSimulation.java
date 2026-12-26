package com.example.compteunique.souscription;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Period;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilKyc;
import com.example.compteunique.simulateurav.CalculAssuranceVie.Frequence;
import com.example.compteunique.simulateurav.SimulateurAssuranceVie;
import com.example.compteunique.simulateurper.SimulateurPer;

/**
 * CU-708 : encadré « Votre simulation » de la souscription. Capital recalculé avec les frais et les hypothèses de la
 * banque, en gestion pilotée, profil proposé à la souscription ; PER : âge réel de la cliente. Rien n'est enregistré, et
 * ni les frais ni les rendements saisis dans le simulateur ne sont reçus.
 */
@Service
@Loggable
public class EstimationSimulation {

	static final String PROFIL_REQUIS = "Votre profil investisseur doit être complété ou revalidé.";

	private final CompteService comptes;
	private final DossierRepository dossiers;
	private final ProfilClientService profils;
	private final ModeDeGestion gestion;
	private final SimulateurAssuranceVie assuranceVie;
	private final SimulateurPer per;
	private final DateMetier dateMetier;

	public EstimationSimulation(CompteService comptes, DossierRepository dossiers, ProfilClientService profils,
			ModeDeGestion gestion, SimulateurAssuranceVie assuranceVie, SimulateurPer per, DateMetier dateMetier) {
		this.comptes = comptes;
		this.dossiers = dossiers;
		this.profils = profils;
		this.gestion = gestion;
		this.assuranceVie = assuranceVie;
		this.per = per;
		this.dateMetier = dateMetier;
	}

	/** Assurance vie : versementProgramme, frequence et dureeAns ; PER : versementMensuel, versementAnnuel et ageDepart. */
	public record Demande(BigDecimal versementInitial, BigDecimal versementProgramme, Frequence frequence,
			Integer dureeAns, BigDecimal versementMensuel, BigDecimal versementAnnuel, Integer ageDepart) {
	}

	/** age : âge réel utilisé pour le PER ; vide pour l'assurance vie. */
	public record Estimation(BigDecimal capital, ProfilGestion profil, Integer age) {
	}

	@Transactional // la lecture du profil peut enregistrer « à revalider » (CU-415)
	public Estimation estimer(String jetonSession, Produit produit, Demande d) {
		Compte compte = comptes.compteCourant(jetonSession);
		ProfilGestion profil = profils.profilValide(compte.getCustomerId()).map(ProfilKyc::getProfilInvestisseur)
				.map(gestion::profilParDefaut)
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.CONFLICT, PROFIL_REQUIS));
		if (produit == Produit.AV) {
			return new Estimation(assuranceVie.estimer(d.versementInitial(), d.versementProgramme(), d.frequence(),
					d.dureeAns(), profil), profil, null);
		}
		LocalDate naissance = dossiers.findById(compte.getDossierId()).map(Dossier::getDateNaissance)
				.orElseThrow(CompteInaccessibleException::new);
		int age = Period.between(naissance, dateMetier.aujourdhui()).getYears();
		return new Estimation(per.estimer(age, d.ageDepart(), d.versementInitial(), d.versementMensuel(),
				d.versementAnnuel(), profil), profil, age);
	}

}
