package com.example.compteunique.fiscalite;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;

/**
 * CU-545 (PER-26), plan validé par le PO le 11/12/2026 : barème de l'impôt sur le revenu par année de revenus (tranches
 * par part), paramètre modifiable sans code sur /test/parametres (modification d'une année ou ajout d'une nouvelle). La
 * TMI est calculée dans le navigateur avec ce barème : le revenu et le nombre de parts ne quittent jamais l'appareil.
 */
@Loggable
@Service
public class BaremesImpot {

	static final int ANNEE_MIN = 2000;
	static final int ANNEE_MAX = 2100;

	/** Une tranche : elle commence à debutEuros (quotient familial en euros entiers). */
	public record Tranche(Integer debutEuros, Integer taux) {
	}

	public record Annee(int anneeRevenus, List<Tranche> tranches) {
	}

	private final BaremeImpotRepository baremes;
	private final DateMetier dateMetier;

	public BaremesImpot(BaremeImpotRepository baremes, DateMetier dateMetier) {
		this.baremes = baremes;
		this.dateMetier = dateMetier;
	}

	/** Tranches d'une année de revenus ; refus 404 si l'année n'est pas dans le paramètre (la cliente saisit sa TMI). */
	@Transactional(readOnly = true)
	public List<Tranche> tranches(int anneeRevenus) {
		List<Tranche> tranches = baremes.findByAnneeRevenusOrderByDebutEurosAsc(anneeRevenus).stream()
				.map(BaremesImpot::tranche)
				.toList();
		if (tranches.isEmpty()) {
			throw new DemandeRefusee(HttpStatus.NOT_FOUND, "Barème indisponible pour les revenus " + anneeRevenus);
		}
		return tranches;
	}

	/** Toutes les années du paramètre, de la plus récente à la plus ancienne (/test/parametres). */
	@Transactional(readOnly = true)
	public List<Annee> annees() {
		Map<Integer, List<Tranche>> parAnnee = new LinkedHashMap<>();
		baremes.findAllByOrderByAnneeRevenusDescDebutEurosAsc().forEach(b -> parAnnee
				.computeIfAbsent(b.getAnneeRevenus(), a -> new ArrayList<>()).add(tranche(b)));
		return parAnnee.entrySet().stream().map(e -> new Annee(e.getKey(), List.copyOf(e.getValue()))).toList();
	}

	/**
	 * Remplace les tranches d'une année (modification) ou les crée (ajout). Règles : au moins une tranche, la première
	 * commence à 0 €, débuts strictement croissants, taux de la liste 0/11/30/41/45 et jamais décroissants.
	 */
	@Transactional
	@LogMetier(message = "barème de l'impôt enregistré", messageEchec = "barème de l'impôt refusé")
	public Annee enregistrer(int anneeRevenus, List<Tranche> tranches) {
		Activite.nombre(anneeRevenus);
		String refus = refus(anneeRevenus, tranches);
		if (refus != null) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, refus);
		}
		baremes.supprimerAnnee(anneeRevenus);
		var maintenant = dateMetier.maintenant().toOffsetDateTime();
		baremes.saveAll(tranches.stream()
				.map(t -> new BaremeImpot(anneeRevenus, t.debutEuros(), t.taux(), maintenant))
				.toList());
		return new Annee(anneeRevenus, List.copyOf(tranches));
	}

	/** Motif du refus d'un barème, null s'il est valable. */
	static String refus(int anneeRevenus, List<Tranche> tranches) {
		if (anneeRevenus < ANNEE_MIN || anneeRevenus > ANNEE_MAX) {
			return "Année de revenus invalide.";
		}
		if (tranches == null || tranches.isEmpty()) {
			return "Le barème doit avoir au moins une tranche.";
		}
		Tranche precedente = null;
		for (Tranche t : tranches) {
			if (t == null || t.debutEuros() == null || t.taux() == null || !Fiscalite.TMI.contains(t.taux())) {
				return "Chaque tranche a un début en euros et un taux parmi 0, 11, 30, 41 et 45 %.";
			}
			if (precedente == null && t.debutEuros() != 0) {
				return "La première tranche commence à 0 €.";
			}
			if (precedente != null
					&& (t.debutEuros() <= precedente.debutEuros() || t.taux() < precedente.taux())) {
				return "Les tranches sont rangées par début croissant, avec des taux croissants.";
			}
			precedente = t;
		}
		return null;
	}

	private static Tranche tranche(BaremeImpot b) {
		return new Tranche(b.getDebutEuros(), b.getTaux());
	}

}
