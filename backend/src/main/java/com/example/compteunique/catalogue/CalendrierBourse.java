package com.example.compteunique.catalogue;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Loggable;

/**
 * TECH-18 : calendrier des jours ouvrés de la Bourse de Paris. Un jour est ouvré du lundi au vendredi, sauf s'il est
 * dans le calendrier des jours non ouvrés (table catalogue.jour_non_ouvre). Fonction publique du catalogue (ADR-001,
 * règle 1) : le batch du catalogue et la date d'exécution prévue des ordres l'utilisent (décision PO du 16/12/2026 ;
 * pas le délai du Livret A, qui suit les jours fériés légaux).
 */
@Service
@Loggable
public class CalendrierBourse {

	private static final Set<DayOfWeek> WEEK_END = EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY);

	private final JourFermeRepository jours;
	private final DateMetier dateMetier;

	public CalendrierBourse(JourFermeRepository jours, DateMetier dateMetier) {
		this.jours = jours;
		this.dateMetier = dateMetier;
	}

	/** Un jour non ouvré du calendrier, tel que la page de test l'affiche. */
	public record JourNonOuvreVue(LocalDate jour, String libelle) {
	}

	@Transactional(readOnly = true)
	public boolean estOuvre(LocalDate jour) {
		return !WEEK_END.contains(jour.getDayOfWeek()) && !jours.existsByJour(jour);
	}

	/** Les `nombre` jours ouvrés qui précèdent `jour`, du plus ancien au plus récent. */
	@Transactional(readOnly = true)
	public List<LocalDate> joursOuvresPrecedents(LocalDate jour, int nombre) {
		List<LocalDate> precedents = new ArrayList<>();
		LocalDate courant = jour.minusDays(1);
		while (precedents.size() < nombre) {
			if (estOuvre(courant)) {
				precedents.addFirst(courant);
			}
			courant = courant.minusDays(1);
		}
		return precedents;
	}

	/** Vrai si le calendrier ne contient aucun jour non ouvré pour cette année (contrôle du 1er décembre). */
	@Transactional(readOnly = true)
	public boolean anneeVide(int annee) {
		return !jours.existsByJourBetween(LocalDate.of(annee, 1, 1), LocalDate.of(annee, 12, 31));
	}

	@Transactional(readOnly = true)
	public List<JourNonOuvreVue> joursNonOuvres() {
		return jours.findAllByOrderByJour().stream().map(j -> new JourNonOuvreVue(j.getJour(), j.getLibelle()))
				.toList();
	}

	/** Page de test : ajoute un jour non ouvré ; refusé si la date manque, est déjà présente ou si le libellé manque. */
	@Transactional
	public JourNonOuvreVue ajouter(LocalDate jour, String libelle) {
		if (jour == null) {
			throw new CalendrierInvalide("Indiquez la date du jour non ouvré.");
		}
		String texte = libelle == null ? "" : libelle.strip();
		if (texte.isEmpty()) {
			throw new CalendrierInvalide("Indiquez le libellé du jour non ouvré (par exemple « Noël »).");
		}
		if (texte.length() > JourFerme.LIBELLE_LONGUEUR_MAX) {
			throw new CalendrierInvalide("Le libellé fait 60 caractères au plus.");
		}
		if (jours.existsByJour(jour)) {
			throw new CalendrierInvalide("Ce jour est déjà dans le calendrier.");
		}
		jours.save(new JourFerme(jour, texte, dateMetier.maintenant().toOffsetDateTime()));
		return new JourNonOuvreVue(jour, texte);
	}

	/** Page de test : retire un jour non ouvré ; faux s'il n'était pas dans le calendrier. */
	@Transactional
	public boolean retirer(LocalDate jour) {
		return jour != null && jours.deleteByJour(jour) > 0;
	}

	/** Demande refusée sur la page de test : message affiché tel quel. */
	public static class CalendrierInvalide extends RuntimeException {

		CalendrierInvalide(String message) {
			super(message);
		}

	}

}
