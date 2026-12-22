package com.example.compteunique.rachat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.catalogue.CatalogueService.SupportUc;
import com.example.compteunique.catalogue.DelaiExecution;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fiscalite.FiscaliteAssuranceVie.PrelevementsRachat;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.ordres.Ordre;
import com.example.compteunique.ordres.OrdresService;
import com.example.compteunique.ordres.StatutOrdre;

/** AV-11 (CU-340) : rubrique « Mes rachats » du suivi. Statut, motif et montant réel sont lus dans les ordres. */
@Service
@Loggable
public class SuiviRachats {

	private static final Map<StatutOrdre, String> STATUTS = Map.of(StatutOrdre.DEMANDE, "demandé", StatutOrdre.EN_COURS,
			"en cours", StatutOrdre.EXECUTE, "exécuté", StatutOrdre.REJETE, "rejeté", StatutOrdre.ANNULE, "annulé");

	/** Un support vendu : montant réel une fois exécuté, estimé sinon ; motif seulement si rejeté. */
	public record SupportSuivi(String codeSupport, String nom, BigDecimal montant, boolean estimation, String statut,
			String motif) {
	}

	/** Montants d'une estimation ou d'un virement ; impot vide : option barème. */
	public record Montants(BigDecimal montant, BigDecimal gains, BigDecimal abattement, BigDecimal impot,
			BigDecimal prelevementsSociaux, BigDecimal net) {
	}

	/** Montants réels d'une nuit ; verseLe vide : virement pas encore fait, sans en donner la raison. */
	public record VirementSuivi(Montants montants, LocalDate verseLe) {
	}

	public record RachatSuivi(UUID id, OffsetDateTime demandeLe, LocalDate dateExecutionPrevue, boolean aPartirDu,
			Montants estimation, List<SupportSuivi> supports, List<VirementSuivi> virements) {
	}

	private final DemandeRachatRepository demandes;
	private final PaiementRepository paiements;
	private final OrdresService ordres;
	private final CatalogueService catalogue;

	public SuiviRachats(DemandeRachatRepository demandes, PaiementRepository paiements, OrdresService ordres,
			CatalogueService catalogue) {
		this.demandes = demandes;
		this.paiements = paiements;
		this.ordres = ordres;
		this.catalogue = catalogue;
	}

	/** Rachats signés du contrat, du plus récent au plus ancien (lecture seule). */
	@Transactional(readOnly = true)
	public List<RachatSuivi> duContrat(String numeroContrat) {
		List<RachatSuivi> rachats = new ArrayList<>();
		for (DemandeRachat demande : demandes.signesDuContrat(numeroContrat).reversed()) {
			List<UUID> ids = demande.getLignes().stream().map(DemandeRachat.Ligne::getOrdreId).toList();
			Map<UUID, Ordre> parId = ordres.ordres(ids);
			if (parId.size() == ids.size()) { // sinon ordres effacés par la remise à zéro de test
				rachats.add(suivi(demande, parId));
			}
		}
		return rachats;
	}

	private RachatSuivi suivi(DemandeRachat demande, Map<UUID, Ordre> parId) {
		PrelevementsRachat p = demande.estimation();
		return new RachatSuivi(demande.getId(), DateMetier.heureDeParis(demande.getSigneLe()),
				demande.getDateExecutionPrevue(),
				DelaiExecution.rythme(catalogue,
						demande.getLignes().stream().map(DemandeRachat.Ligne::getCodeSupport).toList()).isPresent(),
				new Montants(demande.getMontant(), p.gains(), p.abattementUtilise(), p.impot(), p.prelevementsSociaux(),
						p.net()),
				demande.getLignes().stream().map(l -> support(l, parId.get(l.getOrdreId()))).toList(),
				paiements.findByRachatIdOrderByJourExecution(demande.getId()).stream()
						.map(v -> new VirementSuivi(new Montants(v.getMontant(), v.getGains(), v.getAbattement(),
								v.getImpot(), v.getPrelevementsSociaux(), v.getNet()),
								v.getVerseLe() == null ? null : DateMetier.heureDeParis(v.getVerseLe()).toLocalDate()))
						.toList());
	}

	private SupportSuivi support(DemandeRachat.Ligne ligne, Ordre ordre) {
		boolean execute = ordre.getStatut() == StatutOrdre.EXECUTE;
		String code = ligne.getCodeSupport();
		return new SupportSuivi(code,
				FondsEuros.est(code) ? Rachats.NOM_FONDS_EUROS : catalogue.support(code).map(SupportUc::nom).orElse(code),
				execute ? ordre.getMontantReel() : ligne.getMontant(), !execute, STATUTS.get(ordre.getStatut()),
				ordre.getStatut() == StatutOrdre.REJETE ? ordre.getMotifRejet() : null);
	}

}
