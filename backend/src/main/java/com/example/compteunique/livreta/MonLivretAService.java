package com.example.compteunique.livreta;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.compte.CompteService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Loggable;

// CU-37 (US-26) : Livret A de la cliente connectée (jamais celui d'une autre, US-27), avec son solde et sa date de
// dernière mise à jour, le taux en vigueur et sa date d'effet (paramètre unique, CU-27), les intérêts acquis depuis le
// 1er janvier (règle des quinzaines, à la date métier) et le montant encore versable avant le plafond.
@Service
@Loggable
public class MonLivretAService {

	/**
	 * Vue de « Mon Livret A ». Aucun intérêt n'est encore capitalisé (premier versement au 31 décembre) : le solde
	 * hors intérêts capitalisés est le solde.
	 */
	public record MonLivretA(String numero, long soldeCentimes, OffsetDateTime soldeMisAJourLe, OffsetDateTime ouvertLe,
			double tauxPct, LocalDate tauxDateEffet, long interetsAcquisCentimes, LocalDate interetsDepuis,
			long plafondCentimes, long versableCentimes, boolean plafondAtteint) {
	}

	private final CompteService comptes;
	private final LivretARepository livrets;
	private final DateMetier dateMetier;
	private final VirementLivretARepository virements;

	public MonLivretAService(CompteService comptes, LivretARepository livrets, DateMetier dateMetier,
			VirementLivretARepository virements) {
		this.comptes = comptes;
		this.livrets = livrets;
		this.virements = virements;
		this.dateMetier = dateMetier;
	}

	/** Vide si la cliente n'a pas de Livret A. */
	@Transactional(readOnly = true)
	public Optional<MonLivretA> lire(String jetonSession) {
		return livrets.findByCustomerId(comptes.compteCourant(jetonSession).getCustomerId()).map(this::vue);
	}

	private MonLivretA vue(LivretA livret) {
		LocalDate aujourdhui = dateMetier.aujourdhui();
		long solde = livret.getSoldeCentimes();
		long plafond = ParametresLivretA.plafondCentimes();
		long versable = Math.max(0, plafond - solde);
		// CU-41 : chaque virement rapporte à partir de la quinzaine qui suit son crédit ; le reste du solde (versement
		// initial) à partir de celle qui suit l'ouverture.
		long interets = 0;
		long initial = solde;
		for (VirementLivretA virement : virements.findByLivretAIdAndStatut(livret.getId(), VirementLivretA.EFFECTUE)) {
			initial -= virement.getMontantCentimes();
			interets += acquis(virement.getMontantCentimes(), virement.getEffectueLe(), aujourdhui);
		}
		interets += acquis(initial, livret.getOuvertLe(), aujourdhui);
		return new MonLivretA(livret.getNumero(), solde, livret.getSoldeMisAJourLe(), livret.getOuvertLe(),
				ParametresLivretA.TAUX, ParametresLivretA.DATE_EFFET, interets, aujourdhui.withDayOfYear(1), plafond,
				versable, versable == 0);
	}

	private static long acquis(long centimes, OffsetDateTime le, LocalDate aujourdhui) {
		return InteretsLivretA.acquisCentimes(centimes, ParametresLivretA.TAUX,
				DateMetier.heureDeParis(le).toLocalDate(), aujourdhui);
	}

}
